// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Which stock build each slot's static set is (boot, dtbo, mboot, tvconfig, tvservice, bootdata), read from the marks
 * of {@link Profile#marks} and named by {@link Revisions}. Needed after a stock A/B update: the update wrote only the
 * running slot s, so slot t still holds the older stock build's static set, while super holds only the new build
 * (Virtual A/B: one vendor, shared by Lumen OS in slot t). Lumen OS in slot t then starts with slot t's own boot chain
 * and the running vendor; that is accepted only when
 * <ol>
 * <li>every mark of slot s names the running stock version (the table and the running set agree),</li>
 * <li>every mark of slot t names one and the same stock build of this model (one complete set, nothing mixed),</li>
 * <li>that build shares the running build's boot chain ({@link Revisions.Row#chain}),</li>
 * <li>the kernel of boot_t is the build of boot_s as far as its bytes prove it: the same release, compiler and build
 * stamp (only the time zone name may differ), the same config and exported symbols with their CRCs ({@link Kernel}).</li>
 * </ol>
 * A partition's build comes from its mark, else from its known sha256 ({@link SlotPart#identify}, {@link KnownParts}).
 * Read-only: nothing here writes, and boot, dtbo, mboot, tvconfig, tvservice and bootdata stay as they are.
 */
final class SlotSet {
    private SlotSet() {}

    static final class Verdict {
        /** slot t's stock version when accepted, else null */
        final String version;
        /** why not (report line), null when accepted */
        final String refusal;
        /** what the marks said, for the report */
        final String seen;
        /** the kernels of boot_s and boot_t when they were read (KERNEL lines of the report), else null */
        Kernel running, other;

        private Verdict(String version, String refusal, String seen) { this.version = version; this.refusal = refusal; this.seen = seen; }

        Verdict kernels(Kernel running, Kernel other) { this.running = running; this.other = other; return this; }
    }

    static Verdict no(String why, String seen) { return new Verdict(null, why, seen); }

    static Verdict judge(Device d, Profile pr, String model, String running, String s, String t) {
        return judge(d, pr, model, running, s, t, new LinkedHashMap<>());
    }

    /**
     * parts: the partitions the check already read and identified ({@link SlotPart}, by name with slot), the rest is
     * read here. A partition's build comes from its mark, else its known sha256 ({@link KnownParts}).
     */
    static Verdict judge(Device d, Profile pr, String model, String running, String s, String t, Map<String, SlotPart> parts) {
        String ss = s.substring(1), ts = t.substring(1);
        Revisions.Row run = Revisions.lookup(pr.id, model, running);
        if (pr.marks.isEmpty() || run == null || run.chain == null || !running.equals(run.version))
            return no("the running stock " + (running.isEmpty() ? "of unknown version" : running) + " has no known boot chain to compare slot " + ts + " with", "");
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (SlotMark m : pr.marks) names.add(m.part);
        Map<String, String> seenS = new LinkedHashMap<>(), seenT = new LinkedHashMap<>();
        for (String n : names) {
            SlotPart x;
            try {
                x = part(d, pr, model, parts, n, s);
            } catch (IOException e) {
                return no("what " + n + s + " of the running stock is cannot be read: " + e.getMessage(), seenS.toString());
            }
            seenS.put(n, x.version == null ? "?" : x.version);
            if (x.version == null)
                return no("what " + n + s + " of the running stock is cannot be told: " + x.via, seenS.toString());
            if (!running.equals(x.version))
                return no(n + s + " of the running stock is stock " + x.version + ", the running vendor is " + running, seenS.toString());
        }
        for (String n : names) {
            SlotPart y;
            try {
                y = part(d, pr, model, parts, n, t);
            } catch (IOException e) {
                return no("what " + n + t + " is cannot be read: " + e.getMessage(), seenT.toString());
            }
            if (y.version == null) {
                seenT.put(n, "?");
                return no(n + t + " is no stock build of the " + model + " known here (" + y.via + ")", seenT.toString());
            }
            seenT.put(n, y.version);
        }
        String seen = "slot " + ss + " " + seenS + ", slot " + ts + " " + seenT;
        LinkedHashSet<String> builds = new LinkedHashSet<>(seenT.values());
        if (builds.size() != 1) return no("slot " + ts + " mixes stock builds " + seenT, seen);
        String vt = builds.iterator().next();
        Revisions.Row other = Revisions.lookup(pr.id, model, vt);
        if (other == null || other.chain == null || !other.chain.equals(run.chain))
            return no("stock " + vt + " in slot " + ts + " does not share the boot chain of the running stock " + running, seen);
        Kernel ks, kt;
        try (Blk a = d.open(d.byName("boot" + s), false); Blk b = d.open(d.byName("boot" + t), false)) {
            ks = Kernel.of(a);
            kt = Kernel.of(b);
        } catch (IOException e) {
            return no("the kernels of boot" + s + " and boot" + t + " cannot be read: " + e.getMessage(), seen);
        }
        String why = ks == null ? "the running kernel in boot" + s + " holds no plain banner"
                : kt == null ? "it holds no plain banner" : kt.differsFrom(ks);
        if (why != null)
            return no("the kernel of boot" + t + " is not the running kernel build: " + why + " (boot" + t + " " + banner(kt)
                    + ", running " + banner(ks) + ")", seen).kernels(ks, kt);
        return new Verdict(vt, null, seen + ", kernel " + ks.release + " " + ks.stamp
                + (kt.stamp.equals(ks.stamp) ? "" : " (slot " + ts + ": " + kt.stamp + ")") + ", " + kt.proven())
                .kernels(ks, kt);
    }

    /** the banner from its build number on (release and compiler are in the report's KERNEL lines), "none" */
    static String banner(Kernel k) {
        if (k == null) return "none";
        return k.release + " " + k.stamp;
    }

    /** the identified partition part + slot: the one the check read, else read here */
    static SlotPart part(Device d, Profile pr, String model, Map<String, SlotPart> parts, String part, String slot) throws IOException {
        SlotPart p = parts.get(part + slot);
        if (p == null) {
            if (!d.exists(d.byName(part + slot))) throw new IOException(part + slot + " is missing");
            p = SlotPart.of(d, pr, model, part, slot);
            parts.put(part + slot, p);
        }
        return p;
    }

    /** the mark m of the partition m.part + slot; IOException when the partition has none */
    static String read(Device d, SlotMark m, String slot) throws IOException {
        String path = d.byName(m.part + slot);
        if (!d.exists(path)) throw new IOException(m.part + slot + " is missing");
        long size = d.size(path);
        switch (m.kind) {
            case AVB_PROP:
                try (Blk b = d.open(path, false)) {
                    Avb.Footer f = Avb.footer(b);
                    if (f == null) throw new IOException("no AVB footer");
                    String v = Avb.footerVbmeta(b, f).props.get(m.key);
                    if (v == null) throw new IOException("no " + m.key + " in its AVB footer");
                    return v;
                }
            case TEXT:
                try (Blk b = d.open(path, false)) {
                    String v = text(b, size, m.key);
                    if (v == null) throw new IOException("no " + m.key + " in it");
                    return v;
                }
            case EXT4_SHA256:
                try (Blk b = d.open(path, false)) {
                    return ext4Sha256(Ext4.of(b), size, m.key);
                }
            default:
                throw new IOException("unknown mark kind " + m.kind);
        }
    }

    private static final int CHUNK = 1 << 20;

    /** the characters [0-9A-Za-z._-] after the first ASCII key in the first size bytes, null when the key is absent */
    static String text(Blk b, long size, String key) throws IOException {
        byte[] k = key.getBytes(StandardCharsets.US_ASCII);
        long at = find(b, 0, size, k, false);
        if (at < 0) return null;
        byte[] v = b.read(at + k.length, (int) Math.min(64, size - at - k.length));
        int n = 0;
        while (n < v.length && (Character.isLetterOrDigit(v[n]) || v[n] == '.' || v[n] == '_' || v[n] == '-')) n++;
        return n == 0 ? null : new String(v, 0, n, StandardCharsets.US_ASCII);
    }

    /** the offset of the first k in [from, to) (digitAfter: only where a digit follows it), -1 when none */
    static long find(Blk b, long from, long to, byte[] k, boolean digitAfter) throws IOException {
        int need = k.length + (digitAfter ? 1 : 0);
        for (long off = from; off + need <= to; off += CHUNK) {
            int n = (int) Math.min(CHUNK + need - 1, to - off);
            byte[] w = b.read(off, n);
            outer:
            for (int i = 0; i + need <= n; i++) {
                for (int j = 0; j < k.length; j++) if (w[i + j] != k[j]) continue outer;
                if (digitAfter && (w[i + k.length] < '0' || w[i + k.length] > '9')) continue;
                return off + i;
            }
        }
        return -1;
    }

    /**
     * sha256 (hex) of the file at path (relative, '/'-separated) inside the ext4 filesystem from byte 0 of a partition
     * of size bytes (the size the device gave: Java sees a block device as 0 bytes long, {@link Ext4.Src})
     */
    static String ext4Sha256(Ext4.Src dev, long size, String path) throws IOException {
        if (!Ext4.isExt4(dev, 0, size)) throw new IOException("no ext4 filesystem");
        Ext4 x = Ext4.open(dev, 0, size);
        Ext4.Inode in = x.root();
        for (String part : path.split("/")) {
            Long ino = x.child(in, part);
            if (ino == null) throw new IOException(path + " not found in it");
            in = x.inode(ino);
        }
        if (!in.isFile()) throw new IOException(path + " is no file");
        return Bin.hex(Bin.sha256(x.read(in, 64L << 20)));
    }

    static String cut(String s) {
        if (s == null) return "none";
        return s.length() <= 120 ? s : s.substring(0, 120) + "...";
    }

    /**
     * The differing partitions another whole stock build in slot t may not keep: the running vendor's own
     * (Profile.vendorPaired, xgimiconfig), copied s -> t like every differing part of the same build.
     */
    static List<String> copies(Profile pr, List<String> differing) {
        List<String> out = new java.util.ArrayList<>();
        for (String c : differing) if (pr.vendorPaired.contains(c)) out.add(c);
        return out;
    }
}
