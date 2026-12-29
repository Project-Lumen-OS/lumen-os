// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.lumen.areas.Bin;

/**
 * A minimal erofs writer for the Google services add-on partition (lumen_gapps_addon_t): no compression, compact inodes,
 * FLAT_PLAIN data (as mkfs.erofs writes it with -E noinline_data, --all-root,
 * fixed time 1230768000, zero UUID, label lumen_gapps), every inode labelled u:object_r:system_file:s0 by an inline
 * security.selinux xattr. The image's lumen_gapps_addon.sh mounts it read-only with context=system_file and checks MANIFEST
 * plus every listed file against /system/etc/lumen/gapps_allow.txt (names, sizes, nothing else in it).
 *
 * The superblock carries no feature flag at all (feature_compat and feature_incompat 0): the stock kernels of the
 * projectors refuse every incompat bit they do not know (ACK android11-5.4 knows 0x1, android13-5.15 0xf, android14-6.1
 * 0x3f; fs/erofs/super.c "unidentified incompatible feature"). The volume name fills at most 15 of its 16 bytes (the
 * limit of mkfs.erofs -L): a longer one ran into feature_incompat right after it (the 17-byte name of the rename to
 * lumen_gapps_addon made it 0x6e, every add-on built from then on was refused with bad:mount), so {@link #meta} refuses
 * one (test/AddonImageTest.java reads the superblock as those kernels do).
 *
 * The layout depends only on the file list (paths and sizes), so the partition size is known before the zip is
 * read; {@link #build} streams the files from the zip in layout order, checks each one's sha256 and size against
 * the allow-list, and returns the sha256 of the whole image. Same input, same bytes (no time, no random).
 *
 * Not byte-equal to mkfs.erofs (another writer); checked on the host with fsck.erofs / dump.erofs and the image's
 * own lumen_gapps_addon.sh (GappsAddonTest of :ota-image).
 */
public final class Erofs {
    public static final int BLK = 4096;
    static final int MAGIC = 0xE0F5E1E2, SB_OFFSET = 1024, SLOT = 32;
    static final long BUILD_TIME = 1230768000L;
    static final String LABEL = "u:object_r:system_file:s0";
    /** the volume name (cosmetic: nothing reads it); at most VOLUME_MAX bytes, see the class comment */
    static final String VOLUME = "lumen_gapps";
    /** volume_name is 16 bytes at superblock offset 64, feature_incompat follows at 80; one byte stays NUL */
    static final int VOLUME_AT = 64, VOLUME_MAX = 15;
    /** compact inode (32) + xattr ibody header (12) + one security.selinux entry (4 + 7 + 26, aligned to 40) */
    static final int XATTR_BODY = 12 + 40, INODE_BYTES = 32 + XATTR_BODY;
    static final int XATTR_ICOUNT = (XATTR_BODY - 12) / 4 + 1;
    static final int FT_REG = 1, FT_DIR = 2;

    private Erofs() {}

    /** One file of the partition: its path inside it, size, and either fixed content or a zip member to stream. */
    public static final class Item {
        public final String path, member, sha256;
        public final long size;
        final byte[] content;

        Item(String path, long size, String sha256, String member, byte[] content) {
            this.path = path; this.size = size; this.sha256 = sha256; this.member = member; this.content = content;
        }

        /** a file streamed from the zip member, checked against sha256 */
        public static Item fromZip(String path, long size, String sha256, String member) { return new Item(path, size, sha256, member, null); }

        /** a file of fixed content (MANIFEST) */
        public static Item fixed(String path, byte[] content) {
            return new Item(path, content.length, Bin.hex(Bin.sha256(content)), null, content);
        }
    }

    static final class Node {
        final String name;
        final Node parent;
        final Item item;                         // null for a directory
        final TreeMap<String, Node> kids = new TreeMap<>(Erofs::byteCompare);
        long nid, blk, size, ino;
        int nlink;

