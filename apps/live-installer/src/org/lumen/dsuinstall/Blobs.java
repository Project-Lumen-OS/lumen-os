// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * lumen_blobs: the user's own MediaTek / XGIMI files a public Lumen image binds at boot (release/ota/image/lumen_blobs.sh).
 * The computer installer pulls them from the running stock with adb (installer/lumen-install.sh cmd_blobs); here the
 * stock system is not running, so they are read from the STOCK slot's partitions, mounted read-only, and every file
 * must match the sha256 of the allow-list the running image itself checks at boot (/system/etc/lumen/blobs_allow.txt).
 * The partition is a ustar archive (MANIFEST + the files) padded with zeros, like the installer's.
 */
public final class Blobs {
    private Blobs() {}

    public static final class Line {
        public String sha256, rel, src, bind;
        /**
         * from= sources, one per stock firmware whose original differs (HB: V6.16.24 and V6.17.12 audio policy):
         * {sha256 of the stock original, its 'N,Md' deletes}; the one whose sha256 the stock file has is used.
         */
        public final List<String[]> froms = new ArrayList<>();
        /**
         * alt= copies, one per other stock firmware whose own file differs (X50: the v1.2.54 eye-protection pair):
         * {firmware as ro.vendor.build.version.incremental says it, sha256}; taken as it is, only on that firmware.
         */
        public final List<String[]> alts = new ArrayList<>();
        /** need=eye: the eye-protection files are all base copies or all one firmware's alt= copies */
        public boolean eye;
    }

    public static final class Allow {
        public String set;
        public List<Line> lines = new ArrayList<>();
    }

    public static Allow parse(String text) throws IOException {
        Allow a = new Allow();
        for (String raw : text.split("\n")) {
            String l = raw.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            if (l.startsWith("set=")) { a.set = l.substring(4); continue; }
            String[] f = l.split("\\s+");
            if (f.length < 3 || f[0].length() != 64) throw new IOException("bad allow-list line: " + l);
            Line x = new Line();
            x.sha256 = f[0]; x.rel = f[1]; x.src = f[2];
            for (int i = 3; i < f.length; i++) {
                if (f[i].startsWith("bind=")) x.bind = f[i].substring(5);
                else if (f[i].startsWith("from=")) {
                    String v = f[i].substring(5);
                    int c = v.indexOf(':');
                    if (c != 64) throw new IOException("bad from= in " + l);
                    String fs = v.substring(0, c), fd = v.substring(c + 1);
                    if (!fd.matches("[0-9,d;]+")) throw new IOException("from= may only delete lines: " + l);
                    for (String[] o : x.froms) if (o[0].equals(fs)) throw new IOException("from= given twice for " + fs + " in " + l);
                    x.froms.add(new String[] {fs, fd});
                } else if (f[i].startsWith("alt=")) {
                    String v = f[i].substring(4);
                    int c = v.indexOf(':');
                    if (c < 0 || !v.substring(0, c).matches("v[0-9]+(\\.[0-9]+)+") || !v.substring(c + 1).matches("[0-9a-f]{64}"))
                        throw new IOException("bad alt= in " + l);
                    String af = v.substring(0, c), ah = v.substring(c + 1);
                    for (String[] o : x.alts) if (o[0].equals(af)) throw new IOException("alt= given twice for " + af + " in " + l);
                    if (ah.equals(x.sha256)) throw new IOException("alt= repeats the line's own sha256 in " + l);
                    x.alts.add(new String[] {af, ah});
                } else if (f[i].equals("need=eye")) {
                    x.eye = true;
                } else if (f[i].startsWith("need=") || f[i].startsWith("label=") || f[i].startsWith("mode=")) {
                    // X50 (x50_blobs_allow.txt): need=eye all-or-none (this engine takes every line or none),
                    // label= / mode= are applied by the image's lumen_blobs.sh at boot, not by the archive
                } else throw new IOException("unknown option " + f[i] + " in " + l);
            }
            if (x.rel.startsWith("/") || x.rel.contains("..")) throw new IOException("bad path " + x.rel);
            a.lines.add(x);
        }
        if (a.set == null || a.lines.isEmpty()) throw new IOException("allow-list without set= or lines");
        return a;
    }

