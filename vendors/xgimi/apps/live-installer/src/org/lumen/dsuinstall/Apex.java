// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.lumen.areas.Bin;
import org.lumen.areas.Ext4;

/**
 * Just enough of the APEX container to reach a file of a STOCK APEX while that APEX is not active (Lumen runs, its
 * own APEXes are mounted under /apex): the zip's apex_manifest.pb gives the APEX name (the stock VNDK APEX is the
 * file com.android.vndk.current.apex whose name is com.android.vndk.v34 on the Z9X, v33 on the HB), and
 * apex_payload.img is stored uncompressed at an offset inside the file: an ext4 payload (the stock Z9X / X50 VNDK APEX)
 * is read in-process by {@link Ext4}, any other type can be loop-mounted read-only at that offset.
 * A compressed .capex holds the whole .apex as the deflated entry original_apex, which is inflated to the work dir.
 */
public final class Apex {
    private Apex() {}

    private static final String MANIFEST = "apex_manifest.pb", PAYLOAD = "apex_payload.img", WHOLE = "original_apex";
    private static final int MANIFEST_MAX = 1 << 20;

    /** file: the .apex (for a .capex: the inflated copy in the work dir), and where in it the payload image is */
    record Payload(File file, long offset, long size) { }

    /** The name, without inflating a .capex payload (cheap scan of an apex directory). */
    static String nameOf(File apexOrCapex) throws IOException {
        try (ZipFile zip = new ZipFile(apexOrCapex)) {
            ZipEntry manifest = zip.getEntry(MANIFEST);
            if (manifest == null) throw new IOException(apexOrCapex + ": no " + MANIFEST);
            if (manifest.getSize() > MANIFEST_MAX) throw new IOException(MANIFEST + " too large");
            try (InputStream in = zip.getInputStream(manifest)) {
                return manifestName(in.readAllBytes());
            }
        }
    }

    /** Where the payload image of an APEX sits; a .capex is inflated into workDir first. */
    static Payload payload(File apexOrCapex, File workDir) throws IOException {
        File apex = apexOrCapex;
        try (ZipFile zip = new ZipFile(apexOrCapex)) {
            ZipEntry whole = zip.getEntry(WHOLE);
            if (whole != null) {
                apex = new File(workDir, apexOrCapex.getName() + ".apex");
                try (InputStream in = zip.getInputStream(whole)) {
                    Files.copy(in, apex.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                if (apex.length() != whole.getSize()) throw new IOException(apexOrCapex + ": " + WHOLE + " inflated to " + apex.length() + " bytes, want " + whole.getSize());
            }
        }
        try (ZipFile zip = new ZipFile(apex)) {
            ZipEntry image = zip.getEntry(PAYLOAD);
            if (image == null) throw new IOException(apexOrCapex + ": no " + PAYLOAD);
            if (image.getMethod() != ZipEntry.STORED) throw new IOException(apexOrCapex + ": " + PAYLOAD + " is compressed");
            return new Payload(apex, offsetOf(apex, PAYLOAD), image.getSize());
        }
    }

    /** Where the bytes of an entry begin in the file, which {@link ZipFile} does not tell (no zip64: APEX files are far below 4 GiB). */
    private static long offsetOf(File f, String name) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] tail = read(r, Math.max(0, r.length() - 65535 - 22), (int) Math.min(r.length(), 65535 + 22));
            int end = tail.length - 22;
            while (end >= 0 && Bin.u32le(tail, end) != 0x06054b50L) end--;
            if (end < 0) throw new IOException(f + ": not a zip");
            byte[] directory = read(r, Bin.u32le(tail, end + 16), (int) Bin.u32le(tail, end + 12));
            for (int p = 0; p + 46 <= directory.length && Bin.u32le(directory, p) == 0x02014b50L; ) {
                int nameLength = Bin.u16le(directory, p + 28);
                if (new String(directory, p + 46, nameLength, StandardCharsets.UTF_8).equals(name)) {
                    long header = Bin.u32le(directory, p + 42);
                    byte[] local = read(r, header, 30);
                    if (Bin.u32le(local, 0) != 0x04034b50L) throw new IOException(f + ": bad local header for " + name);
                    return header + 30 + Bin.u16le(local, 26) + Bin.u16le(local, 28);
                }
                p += 46 + nameLength + Bin.u16le(directory, p + 30) + Bin.u16le(directory, p + 32);
            }
        }
        throw new IOException(f + ": bad central directory");
    }

    private static byte[] read(RandomAccessFile r, long at, int n) throws IOException {
        if (n < 0 || at + n > r.length()) throw new IOException("central directory out of range");
        byte[] b = new byte[n];
        r.seek(at);
        r.readFully(b);
        return b;
    }

    /** Field 1 (name) of apex_manifest.pb (protobuf): the only field read. */
    static String manifestName(byte[] pb) throws IOException {
        int p = 0;
        while (p < pb.length) {
            long[] t = varint(pb, p);
            p = (int) t[1];
            int field = (int) (t[0] >>> 3), wire = (int) (t[0] & 7);
            if (wire == 0) { p = (int) varint(pb, p)[1]; }
            else if (wire == 2) {
                long[] l = varint(pb, p);
                p = (int) l[1];
                if (p + l[0] > pb.length) throw new IOException("apex_manifest.pb truncated");
                if (field == 1) return new String(pb, p, (int) l[0], StandardCharsets.UTF_8);
                p += (int) l[0];
            } else if (wire == 1) p += 8;
            else if (wire == 5) p += 4;
            else throw new IOException("apex_manifest.pb: wire type " + wire);
        }
        throw new IOException("apex_manifest.pb without a name");
    }

    static long[] varint(byte[] b, int p) throws IOException {
        long v = 0;
        for (int s = 0; s < 64; s += 7) {
            if (p >= b.length) throw new IOException("varint truncated");
            int x = b[p++] & 0xff;
            v |= (long) (x & 0x7f) << s;
            if ((x & 0x80) == 0) return new long[] {v, p};
        }
        throw new IOException("varint too long");
    }

    /**
     * The name of a flattened APEX folder (ro.apex.updatable unset, the stock HB): field 1 of its apex_manifest.pb,
     * else "name" of apex_manifest.json; null when the folder is not an APEX. The folder name is the module name
     * (com.android.vndk.current), not the APEX name (com.android.vndk.v33).
     */
    static String flatName(File dir) {
        try {
            File pb = new File(dir, "apex_manifest.pb");
            if (pb.isFile() && pb.length() < MANIFEST_MAX) return manifestName(Files.readAllBytes(pb.toPath()));
            File js = new File(dir, "apex_manifest.json");
            if (js.isFile() && js.length() < MANIFEST_MAX) {
                Matcher m = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"")
                        .matcher(new String(Files.readAllBytes(js.toPath()), StandardCharsets.UTF_8));
                if (m.find()) return m.group(1);
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }
}
