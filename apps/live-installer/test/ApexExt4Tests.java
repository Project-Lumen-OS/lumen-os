// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.lumen.dsuinstall.DsuTests.check;
import static org.lumen.dsuinstall.DsuTests.checkOk;
import static org.lumen.dsuinstall.DsuTests.dir;
import static org.lumen.dsuinstall.DsuTests.eq;
import static org.lumen.dsuinstall.DsuTests.failing;
import static org.lumen.dsuinstall.DsuTests.plan;
import static org.lumen.dsuinstall.DsuTests.t;

/**
 * Stock APEX files in the in-trial check (live Z9X 2026-11-11: "etc/xgimi/libstagefright_foundation.so: not found in
 * the stock slot"; the stock VNDK APEX of 6.15.58 is /system/apex/com.android.vndk.current.apex with an ext4
 * apex_payload.img, which the trial could only reach through a loop mount). The engine now reads ext4 payloads
 * in-process ({@link Ext4}). Here: the reader against real mke2fs images of every layout it claims (and the refusals),
 * the real stock Z9X VNDK APEX when -Dstockapex=PATH is given (never committed), the engine on the fake Z9X / X50 with
 * a real ext4 payload and no loop device, the loop fallback for other payload types, the reasons in the check's text,
 * links inside the APEX, and every source path of the real allow-lists of the Z9X, X50 and HB images resolved the way
 * that stock keeps it. Every case name starts with "apex-ext4" (tools/devices/test/dsu_apex_mutate.py runs
 * -Donly=apex-ext4).
 */