    /** sed 'N,Md;K,Ld' on whole lines (1-based, inclusive), the only edit from= allows. */
    public static byte[] deleteLines(byte[] in, String sed) throws IOException {
        List<long[]> del = new ArrayList<>();
        for (String c : sed.split(";")) {
            if (c.isEmpty()) continue;
            if (!c.endsWith("d")) throw new IOException("not a delete: " + c);
            String r = c.substring(0, c.length() - 1);
            String[] p = r.split(",");
            long a = Long.parseLong(p[0]), b = p.length > 1 ? Long.parseLong(p[1]) : a;
            del.add(new long[] {a, b});
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        long line = 1;
        int start = 0;
        for (int i = 0; i <= in.length; i++) {
            if (i == in.length || in[i] == '\n') {
                int end = i < in.length ? i + 1 : i;
                if (end > start) {
                    boolean drop = false;
                    for (long[] d : del) if (line >= d[0] && line <= d[1]) { drop = true; break; }
                    if (!drop) out.write(in, start, end - start);
                }
                line++;
                start = end;
            }
        }
        return out.toByteArray();
    }

    /** Where a stock file lives while the stock slot is mounted: maps stock paths to files. */
    public interface StockView {
        /** the file for this absolute stock path, or null when the stock slot does not have it */
        File resolve(String stockPath) throws IOException;

        /** after resolve() gave null: why (e.g. the stock APEX cannot be read), or null when it is simply not there */
        default String why(String stockPath) { return null; }
    }

    public static final class Collected {
        public String set;
        public List<String> rels = new ArrayList<>();
        public List<byte[]> data = new ArrayList<>();
        public List<String> sources = new ArrayList<>();
        /** 1.0.10-beta6: more MANIFEST lines (the stock-slot record of the in-DSU install), null = none. */
        public String extra;
    }

    /** Every allow-listed file from the stock slot, each checked; throws naming the first that does not match. */
    public static Collected collect(Allow a, StockView v) throws IOException { return collect(a, v, null, ""); }

    /** the sha256 this line accepts on this stock firmware: its own, and the alt= one of exactly this firmware */
    static boolean accepts(Line l, String h, String firmware) {
        return h.equals(l.sha256) || altOf(l, h, firmware);
    }

    static boolean altOf(Line l, String h, String firmware) {
        String fw = Revisions.normalize(firmware);
        if (fw.isEmpty()) return false;
        for (String[] a : l.alts) if (a[1].equals(h) && Revisions.normalize(a[0]).equals(fw)) return true;
        return false;
    }

    /**
     * The same, with a second source: the files of the source slot's own lumen_blobs partition (a slot that runs a
     * public Lumen OS image keeps them there, its /system has 0-byte placeholders). Stock files are tried first.
     */
    public static Collected collect(Allow a, StockView v, java.util.Map<String, byte[]> partition, String firmware)
            throws IOException {
        Collected c = new Collected();
        c.set = a.set;
        int eyeBase = 0, eyeAlt = 0;
        for (Line l : a.lines) {
            byte[] got = null;
            String from = null, why = "not found in the stock slot";
            for (String p : new String[] {l.src, "/system/" + l.rel}) {
                File f = v.resolve(p);
                if (f == null || !f.isFile()) {
                    // the reason of the stock source (live Z9X 2026-11-11: an unreadable stock APEX said only "not found")
                    String w = p.equals(l.src) ? v.why(p) : null;
                    if (w != null) why = p + ": " + w;
                    continue;
                }
                if (f.length() > 64L << 20) { why = p + " is too large"; continue; }
                byte[] b = readAll(f);
                String h = Bin.hex(Bin.sha256(b));
                if (accepts(l, h, firmware)) { got = b; from = p + (h.equals(l.sha256) ? "" : " (v" + Revisions.normalize(firmware) + ")"); break; }
                for (String[] o : l.froms) {
                    if (!h.equals(o[0])) continue;
                    byte[] d = deleteLines(b, o[1]);
                    if (Bin.hex(Bin.sha256(d)).equals(l.sha256)) { got = d; from = p + " (derived from " + o[0].substring(0, 8) + ")"; }
                    break;
                }
                if (got != null) break;
                why = p + " has sha256 " + h + ", not the allow-listed one";
            }
            if (got == null && partition != null && partition.containsKey(l.rel)
                    && accepts(l, Bin.hex(Bin.sha256(partition.get(l.rel))), firmware)) {
                got = partition.get(l.rel);
                from = "lumen_blobs partition of the source slot";
            }
            if (got == null) throw new IOException(l.rel + ": " + why);
            if (l.eye) { if (Bin.hex(Bin.sha256(got)).equals(l.sha256)) eyeBase++; else eyeAlt++; }
            c.rels.add(l.rel); c.data.add(got); c.sources.add(from);
        }
        if (eyeBase > 0 && eyeAlt > 0)
            throw new IOException("the eye-protection files are of two firmwares (" + eyeBase + " base, " + eyeAlt + " v"
                    + Revisions.normalize(firmware) + ")");
        return c;
    }

    public static byte[] manifest(Collected c) {
        StringBuilder m = new StringBuilder("set=").append(c.set).append('\n');
        for (int i = 0; i < c.rels.size(); i++)
            m.append(c.rels.get(i)).append(' ').append(Bin.hex(Bin.sha256(c.data.get(i)))).append(' ').append(c.data.get(i).length).append('\n');
        // lumen_blobs.sh reads only set= from MANIFEST; lumen_ota.sh reads stock_slot= / stock_system= / stock_table=
        if (c.extra != null) m.append(c.extra);
        return m.toString().getBytes(StandardCharsets.US_ASCII);
    }

    /** The partition image: a ustar archive of MANIFEST + the files (directories listed), padded to size. */
    public static byte[] image(Collected c, int size) throws IOException {
        TreeSet<String> names = new TreeSet<>();   // C-locale order, as the installer's `LC_ALL=C sort`
        java.util.Map<String, byte[]> files = new java.util.HashMap<>();
        files.put("MANIFEST", manifest(c));
        names.add("MANIFEST");
        for (int i = 0; i < c.rels.size(); i++) {
            String r = c.rels.get(i);
            files.put(r, c.data.get(i));
            names.add(r);
            for (int k = r.indexOf('/'); k > 0; k = r.indexOf('/', k + 1)) names.add(r.substring(0, k) + "/");
        }
        ByteArrayOutputStream t = new ByteArrayOutputStream();
        for (String n : names) {
            boolean dir = n.endsWith("/");
            byte[] data = dir ? new byte[0] : files.get(n);
            t.write(ustarHeader(n, dir ? 0755 : 0644, data.length, dir ? '5' : '0'));
            t.write(data);
            int pad = (512 - data.length % 512) % 512;
            t.write(new byte[pad]);
        }
        t.write(new byte[1024]);
        byte[] tar = t.toByteArray();
        if (tar.length > size) throw new IOException("blobs archive " + tar.length + " bytes > partition " + size);
        return java.util.Arrays.copyOf(tar, size);
    }

    /** Regular files of a ustar archive (the lumen_blobs partition), by name; anything else is skipped. */
    public static java.util.Map<String, byte[]> untar(byte[] t) throws IOException {
        java.util.Map<String, byte[]> out = new java.util.LinkedHashMap<>();
        int p = 0;
        while (p + 512 <= t.length) {
            boolean zero = true;
            for (int i = p; i < p + 512; i++) if (t[i] != 0) { zero = false; break; }
            if (zero) break;
            String name = Bin.cstr(t, p, 100);
            String prefix = Bin.cstr(t, p + 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            String sz = Bin.cstr(t, p + 124, 12).trim();
            long size = sz.isEmpty() ? 0 : Long.parseLong(sz, 8);
            char type = (char) t[p + 156];
            if (size < 0 || p + 512 + size > t.length) throw new IOException("tar member " + name + " out of range");
            if ((type == '0' || type == 0) && !name.startsWith("/") && !name.contains(".."))
                out.put(name, java.util.Arrays.copyOfRange(t, p + 512, p + 512 + (int) size));
            p += 512 + (int) ((size + 511) / 512 * 512);
        }
        return out;
    }

    static byte[] ustarHeader(String name, int mode, long size, char type) throws IOException {
        byte[] h = new byte[512];
        byte[] n = name.getBytes(StandardCharsets.US_ASCII);
        if (n.length > 100) throw new IOException("name too long for ustar: " + name);
        System.arraycopy(n, 0, h, 0, n.length);
        octal(h, 100, 8, mode);
        octal(h, 108, 8, 0);
        octal(h, 116, 8, 0);
        octal(h, 124, 12, size);
        octal(h, 136, 12, 0);
        h[156] = (byte) type;
        System.arraycopy("ustar\0".getBytes(StandardCharsets.US_ASCII), 0, h, 257, 6);
        h[263] = '0'; h[264] = '0';
        System.arraycopy("root".getBytes(StandardCharsets.US_ASCII), 0, h, 265, 4);
        System.arraycopy("root".getBytes(StandardCharsets.US_ASCII), 0, h, 297, 4);
        octal(h, 329, 8, 0);
        octal(h, 337, 8, 0);
        java.util.Arrays.fill(h, 148, 156, (byte) ' ');
        long sum = 0;
        for (byte b : h) sum += b & 0xff;
        byte[] cs = String.format("%06o", sum).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(cs, 0, h, 148, 6);
        h[154] = 0; h[155] = ' ';
        return h;
    }

    static void octal(byte[] h, int off, int len, long v) {
        byte[] s = String.format("%0" + (len - 1) + "o", v).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(s, 0, h, off, len - 1);
        h[off + len - 1] = 0;
    }

    static byte[] readAll(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream((int) Math.max(16, f.length()));
            byte[] b = new byte[65536];
            for (int k; (k = in.read(b)) > 0; ) o.write(b, 0, k);
            return o.toByteArray();
        }
    }
}
