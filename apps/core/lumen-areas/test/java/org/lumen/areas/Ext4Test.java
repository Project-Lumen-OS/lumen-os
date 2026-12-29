// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The reader of ext4 against file systems that mke2fs has made. */
final class Ext4Test {
    @TempDir Path folder;

    static final Random RND = new Random(34);

    static byte[] rnd(int n) { byte[] b = new byte[n]; RND.nextBytes(b); return b; }

    static void write(File f, byte[] b) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), b);
    }

    static void link(File f, String target) throws IOException {
        f.getParentFile().mkdirs();
        Files.createSymbolicLink(f.toPath(), new File(target).toPath());
    }

    private File dir() throws IOException { return Files.createTempDirectory(folder, "tree").toFile(); }

    /** a folder with every shape the reader must handle */
    private File tree(boolean groups, boolean big) throws IOException {
        File d = dir();
        write(new File(d, "lib/a.so"), rnd(5000));
        write(new File(d, "lib/libstagefright_foundation.so"), rnd(129888));
        write(new File(d, "lib64/libstagefright_foundation.so"), rnd(271136));
        write(new File(d, "lib/empty"), new byte[0]);
        byte[] sparse = new byte[40 * 12288];
        for (int i = 0; i < 40; i++) System.arraycopy(rnd(4096), 0, sparse, i * 12288, 4096);   // 4 KiB data, an 8 KiB hole
        write(new File(d, "lib/sparse.bin"), sparse);
        link(new File(d, "lib/short"), "a.so");
        link(new File(d, "lib/long"), "/system/lib/" + "x".repeat(70) + "/libstagefright_foundation.so");
        for (int i = 0; i < 600; i++) write(new File(d, String.format("many/f%03d.so", i)), ("file " + i).getBytes(StandardCharsets.US_ASCII));
        write(new File(d, "deep/a/b/c/d/e/leaf.txt"), "leaf".getBytes(StandardCharsets.US_ASCII));
        if (groups) for (int i = 0; i < 10; i++) write(new File(d, "g" + i + "/x.bin"), rnd(3000));
        if (big) write(new File(d, "big.bin"), rnd(400 * 1024));   // 1 KiB blocks: direct, single and double indirect
        return d;
    }

    static Ext4 fs(byte[] img) throws IOException {
        File f = File.createTempFile("x4_", ".img");
        Files.write(f.toPath(), img);
        return Ext4.open(f, 0, img.length);
    }

    /** every entry of src is in the image with the same type, bytes and link target, and nothing else is; returns the highest inode */
    static long same(Ext4 x, Ext4.Inode dir, File src, String rel) throws IOException {
        Map<String, Long> m = new LinkedHashMap<>(x.list(dir));
        m.remove(".");
        m.remove("..");
        if (rel.isEmpty()) m.remove("lost+found");
        String[] names = src.list();
        Arrays.sort(names);
        assertWithMessage("entries of /" + rel).that(new TreeSet<>(m.keySet())).isEqualTo(new TreeSet<>(Arrays.asList(names)));
        long top = dir.ino;
        for (String n : names) {
            File f = new File(src, n);
            Ext4.Inode in = x.inode(m.get(n));
            top = Math.max(top, in.ino);
            String r = rel + "/" + n;
            if (Files.isSymbolicLink(f.toPath())) {
                assertWithMessage(r + " is a link").that(in.isLink()).isTrue();
                assertWithMessage("target of " + r).that(x.linkTarget(in)).isEqualTo(Files.readSymbolicLink(f.toPath()).toString());
            } else if (f.isDirectory()) {
                assertWithMessage(r + " is a folder").that(in.isDir()).isTrue();
                top = Math.max(top, same(x, in, f, r.substring(1)));
            } else {
                assertWithMessage(r + " is a file").that(in.isFile()).isTrue();
                assertWithMessage("bytes of " + r).that(Arrays.equals(x.read(in, 64L << 20), Files.readAllBytes(f.toPath()))).isTrue();
            }
        }
        return top;
    }

    static Ext4.Inode at(Ext4 x, String path) throws IOException {
        Ext4.Inode cur = x.root();
        for (String c : path.split("/")) cur = x.inode(x.child(cur, c));
        return cur;
    }

    /** reader = source tree: 4 KiB blocks, extents, 64-bit, metadata_csum, hashed folder, links */
    @Test
    void extentsAndHashedFolders() throws Exception {
        File src = tree(false, false);
        Ext4 x = fs(Mkfs.image(src, 8 << 20, "-t", "ext4", "-b", "4096", "-O", "^has_journal", "-I", "256"));
        same(x, x.root(), src, "");
        Ext4.Inode many = at(x, "many");
        assertWithMessage("the 600-entry folder spans several blocks (hashed)").that(x.read(many, 1 << 20).length > 4096).isTrue();
        Ext4.Inode sp = at(x, "lib/sparse.bin");
        assertWithMessage("extents").that((sp.flags & Ext4.FL_EXTENTS) != 0).isTrue();
        assertWithMessage("the sparse file has one extent per data piece: " + x.runs(sp).size()).that(x.runs(sp).size() >= 40).isTrue();
        assertWithMessage("the sparse file's extents need a tree (depth > 0)").that(Bin.u16le(sp.block, 6) > 0).isTrue();
    }

    /** reader = source tree: 1 KiB blocks, files spread over many groups (64-bit descriptors), extent tree */
    @Test
    void smallBlocksInManyGroups() throws Exception {
        File src = tree(true, false);
        Ext4 x = fs(Mkfs.image(src, 12 << 20, "-t", "ext4", "-b", "1024", "-O", "^has_journal", "-g", "1024", "-N", "1200"));
        assertWithMessage("64-bit descriptors").that(x.descSize).isEqualTo(64);
        long top = same(x, x.root(), src, "");
        assertWithMessage("inodes beyond the first groups were read: top " + top + ", " + x.inodesPerGroup + " per group").that(top > 3L * x.inodesPerGroup).isTrue();
    }

    /** reader = source tree: block maps (no extents), direct, single and double indirect, holes, 32-bit descriptors */
    @Test
    void blockMapsWithHoles() throws Exception {
        File src = tree(true, true);
        Ext4 x = fs(Mkfs.image(src, 12 << 20, "-t", "ext4", "-b", "1024", "-O", "^has_journal,^extent,^64bit,^flex_bg,^metadata_csum", "-g", "1024", "-N", "1200"));
        assertWithMessage("32-bit descriptors").that(x.descSize).isEqualTo(32);
        long top = same(x, x.root(), src, "");
        assertWithMessage("inodes beyond the first groups: top " + top).that(top > 3L * x.inodesPerGroup).isTrue();
        Ext4.Inode big = at(x, "big.bin");
        assertWithMessage("big.bin is block-mapped").that((big.flags & Ext4.FL_EXTENTS) == 0).isTrue();
        assertWithMessage("big.bin needs the double indirect block").that(big.size > (12 + 256) * 1024L).isTrue();
        assertWithMessage("double indirect pointer set").that(Bin.u32le(big.block, 13 * 4) != 0).isTrue();
        Ext4.Inode sp = at(x, "lib/sparse.bin");
        boolean hole = false;
        for (int i = 0; i < 12; i++) if (Bin.u32le(sp.block, i * 4) == 0) hole = true;
        assertWithMessage("the sparse file has holes in its block map").that(hole).isTrue();
    }

    /** reader = source tree: ext2 style, 2 KiB blocks, 128-byte inodes */
    @Test
    void theOldStyle() throws Exception {
        File src = tree(false, false);
        Ext4 x = fs(Mkfs.image(src, 8 << 20, "-t", "ext2", "-b", "2048", "-I", "128"));
        same(x, x.root(), src, "");
    }

    /** reader refuses what it cannot read: inline data, no ext4 magic, a short region, unknown features */
    @Test
    void whatItCannotReadIsRefused() throws Exception {
        File src = dir();
        write(new File(src, "tiny"), "inline!".getBytes(StandardCharsets.US_ASCII));
        byte[] img = Mkfs.image(src, 2 << 20, "-t", "ext4", "-b", "4096", "-O", "^has_journal,inline_data", "-I", "256");
        Ext4 x = fs(img);
        Ext4.Inode tiny = x.inode(x.child(x.root(), "tiny"));
        assertWithMessage("fixture: tiny is inline").that((tiny.flags & Ext4.FL_INLINE_DATA) != 0).isTrue();
        String e = null;
        try { x.read(tiny, 1 << 20); } catch (IOException ex) { e = ex.getMessage(); }
        assertWithMessage("inline data refused: " + e).that(e != null && e.contains("inline")).isTrue();
        byte[] bad = img.clone();
        bad[1024 + 0x38] = 0;
        e = null;
        try { fs(bad); } catch (IOException ex) { e = ex.getMessage(); }
        assertWithMessage("no magic: " + e).that(e != null && e.contains("not ext4")).isTrue();
        File f = File.createTempFile("x4_", ".img");
        Files.write(f.toPath(), img);
        e = null;
        try { Ext4.open(f, 0, img.length / 2); } catch (IOException ex) { e = ex.getMessage(); }
        assertWithMessage("short region: " + e).that(e != null && e.contains("do not fit")).isTrue();
        byte[] comp = img.clone();
        comp[1024 + 0x60] |= 1;   // INCOMPAT_COMPRESSION
        e = null;
        try { fs(comp); } catch (IOException ex) { e = ex.getMessage(); }
        assertWithMessage("unknown feature: " + e).that(e != null && e.contains("features")).isTrue();
    }
}