        Node(String name, Node parent, Item item) { this.name = name; this.parent = parent; this.item = item; }

        boolean dir() { return item == null; }
    }

    /** Where everything goes: inodes, directory blocks, file data; total size in bytes (a multiple of BLK). */
    public static final class Layout {
        final Node root;
        final List<Node> order = new ArrayList<>();      // inode order (breadth first, root first)
        final List<Node> files = new ArrayList<>();      // data order
        final List<Node> dirs = new ArrayList<>();
        long metaBlocks, blocks;

        Layout(Node r) { root = r; }

        public long bytes() { return blocks * BLK; }

        public int inodes() { return order.size(); }
    }

    static int byteCompare(String a, String b) {
        byte[] x = a.getBytes(StandardCharsets.UTF_8), y = b.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < Math.min(x.length, y.length); i++) {
            int c = (x[i] & 0xff) - (y[i] & 0xff);
            if (c != 0) return c;
        }
        return x.length - y.length;
    }

    /** Safe relative path: no leading slash, no empty / dot parts. */
    static boolean safePath(String p) {
        if (p == null || p.isEmpty() || p.startsWith("/") || p.endsWith("/")) return false;
        for (String s : p.split("/", -1)) if (s.isEmpty() || s.equals(".") || s.equals("..") || s.indexOf('\0') >= 0) return false;
        return true;
    }

    public static Layout layout(List<Item> items) throws IOException {
        Node root = new Node("", null, null);
        for (Item it : items) {
            if (!safePath(it.path)) throw new IOException("bad path " + it.path);
            String[] parts = it.path.split("/");
            Node cur = root;
            for (int i = 0; i < parts.length - 1; i++) {
                Node k = cur.kids.get(parts[i]);
                if (k == null) { k = new Node(parts[i], cur, null); cur.kids.put(parts[i], k); }
                if (!k.dir()) throw new IOException(it.path + ": " + parts[i] + " is a file");
                cur = k;
            }
            String leaf = parts[parts.length - 1];
            if (cur.kids.containsKey(leaf)) throw new IOException("duplicate " + it.path);
            cur.kids.put(leaf, new Node(leaf, cur, it));
        }
        Layout L = new Layout(root);
        // inode order: breadth first from the root (directories and files as they come, by name)
        List<Node> q = new ArrayList<>();
        q.add(root);
        for (int i = 0; i < q.size(); i++) {
            Node n = q.get(i);
            L.order.add(n);
            if (n.dir()) { L.dirs.add(n); q.addAll(n.kids.values()); }
            else L.files.add(n);
        }
        // inodes right after the superblock (meta_blkaddr 0, as mkfs.erofs does: the first nid is 36), each inode with
        // its xattrs in one 32-byte aligned run that never crosses a block
        long off = SB_OFFSET + 128;
        long ino = 1;
        for (Node n : L.order) {
            off = (off + SLOT - 1) / SLOT * SLOT;
            if (off / BLK != (off + INODE_BYTES - 1) / BLK) off = (off / BLK + 1) * BLK;
            n.nid = off / SLOT;
            n.ino = ino++;
            off += INODE_BYTES;
        }
        if (root.nid > 0xffff) throw new IOException("root nid too large");
        L.metaBlocks = (off + BLK - 1) / BLK;
        long blk = L.metaBlocks;
        for (Node d : L.dirs) {
            d.size = dirBytes(d);
            d.blk = blk;
            blk += (d.size + BLK - 1) / BLK;
            int sub = 0;
            for (Node k : d.kids.values()) if (k.dir()) sub++;
            d.nlink = 2 + sub;
        }
        for (Node f : L.files) {
            f.size = f.item.size;
            f.nlink = 1;
            f.blk = f.size == 0 ? 0 : blk;
            blk += (f.size + BLK - 1) / BLK;
        }
        L.blocks = blk;
        return L;
    }

    /** the dirents of d (".", "..", the children), sorted by name, packed into blocks */
    static List<Object[]> entries(Node d) {
        TreeMap<String, Object[]> all = new TreeMap<>(Erofs::byteCompare);
        all.put(".", new Object[] {".", d, FT_DIR});
        all.put("..", new Object[] {"..", d.parent == null ? d : d.parent, FT_DIR});
        for (Node k : d.kids.values()) all.put(k.name, new Object[] {k.name, k, k.dir() ? FT_DIR : FT_REG});
        return new ArrayList<>(all.values());
    }

    /** blocks of one directory: each a list of entries that fit (12 bytes each + their names) */
    static List<List<Object[]>> dirBlocks(Node d) {
        List<List<Object[]>> out = new ArrayList<>();
        List<Object[]> cur = new ArrayList<>();
        int used = 0;
        for (Object[] e : entries(d)) {
            int need = 12 + ((String) e[0]).getBytes(StandardCharsets.UTF_8).length;
            if (used + need > BLK) { out.add(cur); cur = new ArrayList<>(); used = 0; }
            cur.add(e);
            used += need;
        }
        out.add(cur);
        return out;
    }

    static long dirBytes(Node d) {
        List<List<Object[]>> bl = dirBlocks(d);
        int last = 0;
        for (Object[] e : bl.get(bl.size() - 1)) last += 12 + ((String) e[0]).getBytes(StandardCharsets.UTF_8).length;
        return (long) (bl.size() - 1) * BLK + last;
    }

    /** A source of zip members (java.util.zip on the projector and in the host tests). */
    public interface Source {
        InputStream open(String member) throws IOException;
    }

    public interface Progress { void at(long done, long total); }

    /**
     * Write the image to out (replaced), streaming every zip file through its sha256 check. Returns the sha256 of the
     * image. Any mismatch (size, sha256, a missing member): IOException, and out is deleted.
     */
    public static String build(Layout L, Source src, File out, Progress pr) throws IOException {
        MessageDigest md = Bin.sha256();
        boolean ok = false;
        try (OutputStream o = new FileOutputStream(out)) {
            Sink s = new Sink(o, md);
            s.put(meta(L));
            for (Node d : L.dirs) {
                byte[] b = new byte[(int) ((d.size + BLK - 1) / BLK * BLK)];
                int base = 0;
                for (List<Object[]> blk : dirBlocks(d)) {
                    int nameoff = 12 * blk.size(), pos = 0;
                    for (Object[] e : blk) {
                        Node t = (Node) e[1];
                        byte[] nm = ((String) e[0]).getBytes(StandardCharsets.UTF_8);
                        Bin.put64le(b, base + pos, t.nid);
                        Bin.put16le(b, base + pos + 8, nameoff);
                        b[base + pos + 10] = (byte) (int) (Integer) e[2];
                        System.arraycopy(nm, 0, b, base + nameoff, nm.length);
                        pos += 12;
                        nameoff += nm.length;
                    }
                    base += BLK;
                }
                s.put(b);
            }
            long total = 0, done = 0;
            for (Node f : L.files) total += f.size;
            byte[] buf = new byte[1 << 16];
            for (Node f : L.files) {
                MessageDigest fm = Bin.sha256();
                long n = 0;
                if (f.item.content != null) {
                    fm.update(f.item.content);
                    s.put(f.item.content);
                    n = f.item.content.length;
                } else {
                    try (InputStream in = src.open(f.item.member)) {
                        if (in == null) throw new IOException("the zip has no " + f.item.member);
                        for (int k; (k = in.read(buf)) > 0; ) {
                            n += k;
                            if (n > f.item.size) throw new IOException(f.item.path + ": larger than the allow-list size " + f.item.size);
                            fm.update(buf, 0, k);
                            s.put(buf, 0, k);
                            done += k;
                            if (pr != null) pr.at(done, total);
                        }
                    }
                }
                if (n != f.item.size) throw new IOException(f.item.path + ": " + n + " bytes, the allow-list says " + f.item.size);
                String h = Bin.hex(fm.digest());
                if (!h.equals(f.item.sha256)) throw new IOException(f.item.path + ": sha256 " + h.substring(0, 16) + "..., not the allow-listed one");
                s.pad();
            }
            if (s.written != L.bytes()) throw new IOException("internal: wrote " + s.written + " bytes, planned " + L.bytes());
            o.flush();
            if (o instanceof FileOutputStream) ((FileOutputStream) o).getFD().sync();
            ok = true;
        } finally {
            if (!ok) out.delete();
        }
        return Bin.hex(md.digest());
    }

    /** The volume name's bytes; a name longer than VOLUME_MAX would run into feature_incompat: refused. */
    static byte[] volume(String name) {
        byte[] v = name.getBytes(StandardCharsets.US_ASCII);
        if (v.length > VOLUME_MAX) throw new IllegalStateException("erofs volume name '" + name + "' longer than " + VOLUME_MAX + " bytes");
        return v;
    }

    /** the metadata blocks: superblock at 1024, then the inodes with their selinux xattr */
    static byte[] meta(Layout L) {
        byte[] b = new byte[(int) (L.metaBlocks * BLK)];
        int s = SB_OFFSET;
        Bin.put32le(b, s, MAGIC);
        // checksum 0, feature_compat 0 (no superblock checksum: an optional feature the kernel only checks when set)
        b[s + 12] = 12;                                   // blkszbits
        Bin.put16le(b, s + 14, (int) L.root.nid);
        Bin.put64le(b, s + 16, L.order.size());           // inos
        Bin.put64le(b, s + 24, BUILD_TIME);
        Bin.put32le(b, s + 36, L.blocks);
        // meta_blkaddr 0, xattr_blkaddr 0, uuid 0; the volume name inside its own 16 bytes, every feature flag 0
        byte[] vol = volume(VOLUME);
        System.arraycopy(vol, 0, b, s + VOLUME_AT, vol.length);
        byte[] label = (LABEL + "\0").getBytes(StandardCharsets.US_ASCII);
        for (Node n : L.order) {
            int o = (int) (n.nid * SLOT);
            Bin.put16le(b, o, 0);                         // compact, FLAT_PLAIN
            Bin.put16le(b, o + 2, XATTR_ICOUNT);
            Bin.put16le(b, o + 4, n.dir() ? 040755 : 0100644);
            Bin.put16le(b, o + 6, n.nlink);
            Bin.put32le(b, o + 8, n.size);
            Bin.put32le(b, o + 16, n.blk);
            Bin.put32le(b, o + 20, n.ino);
            // uid 0, gid 0; xattr ibody header (12 bytes, no shared xattrs), then the entry
            int x = o + 32 + 12;
            b[x] = 7;                                     // e_name_len ("selinux")
            b[x + 1] = 6;                                 // EROFS_XATTR_INDEX_SECURITY
            Bin.put16le(b, x + 2, label.length);
            System.arraycopy("selinux".getBytes(StandardCharsets.US_ASCII), 0, b, x + 4, 7);
            System.arraycopy(label, 0, b, x + 11, label.length);
        }
        return b;
    }

    static final class Sink {
        final OutputStream o;
        final MessageDigest md;
        long written;

        Sink(OutputStream o, MessageDigest md) { this.o = o; this.md = md; }

        void put(byte[] b) throws IOException { put(b, 0, b.length); }

        void put(byte[] b, int off, int n) throws IOException {
            o.write(b, off, n);
            md.update(b, off, n);
            written += n;
        }

        void pad() throws IOException {
            int r = (int) (written % BLK);
            if (r != 0) put(new byte[BLK - r]);
        }
    }

    /** Files of the layout by path (tests). */
    static Map<String, Long> sizes(Layout L) {
        Map<String, Long> m = new TreeMap<>();
        for (Node f : L.files) m.put(f.item.path, f.size);
        return m;
    }
}