final class ApexExt4Tests {
    private ApexExt4Tests() {}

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
    static File tree(String n, boolean groups, boolean big) throws IOException {
        File d = dir(n);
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
        File f = File.createTempFile("x4_", ".img", DsuTests.tmp);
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
        eq(new java.util.TreeSet<>(m.keySet()), new java.util.TreeSet<>(Arrays.asList(names)), "entries of /" + rel);
        long top = dir.ino;
        for (String n : names) {
            File f = new File(src, n);
            Ext4.Inode in = x.inode(m.get(n));
            top = Math.max(top, in.ino);
            String r = rel + "/" + n;
            if (Files.isSymbolicLink(f.toPath())) {
                check(in.isLink(), r + " is a link");
                eq(x.linkTarget(in), Files.readSymbolicLink(f.toPath()).toString(), "target of " + r);
            } else if (f.isDirectory()) {
                check(in.isDir(), r + " is a folder");
                top = Math.max(top, same(x, in, f, r.substring(1)));
            } else {
                check(in.isFile(), r + " is a file");
                check(Arrays.equals(x.read(in, 64L << 20), Files.readAllBytes(f.toPath())), "bytes of " + r);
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

    static void all() {
        t("apex-ext4: reader = source tree: 4 KiB blocks, extents, 64-bit, metadata_csum, hashed folder, links", () -> {
            File src = tree("x4a", false, false);
            Ext4 x = fs(Mkfs.image(src, 8 << 20, "-t", "ext4", "-b", "4096", "-O", "^has_journal", "-I", "256"));
            same(x, x.root(), src, "");
            Ext4.Inode many = at(x, "many");
            check(x.read(many, 1 << 20).length > 4096, "the 600-entry folder spans several blocks (hashed)");
            Ext4.Inode sp = at(x, "lib/sparse.bin");
            check((sp.flags & Ext4.FL_EXTENTS) != 0, "extents");
            check(x.runs(sp).size() >= 40, "the sparse file has one extent per data piece: " + x.runs(sp).size());
            check(Bin.u16le(sp.block, 6) > 0, "the sparse file's extents need a tree (depth > 0)");
        });
        t("apex-ext4: reader = source tree: 1 KiB blocks, files spread over many groups (64-bit descriptors), extent tree", () -> {
            File src = tree("x4b", true, false);
            Ext4 x = fs(Mkfs.image(src, 12 << 20, "-t", "ext4", "-b", "1024", "-O", "^has_journal", "-g", "1024", "-N", "1200"));
            eq(x.descSize, 64, "64-bit descriptors");
            long top = same(x, x.root(), src, "");
            check(top > 3L * x.inodesPerGroup, "inodes beyond the first groups were read: top " + top + ", " + x.inodesPerGroup + " per group");
        });
        t("apex-ext4: reader = source tree: block maps (no extents), direct, single and double indirect, holes, 32-bit descriptors", () -> {
            File src = tree("x4c", true, true);
            Ext4 x = fs(Mkfs.image(src, 12 << 20, "-t", "ext4", "-b", "1024", "-O", "^has_journal,^extent,^64bit,^flex_bg,^metadata_csum", "-g", "1024", "-N", "1200"));
            eq(x.descSize, 32, "32-bit descriptors");
            long top = same(x, x.root(), src, "");
            check(top > 3L * x.inodesPerGroup, "inodes beyond the first groups: top " + top);
            Ext4.Inode big = at(x, "big.bin");
            check((big.flags & Ext4.FL_EXTENTS) == 0, "big.bin is block-mapped");
            check(big.size > (12 + 256) * 1024L, "big.bin needs the double indirect block");
            check(Bin.u32le(big.block, 13 * 4) != 0, "double indirect pointer set");
            Ext4.Inode sp = at(x, "lib/sparse.bin");
            boolean hole = false;
            for (int i = 0; i < 12; i++) if (Bin.u32le(sp.block, i * 4) == 0) hole = true;
            check(hole, "the sparse file has holes in its block map");
        });
        t("apex-ext4: reader = source tree: ext2 style, 2 KiB blocks, 128-byte inodes", () -> {
            File src = tree("x4d", false, false);
            Ext4 x = fs(Mkfs.image(src, 8 << 20, "-t", "ext2", "-b", "2048", "-I", "128"));
            same(x, x.root(), src, "");
        });
        t("apex-ext4: reader refuses what it cannot read: inline data, no ext4 magic, a short region, unknown features", () -> {
            File src = dir("x4e");
            write(new File(src, "tiny"), "inline!".getBytes(StandardCharsets.US_ASCII));
            byte[] img = Mkfs.image(src, 2 << 20, "-t", "ext4", "-b", "4096", "-O", "^has_journal,inline_data", "-I", "256");
            Ext4 x = fs(img);
            Ext4.Inode tiny = x.inode(x.child(x.root(), "tiny"));
            check((tiny.flags & Ext4.FL_INLINE_DATA) != 0, "fixture: tiny is inline");
            String e = null;
            try { x.read(tiny, 1 << 20); } catch (IOException ex) { e = ex.getMessage(); }
            check(e != null && e.contains("inline"), "inline data refused: " + e);
            byte[] bad = img.clone();
            bad[1024 + 0x38] = 0;
            e = null;
            try { fs(bad); } catch (IOException ex) { e = ex.getMessage(); }
            check(e != null && e.contains("not ext4"), "no magic: " + e);
            File f = File.createTempFile("x4_", ".img", DsuTests.tmp);
            Files.write(f.toPath(), img);
            e = null;
            try { Ext4.open(f, 0, img.length / 2); } catch (IOException ex) { e = ex.getMessage(); }
            check(e != null && e.contains("do not fit"), "short region: " + e);
            byte[] comp = img.clone();
            comp[1024 + 0x60] |= 1;   // INCOMPAT_COMPRESSION
            e = null;
            try { fs(comp); } catch (IOException ex) { e = ex.getMessage(); }
            check(e != null && e.contains("features"), "unknown feature: " + e);
        });
        String real = System.getProperty("stockapex", "");
        if (real.isEmpty()) System.out.println("skip apex-ext4: the real stock Z9X VNDK APEX (no -Dstockapex=PATH)");
        else t("apex-ext4: the real stock Z9X 6.15.58 VNDK APEX gives both allow-listed libstagefright_foundation files", () -> {
            File f = new File(real);
            Apex.Payload pl = Apex.payload(f, dir("x4r"));
            eq(pl.name, "com.android.vndk.v34", "APEX name");
            check(Ext4.isExt4(pl.file, pl.offset, pl.size), "ext4 payload");
            Ext4 x = Ext4.open(pl.file, pl.offset, pl.size);
            Map<String, String> want = new LinkedHashMap<>();
            for (String l : realAllow("release/ota/image/blobs_allow.txt"))
                if (l.split("\\s+")[2].startsWith("/apex/com.android.vndk.v34/")) want.put(l.split("\\s+")[2].substring("/apex/com.android.vndk.v34/".length()), l.split("\\s+")[0]);
            eq(want.size(), 2, "the Z9X list names 2 VNDK files");
            for (Map.Entry<String, String> w : want.entrySet())
                eq(Bin.hex(Bin.sha256(x.read(at(x, w.getKey()), 64L << 20))), w.getValue(), w.getKey());
        });

        // ---- the engine
        t("apex-ext4: Z9X check reads the stock VNDK APEX in-process (ext4 payload), no loop mount", () -> {
            Scenario s = Z9xTests.z9x("x4z");
            checkOk(s);
            check(!eventHas(s, "mount-image"), "no loop mount: " + s.d.events);
            check(logHas(s, "ext4 payload read in-process"), "log names the in-process read");
            Engine.Plan p = plan(s);
            int i = p.blobs.rels.indexOf("etc/xgimi/libstagefright_foundation.so");
            check(i >= 0, "collected");
            eq(p.blobs.sources.get(i), "/apex/com.android.vndk.v34/lib/libstagefright_foundation.so", "source");
        });
        t("apex-ext4: X50 check reads the stock VNDK APEX in-process too", () -> {
            Scenario s = DsuTests.x50("x4x");
            Engine.Plan p = plan(s);
            Engine.Check b = blobsCheck(p);
            check(b != null && b.level == Engine.OK, "blobs " + (b == null ? "missing" : b.text) + " / " + failing(p));
            check(!eventHas(s, "mount-image"), "no loop mount: " + s.d.events);
        });
        t("apex-ext4: a payload that is not ext4 (erofs) still goes through the read-only loop mount", () -> {
            Scenario s = Z9xTests.z9x("x4f");
            byte[] pl = rnd(64 * 1024);
            s.stockApexPayload(pl);
            s.d.payloadDirs.put(Bin.hex(Bin.sha256(pl)), s.stockApexDir.getPath());
            checkOk(s);
            check(eventHas(s, "mount-image apex_com.android.vndk.v34"), "loop mount used: " + s.d.events);
        });
        t("apex-ext4: an unreadable stock APEX: the blobs line says why (not only 'not found')", () -> {
            Scenario s = Z9xTests.z9x("x4u");
            byte[] pl = Mkfs.apexPayload(s.stockApexDir).clone();
            Bin.put32le(pl, 1024 + 4, 0x7ffffff0L);   // blocks_count far beyond the payload
            s.stockApexPayload(pl);
            String f = failing(plan(s));
            check(f != null && f.startsWith("blobs:"), "blobs fails: " + f);
            check(f.contains("/apex/com.android.vndk.v34/lib/libstagefright_foundation.so") && f.contains("cannot be read") && f.contains("do not fit"), "reason: " + f);
        });
        t("apex-ext4: no stock VNDK APEX, or the file missing in it: the blobs line says which", () -> {
            Scenario s = Z9xTests.z9x("x4n");
            s.deleteStockVndk();
            String f = failing(plan(s));
            check(f != null && f.contains("no stock APEX named com.android.vndk.v34"), "no APEX: " + f);
            Scenario s2 = Z9xTests.z9x("x4m");
            File t2 = dir("x4m-apex");
            write(new File(t2, "lib/other.so"), rnd(100));
            s2.stockApexPayload(Mkfs.apexPayload(t2));
            String f2 = failing(plan(s2));
            check(f2 != null && f2.contains("has no lib/libstagefright_foundation.so"), "missing file: " + f2);
        });
        t("apex-ext4: links in the stock APEX: relative stays in the APEX, absolute is a stock path (never the running system)", () -> {
            for (boolean abs : new boolean[] {false, true}) {
                Scenario s = Z9xTests.z9x(abs ? "x4la" : "x4lr");
                byte[] foundation = Files.readAllBytes(new File(s.stockApexDir, "lib/libstagefright_foundation.so").toPath());
                File t2 = dir("x4l-apex");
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
                check(b != null && b.level == Engine.OK, (abs ? "absolute" : "relative") + " link: " + failing(p));
            }
        });
        t("apex-ext4: every source of the real allow-lists resolves the way that stock keeps it (Z9X, X50, HB)", () -> {
            realList("z9x", "release/ota/image/blobs_allow.txt", false);
            realList("x50", "devices/g0111/image/x50_blobs_allow.txt", false);
            realList("hb", "devices/g0130/image/blobs_allow.txt", false);
        });
        if (!real.isEmpty()) t("apex-ext4: the real Z9X allow-list against the real stock VNDK APEX file, through the engine", () -> {
            realList("z9x", "release/ota/image/blobs_allow.txt", true);
        });
    }

    static List<String> realAllow(String rel) throws IOException {
        String gsi = System.getProperty("gsi", "");
        if (gsi.isEmpty()) throw new IOException("no -Dgsi (the repo root)");
        List<String> out = new ArrayList<>();
        for (String l : new String(Files.readAllBytes(new File(gsi, rel).toPath()), StandardCharsets.UTF_8).split("\n")) {
            String x = l.trim();
            if (x.isEmpty() || x.startsWith("#") || x.startsWith("set=")) continue;
            out.add(x);
        }
        return out;
    }

    /**
     * The real allow-list of an image on the fake of its projector: every line's source placed where that stock
     * keeps it, with made-up bytes (or, realApex, the REAL stock Z9X VNDK APEX file for the /apex lines, with their
     * real sha256): the Z9X / X50 VNDK files inside the ext4 payload of /system/apex/com.android.vndk.current.apex,
     * the HB ones in the flattened /system/apex/com.android.vndk.current folder, the others in the stock system /
     * system_ext / product / the running stock vendor. A source of any other kind fails this test, so a new kind of
     * stock path needs the resolver (Engine.Stock) and this model first.
     */
    static void realList(String model, String rel, boolean realApex) throws Exception {
        Scenario s = new Scenario(dir("x4real-" + model), false, model);
        String gsi = System.getProperty("gsi", "");
        Blobs.Allow parsed = Blobs.parse(new String(Files.readAllBytes(new File(gsi, rel).toPath()), StandardCharsets.UTF_8));
        boolean flat = model.equals("hb");
        File sys = new File(s.root, "stock/system");
        File apexTree = dir("x4real-apex-" + model);
        StringBuilder out = new StringBuilder("set=" + parsed.set + "\n");
        List<String> rels = new ArrayList<>();
        int apexLines = 0;
        for (String line : realAllow(rel)) {
            String[] f = line.split("\\s+");
            String sha = f[0], r = f[1], src = f[2];
            byte[] content = ("fixture " + model + " " + r + " " + RND.nextLong()).getBytes(StandardCharsets.US_ASCII);
            byte[] placed = content;
            List<String> opts = new ArrayList<>();
            for (int i = 3; i < f.length; i++) {
                if (f[i].startsWith("from=")) {
                    String sed = f[i].substring(f[i].indexOf(':') + 1);
                    if (placed == content) {
                        StringBuilder orig = new StringBuilder();
                        for (int k = 1; k <= 800; k++) orig.append("<line ").append(k).append(' ').append(r).append("/>\n");
                        placed = orig.toString().getBytes(StandardCharsets.US_ASCII);
                        content = Blobs.deleteLines(placed, sed);
                        opts.add("from=" + Bin.hex(Bin.sha256(placed)) + ":" + sed);
                    } else {
                        opts.add("from=" + Bin.hex(Bin.sha256(("another stock " + sed).getBytes(StandardCharsets.US_ASCII))) + ":" + sed);
                    }
                } else opts.add(f[i]);
            }
            String kind;
            if (src.startsWith("/apex/")) {
                String[] c = src.substring(6).split("/", 2);
                eq(c[0], s.vndkName, model + ": the only stock APEX the fake models is the VNDK one (" + src + ")");
                apexLines++;
                kind = flat ? "flattened APEX folder" : "ext4 APEX payload";
                if (realApex) {
                    content = null;   // the real file's own bytes, the real sha256
                } else if (flat) {
                    write(new File(sys, "system/apex/com.android.vndk.current/" + c[1]), placed);
                } else {
                    write(new File(apexTree, c[1]), placed);
                }
            } else {
                File base;
                String rest;
                if (src.startsWith("/system_ext/")) { base = new File(s.root, "stock/system_ext"); rest = src.substring(12); kind = "stock system_ext"; }
                else if (src.startsWith("/product/")) { base = new File(s.root, "stock/product"); rest = src.substring(9); kind = "stock product"; }
                else if (src.startsWith("/vendor/")) { base = s.vendorDir; rest = src.substring(8); kind = "running stock vendor"; }
                else if (src.startsWith("/system/")) { base = sys; rest = src.substring(1); kind = "stock system"; }
                else throw new AssertionError(model + ": " + src + " is a kind of stock source the in-trial resolver has no rule for");
                File to = new File(base, rest);
                for (File p = to.getParentFile(); p != null && !p.equals(base); p = p.getParentFile())
                    check(!Files.isSymbolicLink(p.toPath()), model + ": " + src + " runs through a link in the fake (" + p + ")");
                write(to, placed);
            }
            out.append(content == null ? sha : Bin.hex(Bin.sha256(content))).append(' ').append(r).append(' ').append(src);
            for (String o : opts) out.append(' ').append(o);
            out.append('\n');
            rels.add(r + " <- " + kind);
        }
        check(apexLines > 0, model + ": the list has stock APEX sources");
        if (!flat) {
            if (realApex) {
                Files.copy(new File(System.getProperty("stockapex")).toPath(), s.stockApexFile().toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } else {
                s.stockApexPayload(Mkfs.apexPayload(apexTree));
            }
        }
        s.put(s.allowPath(), out.toString().getBytes(StandardCharsets.US_ASCII));
        Engine.Plan p = plan(s);
        Engine.Check b = blobsCheck(p);
        check(b != null && b.level == Engine.OK, model + ": " + (b == null ? "no blobs line: " + failing(p) : b.text));
        eq(p.blobs.rels.size(), rels.size(), model + ": every line collected " + rels);
        if (flat) check(logHas(s, "the flattened"), model + ": the flattened APEX folder was used");
        else {
            check(logHas(s, "ext4 payload read in-process"), model + ": read in-process");
            check(!eventHas(s, "mount-image"), model + ": no loop mount");
        }
        System.out.println("     " + model + (realApex ? " (real stock APEX)" : "") + ": " + rels);
    }
}
