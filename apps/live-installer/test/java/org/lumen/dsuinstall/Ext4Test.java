// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.dir;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.scenario;
import static org.lumen.dsuinstall.Installs.z9x;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** The library that the stock keeps inside of an APEX: its ext4 payload is read without a mount, for the mount did not work in the trial of a Z9X. */
@ExtendWith(FreshFolder.class)
final class Ext4Test {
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

    /** a folder with every shape the reader must handle */
    static File tree(boolean groups, boolean big) throws IOException {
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

    static Engine.Check blobsCheck(Engine.Plan p) {
        for (Engine.Check c : p.checks) if (c.id.equals("blobs")) return c;
        return null;
    }

    static boolean logHas(Scenario s, String part) {
        for (String l : s.d.log) if (l.contains(part)) return true;
        return false;
    }

    static boolean eventHas(Scenario s, String part) {
        for (String e : s.d.events) if (e.contains(part)) return true;
        return false;
    }


    /**
     * The allow-list of an image on the fake of its projector, with made-up bytes: every source where that stock keeps it, the libraries of
     * the Z9X and the X50 inside the ext4 payload of an APEX file, those of the HB in a flattened folder, the others in the stock system,
     * system_ext, product and the running stock vendor. Another kind of path in a list fails here, for the installer has no rule for it.
     */
    private static void everySource(String model, String list) throws Exception {
        Scenario s = scenario(model, false);
        boolean flat = model.equals("hb");
        File sys = new File(s.root, "stock/system"), apex = dir();
        List<String> lines = Files.readAllLines(new File(System.getProperty("lumen.gsi"), list).toPath());
        StringBuilder out = new StringBuilder();
        int n = 0, inApex = 0;
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            if (line.startsWith("set=")) { out.append(line).append('\n'); continue; }
            n++;
            String[] f = line.trim().split("\\s+");
            byte[] content = ("fixture " + line).getBytes(StandardCharsets.US_ASCII), placed = content;
            StringBuilder options = new StringBuilder();
            for (String o : Arrays.asList(f).subList(3, f.length)) {
                if (o.startsWith("from=")) {
                    String sed = o.substring(o.indexOf(':') + 1);
                    byte[] original = ("another stock " + sed).getBytes(StandardCharsets.US_ASCII);
                    if (placed == content) {
                        StringBuilder b = new StringBuilder();
                        for (int k = 1; k <= 800; k++) b.append("<line ").append(k).append("/>\n");
                        original = placed = b.toString().getBytes(StandardCharsets.US_ASCII);
                        content = Blobs.deleteLines(placed, sed);
                    }
                    o = "from=" + Bin.hex(Bin.sha256(original)) + ":" + sed;
                }
                options.append(' ').append(o);
            }
            String src = f[2], vndk = "/apex/" + s.vndkName + "/";
            if (src.startsWith(vndk)) {
                inApex++;
                write(new File(flat ? new File(sys, "system/apex/com.android.vndk.current") : apex, src.substring(vndk.length())), placed);
            } else if (src.startsWith("/vendor/")) write(new File(s.vendorDir, src.substring(8)), placed);
            else if (src.startsWith("/system_ext/") || src.startsWith("/product/")) write(new File(s.root, "stock" + src), placed);
            else if (src.startsWith("/system/")) write(new File(sys, src), placed);
            else throw new AssertionError(model + ": no rule for " + src);
            out.append(Bin.hex(Bin.sha256(content))).append(' ').append(f[1]).append(' ').append(src).append(options).append('\n');
        }
        assertWithMessage(model + ": libraries in an APEX").that(inApex).isGreaterThan(0);
        if (!flat) s.stockApexPayload(Mkfs.apexPayload(apex));
        s.put(s.allowPath(), out.toString().getBytes(StandardCharsets.US_ASCII));
        Engine.Plan p = plan(s);
        assertWithMessage(model).that(failing(p)).isNull();
        assertWithMessage(model).that(p.blobs.rels).hasSize(n);
        assertWithMessage(model).that(logHas(s, flat ? "the flattened" : "ext4 payload read in-process")).isTrue();
        assertWithMessage(model).that(eventHas(s, "mount-image")).isFalse();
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

    // ---- the engine
    /** Z9X check reads the stock VNDK APEX in-process (ext4 payload), no loop mount */
    @Test
    void theApexOfTheStockNeedsNoMount() throws Exception {
        Scenario s = z9x();
        checkOk(s);
        assertWithMessage("no loop mount: " + s.d.events).that(eventHas(s, "mount-image")).isFalse();
        assertWithMessage("log names the in-process read").that(logHas(s, "ext4 payload read in-process")).isTrue();
        Engine.Plan p = plan(s);
        int i = p.blobs.rels.indexOf("etc/xgimi/libstagefright_foundation.so");
        assertWithMessage("collected").that(i >= 0).isTrue();
        assertWithMessage("source").that(p.blobs.sources.get(i)).isEqualTo("/apex/com.android.vndk.v34/lib/libstagefright_foundation.so");
    }

    /** a payload that is not ext4 (erofs) still goes through the read-only loop mount */
    @Test
    void anotherKindOfPayloadIsMounted() throws Exception {
        Scenario s = z9x();
        byte[] pl = rnd(64 * 1024);
        s.stockApexPayload(pl);
        s.d.payloadDirs.put(Bin.hex(Bin.sha256(pl)), s.stockApexDir.getPath());
        checkOk(s);
        assertWithMessage("loop mount used: " + s.d.events).that(eventHas(s, "mount-image apex_com.android.vndk.v34")).isTrue();
    }

    /** an unreadable stock APEX: the blobs line says why (not only 'not found') */
    @Test
    void aDamagedApexSaysWhy() throws Exception {
        Scenario s = z9x();
        byte[] pl = Mkfs.apexPayload(s.stockApexDir).clone();
        Bin.put32le(pl, 1024 + 4, 0x7ffffff0L);   // blocks_count far beyond the payload
        s.stockApexPayload(pl);
        String f = failing(plan(s));
        assertWithMessage("blobs fails: " + f).that(f != null && f.startsWith("blobs:")).isTrue();
        assertWithMessage("reason: " + f).that(f.contains("/apex/com.android.vndk.v34/lib/libstagefright_foundation.so") && f.contains("cannot be read") && f.contains("do not fit")).isTrue();
    }

    /** no stock VNDK APEX, or the file missing in it: the blobs line says which */
    @Test
    void aMissingApexSaysWhich() throws Exception {
        Scenario s = z9x();
        s.deleteStockVndk();
        String f = failing(plan(s));
        assertWithMessage("no APEX: " + f).that(f != null && f.contains("no stock APEX named com.android.vndk.v34")).isTrue();
        Scenario s2 = z9x();
        File t2 = dir();
        write(new File(t2, "lib/other.so"), rnd(100));
        s2.stockApexPayload(Mkfs.apexPayload(t2));
        String f2 = failing(plan(s2));
        assertWithMessage("missing file: " + f2).that(f2 != null && f2.contains("has no lib/libstagefright_foundation.so")).isTrue();
    }

    /** links in the stock APEX: relative stays in the APEX, absolute is a stock path (never the running system) */
    @Test
    void linksInsideAnApex() throws Exception {
        for (boolean abs : new boolean[] {false, true}) {
            Scenario s = z9x();
            byte[] foundation = Files.readAllBytes(new File(s.stockApexDir, "lib/libstagefright_foundation.so").toPath());
            File t2 = dir();
            if (abs) {
                link(new File(t2, "lib/libstagefright_foundation.so"), "/system_ext/lib/foundation_stock.so");
                write(new File(s.root, "stock/system_ext/lib/foundation_stock.so"), foundation);
                write(new File(s.root, "running/system_ext/lib/foundation_stock.so"), "GSI copy".getBytes(StandardCharsets.US_ASCII));
                write(new File(t2, "lib/keep"), new byte[1]);
            } else {
                write(new File(t2, "lib64/real.so"), foundation);
                link(new File(t2, "lib/libstagefright_foundation.so"), "../lib64/real.so");
            }
            s.stockApexPayload(Mkfs.apexPayload(t2));
            Engine.Plan p = plan(s);
            Engine.Check b = blobsCheck(p);
            assertWithMessage((abs ? "absolute" : "relative") + " link: " + failing(p)).that(b != null && b.level == Engine.OK).isTrue();
        }
    }

    /** every source of the real allow-lists resolves the way that stock keeps it (Z9X, X50, HB) */
    @Test
    void everySourceOfTheListsIsFound() throws Exception {
        everySource("z9x", "release/ota/image/blobs_allow.txt");
        everySource("x50", "devices/g0111/image/x50_blobs_allow.txt");
        everySource("hb", "devices/g0130/image/blobs_allow.txt");
    }
}
