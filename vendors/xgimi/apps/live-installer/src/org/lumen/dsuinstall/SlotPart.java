// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Ext4;

/**
 * One static per-slot partition of the stock as the check saw it (boot, dtbo, mboot, tvconfig, tvservice, bootdata,
 * the boot-chain and vendor copies), read only: size, sha256, the first 4 KiB, the format of its bytes and the stock
 * build it belongs to. The build is named in this order (2026-11-13: such units must be understood and
 * installable): the format reader of the profile's mark ({@link SlotMark}, the value named by {@link Revisions}),
 * else the known sha256 of {@link KnownParts} (official OTAs, dumps of real units), else unknown, and the caller
 * refuses in plain words. Every compared partition of both slots goes into the report as one PART line
 * ({@link #reportLine}), so a refusal can be understood from the report alone.
 */
final class SlotPart {
    static final int HEAD = 4096;
    private static final int CHUNK = 1 << 20;

    /** base name (tvconfig), slot suffix (_b) */
    final String part, slot;
    final long bytes;
    final String sha256, format;
    final byte[] head;
    /** sha256 of the first n bytes, for the image lengths of {@link KnownParts} shorter than the partition */
    final Map<Long, String> prefix;
    /** the stock build, null while unknown */
    String version;
    /** how the build was named, or why it could not be */
    String via = "not identified";

    private SlotPart(String part, String slot, long bytes, String sha256, byte[] head, String format, Map<Long, String> prefix) {
        this.part = part; this.slot = slot; this.bytes = bytes; this.sha256 = sha256; this.head = head; this.format = format;
        this.prefix = prefix;
    }

    String name() { return part + slot; }

    /** Reads the partition once: size, sha256 (and of the given shorter lengths), first 4 KiB, format. */
    static SlotPart read(Device d, String part, String slot, Collection<Long> cuts) throws IOException {
        String path = d.byName(part + slot);
        try (Blk b = d.open(path, false)) {
            long size = b.size();
            MessageDigest md = Bin.sha256();
            Map<Long, String> prefix = new LinkedHashMap<>();
            TreeSet<Long> todo = new TreeSet<>(cuts);
            byte[] buf = new byte[CHUNK], head = new byte[(int) Math.min(HEAD, size)];
            long off = 0;
            while (off < size) {
                int k = (int) Math.min(buf.length, size - off);
                b.readFully(off, buf, 0, k);
                if (off == 0) System.arraycopy(buf, 0, head, 0, head.length);
                int done = 0;
                while (!todo.isEmpty() && todo.first() <= off + k) {
                    long cut = todo.pollFirst();
                    if (cut < off) continue;
                    int upto = (int) (cut - off);
                    md.update(buf, done, upto - done);
                    done = upto;
                    try {
                        prefix.put(cut, Bin.hex(((MessageDigest) md.clone()).digest()));
                    } catch (CloneNotSupportedException e) {
                        throw new IOException("sha256 cannot be cloned", e);
                    }
                }
                md.update(buf, done, k - done);
                off += k;
            }
            byte[] tail = size >= Avb.FOOTER_SIZE ? b.read(size - Avb.FOOTER_SIZE, Avb.FOOTER_SIZE) : new byte[0];
            return new SlotPart(part, slot, size, Bin.hex(md.digest()), head, format(head, tail), prefix);
        }
    }

    /**
     * Names the stock build: the mark's reader first, then the known sha256. Never throws: the result is only
     * information unless the slot-set rule needs it, and a reader that trips over strange bytes must not refuse an
     * install whose slots are equal.
     */
    void identify(Device d, Profile pr, String model) {
        List<String> why = new ArrayList<>();
        for (SlotMark m : pr.marks) {
            if (!m.part.equals(part)) continue;
            try {
                String v = SlotSet.read(d, m, slot);
                String ver = StockBuilds.versionOf(pr.id, model, part, v);
                if (ver != null) {
                    version = ver;
                    via = "mark " + SlotSet.cut(v);
                    return;
                }
                why.add("its mark " + SlotSet.cut(v) + " names no stock build in the table");
            } catch (IOException | RuntimeException e) {
                why.add("its mark cannot be read: " + e.getMessage());
            }
        }
        KnownParts.Row r = KnownParts.find(pr.id, model, part, bytes, sha256, prefix);
        if (r != null) {
            version = r.version;
            via = "sha256 of " + (r.bytes == bytes ? "the whole partition" : "its first " + r.bytes + " bytes") + " (" + r.source + ")";
            return;
        }
        why.add("its sha256 " + sha256.substring(0, 16) + " is in no table of known images");
        version = null;
        via = String.join(", ", why);
    }

    /** read and identify, the parts the profile's marks or {@link KnownParts} know */
    static SlotPart of(Device d, Profile pr, String model, String part, String slot) throws IOException {
        long size = d.size(d.byName(part + slot));
        SlotPart p = read(d, part, slot, KnownParts.cuts(pr.id, model, part, size));
        p.identify(d, pr, model);
        return p;
    }

    /** the report line (not shown on screen, the app shows only the check lines): everything to tell the build later */
    String reportLine() {
        return "PART\t" + name() + "\tbytes=" + bytes + " sha256=" + sha256 + " format=" + format
                + " version=" + (version == null ? "?" : version) + " via=" + via + "\thead=" + Bin.hex(head);
    }

    private static String ascii(byte[] h, int o, int n) { return h.length < o + n ? "" : new String(h, o, n, StandardCharsets.ISO_8859_1); }

    /** what the bytes are, from the first 4 KiB and the last 64 bytes (the AVB footer) */
    static String format(byte[] h, byte[] tail) {
        String f;
        if (ascii(h, 0, 8).equals("ANDROID!") && h.length >= 44) f = "android boot image v" + Bin.u32le(h, 40);
        else if (ascii(h, 0, 8).equals("VNDRBOOT")) f = "android vendor boot image";
        else if (h.length >= 4 && Bin.u32be(h, 0) == 0xd7b7ab1eL) f = "dtbo table";
        else if (ascii(h, 0, 4).equals("AVB0")) f = "vbmeta";
        else if (h.length >= 4 && Bin.u32le(h, 0) == 0xED26FF3AL) f = "android sparse image";
        else if (ascii(h, 0, 4).equals("hsqs")) f = "squashfs";
        else if (h.length >= 1024 + 0x64 && Bin.u16le(h, 1024 + 0x38) == Ext4.MAGIC) {
            long logBs = Bin.u32le(h, 1024 + 0x18);
            f = "ext4 (" + (logBs <= 6 ? (1024 << logBs) + "-byte blocks, " : "") + Bin.u32le(h, 1024 + 0x04) + " blocks, incompat 0x"
                    + Long.toHexString(Bin.u32le(h, 1024 + 0x60)) + ")";
        } else if (h.length >= 1028 && Bin.u32le(h, 1024) == 0xE0F5E1E2L) f = "erofs";
        else if (h.length >= 1028 && Bin.u32le(h, 1024) == 0xF2F52010L) f = "f2fs";
        else if (allZero(h)) f = "zeros (first " + h.length + " bytes)";
        else f = "raw (starts " + Bin.hex(Arrays.copyOf(h, Math.min(8, h.length))) + ")";
        if (ascii(tail, 0, 4).equals("AVBf")) f += " + AVB footer";
        return f;
    }

    private static boolean allZero(byte[] h) {
        for (byte x : h) if (x != 0) return false;
        return true;
    }
}
