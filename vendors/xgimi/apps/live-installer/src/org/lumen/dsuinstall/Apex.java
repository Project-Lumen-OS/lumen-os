// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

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

    public static final class Entry {
        public String name;
        public int method;
        public long compSize, size, dataOffset;
    }

    /** The zip's entries by name (no zip64: APEX files are far below 4 GiB). */
    public static Map<String, Entry> entries(File f) throws IOException {
        Map<String, Entry> out = new LinkedHashMap<>();
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            int tail = (int) Math.min(len, 65535 + 22);
            byte[] t = new byte[tail];
            r.seek(len - tail);
            r.readFully(t);
            int eocd = -1;
            for (int i = tail - 22; i >= 0; i--)
                if (Bin.u32le(t, i) == 0x06054b50L) { eocd = i; break; }
            if (eocd < 0) throw new IOException(f + ": not a zip");
            long cdSize = Bin.u32le(t, eocd + 12), cdOff = Bin.u32le(t, eocd + 16);
            int count = Bin.u16le(t, eocd + 10);
            if (cdOff + cdSize > len) throw new IOException(f + ": central directory out of range");
            byte[] cd = new byte[(int) cdSize];
            r.seek(cdOff);
            r.readFully(cd);
            int p = 0;
            for (int k = 0; k < count; k++) {
                if (p + 46 > cd.length || Bin.u32le(cd, p) != 0x02014b50L) throw new IOException(f + ": bad central directory");
                Entry e = new Entry();
                e.method = Bin.u16le(cd, p + 10);
                e.compSize = Bin.u32le(cd, p + 20);
                e.size = Bin.u32le(cd, p + 24);
                int nl = Bin.u16le(cd, p + 28), xl = Bin.u16le(cd, p + 30), cl = Bin.u16le(cd, p + 32);
                long lho = Bin.u32le(cd, p + 42);
                e.name = new String(cd, p + 46, nl, StandardCharsets.UTF_8);
                byte[] lh = new byte[30];
                r.seek(lho);
                r.readFully(lh);
                if (Bin.u32le(lh, 0) != 0x04034b50L) throw new IOException(f + ": bad local header for " + e.name);
                e.dataOffset = lho + 30 + Bin.u16le(lh, 26) + Bin.u16le(lh, 28);
                if (e.dataOffset + e.compSize > len) throw new IOException(f + ": entry " + e.name + " out of range");
                out.put(e.name, e);
                p += 46 + nl + xl + cl;
            }
        }
        return out;
    }

    static byte[] readEntry(File f, Entry e, int max) throws IOException {
        if (e.size > max) throw new IOException(e.name + " too large");
        byte[] c = new byte[(int) e.compSize];
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            r.seek(e.dataOffset);
            r.readFully(c);
        }
        if (e.method == 0) return c;
        if (e.method != 8) throw new IOException(e.name + ": compression method " + e.method);
        Inflater inf = new Inflater(true);
        inf.setInput(c);
        byte[] out = new byte[(int) e.size];
        try {
            int n = 0;
            while (n < out.length && !inf.finished()) {
                int k = inf.inflate(out, n, out.length - n);
                if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                n += k;
            }
            if (n != out.length) throw new IOException(e.name + ": short inflate");
        } catch (java.util.zip.DataFormatException x) {
            throw new IOException(e.name + ": " + x.getMessage());
        } finally {
            inf.end();
        }
        return out;
    }

    /** Field 1 (name) of apex_manifest.pb (protobuf): the only field read. */
    public static String manifestName(byte[] pb) throws IOException {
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

    public static final class Payload {
        public File file;           // the .apex (for a .capex: the inflated copy in the work dir)
        public long offset, size;
        public String name;
    }

    /** The APEX's name and where its payload image sits; a .capex is inflated into workDir first. */
    public static Payload payload(File apexOrCapex, File workDir) throws IOException {
        Map<String, Entry> es = entries(apexOrCapex);
        File apex = apexOrCapex;
        if (es.containsKey("original_apex")) {
            Entry o = es.get("original_apex");
            if (o.method != 0 && o.method != 8) throw new IOException(apexOrCapex + ": original_apex method " + o.method);
            File out = new File(workDir, apexOrCapex.getName() + ".apex");
            byte[] raw = readRaw(apexOrCapex, o);
            try (FileOutputStream w = new FileOutputStream(out)) {
                if (o.method == 0) {
                    w.write(raw);
                } else {
                    try (InputStream in = new InflaterInputStream(new java.io.ByteArrayInputStream(raw), new Inflater(true))) {
                        byte[] b = new byte[65536];
                        for (int k; (k = in.read(b)) > 0; ) w.write(b, 0, k);
                    }
                }
            }
            if (out.length() != o.size) throw new IOException(apexOrCapex + ": original_apex inflated to " + out.length() + " bytes, want " + o.size);
            apex = out;
            es = entries(apex);
        }
        Entry m = es.get("apex_manifest.pb"), p = es.get("apex_payload.img");
        if (m == null || p == null) throw new IOException(apexOrCapex + ": no apex_manifest.pb / apex_payload.img");
        if (p.method != 0) throw new IOException(apexOrCapex + ": apex_payload.img is compressed");
        Payload r = new Payload();
        r.file = apex; r.offset = p.dataOffset; r.size = p.size;
        r.name = manifestName(readEntry(apex, m, 1 << 20));
        return r;
    }

    /** Only the name, without inflating a .capex payload (cheap scan of an apex directory). */
    /**
     * The name of a flattened APEX folder (ro.apex.updatable unset, the stock HB): field 1 of its apex_manifest.pb,
     * else "name" of apex_manifest.json; null when the folder is not an APEX. The folder name is the module name
     * (com.android.vndk.current), not the APEX name (com.android.vndk.v33).
     */
    public static String flatName(File dir) {
        try {
            File pb = new File(dir, "apex_manifest.pb");
            if (pb.isFile() && pb.length() < (1 << 20)) return manifestName(java.nio.file.Files.readAllBytes(pb.toPath()));
            File js = new File(dir, "apex_manifest.json");
            if (js.isFile() && js.length() < (1 << 20)) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"")
                        .matcher(new String(java.nio.file.Files.readAllBytes(js.toPath()), java.nio.charset.StandardCharsets.UTF_8));
                if (m.find()) return m.group(1);
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    public static String nameOf(File apexOrCapex) throws IOException {
        Map<String, Entry> es = entries(apexOrCapex);
        Entry m = es.get("apex_manifest.pb");
        if (m == null) throw new IOException(apexOrCapex + ": no apex_manifest.pb");
        return manifestName(readEntry(apexOrCapex, m, 1 << 20));
    }

    static byte[] readRaw(File f, Entry e) throws IOException {
        if (e.compSize > (512L << 20)) throw new IOException(e.name + " too large");
        byte[] c = new byte[(int) e.compSize];
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            r.seek(e.dataOffset);
            r.readFully(c);
        }
        return c;
    }
}
