// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Host tests of the DSU installer (no JUnit: java -cp ... org.lumen.dsuinstall.DsuTests). Formats against real stock
 * bytes where we have them (HB / X50 super heads: -Dheads=hb:PATH,x50:PATH, never committed), the installer's
 * pinned BCB, and end-to-end runs of check / dry / install on the fake HB of {@link Scenario}, with the invariant
 * that nothing outside the plan changed.
 */
public final class DsuTests {
    static int pass, fail;
    static final List<String> failed = new ArrayList<>();
    /** each red case with its reason, printed again right above the last line: a red case of a long run (a JVM out
     * of heap, full lane 47407014973) is far above the tail a CI log shows */
    static final List<String> reasons = new ArrayList<>();
    static File tmp;

    interface Case { void run() throws Exception; }

    static void t(String name, Case c) {
        String only = System.getProperty("only", "");
        if (!only.isEmpty() && !name.contains(only)) return;
        try {
            c.run();
            pass++;
            System.out.println("ok   " + name);
        } catch (Throwable e) {
            fail++;
            failed.add(name);
            reasons.add(name + ": " + e);
            System.out.println("FAIL " + name + ": " + e);
            if (System.getenv("DSU_TRACE") != null) e.printStackTrace(System.out);
            // the mutators: a mutant is killed by its first red case, the rest would only cost time (the fixtures go
            // with the shutdown hook)
            if (System.getenv("DSU_FAILFAST") != null) {
                System.out.flush();
                System.exit(1);
            }
        } finally {
            // every case makes its own projector with a whole super partition, 100 MB and more, and no other case reads it
            File[] left = tmp == null ? null : tmp.listFiles();
            if (left != null) for (File f : left) deleteTree(f);
        }
    }

    static void check(boolean b, String m) { if (!b) throw new AssertionError(m); }

    static void eq(Object a, Object b, String m) { if (a == null ? b != null : !a.equals(b)) throw new AssertionError(m + ": " + a + " != " + b); }

    static File dir(String n) throws IOException { return Files.createTempDirectory(tmp.toPath(), n).toFile(); }

    static final PrintStream QUIET = new PrintStream(new ByteArrayOutputStream());

    static Scenario hb(String n) throws Exception { return new Scenario(dir(n)); }

    static Scenario x50(String n) throws Exception { return new Scenario(dir(n), false, "x50"); }

    static String checkOk(Scenario s) {
        int rc = RootMain.run(s.d, "check", null, QUIET);
        String id = s.d.prop("sys.lumen.dsu.plan");
        if (rc != 0) throw new AssertionError("check failed: " + new Engine(s.d, null).check().checks);
        s.d.props.put(Engine.FW_CONSENT, id);   // the user allowed the copy of the XGIMI files (the app's dialog)
        return id;
    }

    static Engine.Plan plan(Scenario s) { return new Engine(s.d, null).check(); }

    static String failing(Engine.Plan p) {
        for (Engine.Check c : p.checks) if (c.level == Engine.FAIL) return c.id + ": " + c.text;
        return null;
    }

    static void refused(Scenario s, String id, String contains) {
        Engine.Plan p = plan(s);
        String f = failing(p);
        check(f != null, "expected a refusal (" + id + ")");
        check(f.startsWith(id + ":"), "refused by " + f + ", want " + id);
        if (contains != null) check(f.contains(contains), "refusal text '" + f + "' lacks '" + contains + "'");
    }

    public static void main(String[] args) throws Exception {
        // under $TMPDIR (java.io.tmpdir ignores it on macOS). What a case made goes with the case, and the rest on any exit
        String t = System.getenv("TMPDIR");
        File root = t != null && new File(t).isDirectory() ? new File(t)
                : new File(System.getProperty("java.io.tmpdir"));
        tmp = Files.createTempDirectory(root.toPath(), "dsu_tests").toFile();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> deleteTree(tmp)));
        formats();
        planning();
        endToEnd();
        x50EndToEnd();
        refusals();
        revisions();
        failures();
        GoogleTests.all();
        Z9xTests.all();
        X50Tests.all();
        SlotSetTests.all();
        String parts = System.getProperty("slotparts", "");
        if (parts.isEmpty()) System.out.println("skip the real slot partitions (no -Dslotparts=DIR, see SlotSetTests.realParts)");
        else SlotSetTests.realParts(new File(parts));
        String kernels = System.getProperty("kernels", "");
        if (kernels.isEmpty()) System.out.println("skip the real kernels (no -Dkernels=DIR, see SlotSetTests.realKernels)");
        else SlotSetTests.realKernels(new File(kernels));
        OtaTests.all();
        CowClearTests.all();
        BegunTests.all();
        ApexExt4Tests.all();
        for (String r : reasons) System.out.println("red: " + r);
        System.out.println(pass + " passed, " + fail + " failed" + (failed.isEmpty() ? "" : ": " + failed));
        deleteTree(tmp);
        System.exit(fail == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------------------------------------ formats
    static void formats() throws Exception {
        t("bcab: HB stock bytes decode and re-encode byte for byte", () -> {
            Misc.Bcab b = Misc.decode(Scenario.HB_BCAB);
            eq(b.suffix, "a", "suffix");
            eq(b.slots[0].toString(), "priority 15, tries 2, successful 1", "slot a");
            eq(b.slots[1].toString(), "priority 14, tries 3, successful 0", "slot b");
            check(Arrays.equals(Misc.encode(b), Scenario.HB_BCAB), "re-encode differs");
        });
        t("bcab: setActive(b) on the HB block = libboot_control (a drops to 14, b 15/6, successful bits kept)", () -> {
            Misc.Bcab n = Misc.afterSetActive(Misc.decode(Scenario.HB_BCAB), 1, 0);
            eq(n.describe(), "a: priority 14, tries 2, successful 1; b: priority 15, tries 6, successful 0", "after");
            eq(Misc.checkSwitched(Misc.decode(Scenario.HB_BCAB), n, 1, 0), null, "accepted");
            check(Misc.checkSwitched(Misc.decode(Scenario.HB_BCAB), Misc.decode(Scenario.HB_BCAB), 1, 0) != null, "unchanged block must not pass");
        });
        t("bcab: checkSwitched refuses what MBOOT (U-Boot android_ab) would not boot: target or stock verity-corrupted, stock tries 0", () -> {
            Misc.Bcab b0 = Misc.decode(Scenario.HB_BCAB);
            Misc.Bcab tv = Misc.afterSetActive(b0, 1, 0); tv.slots[1].verityCorrupted = 1;
            check(String.valueOf(Misc.checkSwitched(b0, tv, 1, 0)).contains("verity"), "target verity-corrupted passed");
            Misc.Bcab sv = Misc.afterSetActive(b0, 1, 0); sv.slots[0].verityCorrupted = 1;
            check(String.valueOf(Misc.checkSwitched(b0, sv, 1, 0)).contains("no fallback"), "stock verity-corrupted passed");
            Misc.Bcab b1 = Misc.decode(Scenario.HB_BCAB); b1.slots[0].tries = 0;
            Misc.Bcab st = Misc.afterSetActive(b1, 1, 0);
            check(String.valueOf(Misc.checkSwitched(b1, st, 1, 0)).contains("no fallback"), "stock tries 0 passed");
        });
        t("bcab: X50 stock misc (full dump 2026-11-08) decodes; AOSP libboot_control layout, the HB bytes", () -> {
            Misc.Bcab b = Misc.decode(Scenario.X50_BCAB);
            eq(b.describe(), "a: priority 15, tries 2, successful 1; b: priority 14, tries 3, successful 0", "slots");
            eq(b.nbSlot, 2, "slots");
            check(Arrays.equals(Scenario.X50_BCAB, Scenario.HB_BCAB), "X50 block differs from the HB block");
            eq(Misc.afterSetActive(b, 1, 0).describe(), "a: priority 14, tries 2, successful 1; b: priority 15, tries 6, successful 0", "after setActive(b)");
        });
        t("bcab: bad CRC refused", () -> {
            byte[] b = Scenario.HB_BCAB.clone();
            b[12] ^= 1;
            try { Misc.decode(b); throw new AssertionError("accepted"); } catch (IllegalArgumentException ok) { }
        });
        t("bcb: same bytes as the installer's pinned erase request (P6_BCB_SHA, reason lumen-install)", () -> {
            eq(Bin.hex(Bin.sha256(Misc.bcbWipe("lumen-install"))), "aa5a031e5dcedc6346b920fd73cc9ccf623ec0a795f31c246f77fd6c26ef16fc", "sha256");
            byte[] b = Misc.bcbWipe("lumen-dsu-install");
            eq(b.length, 2048, "size");
            check(Misc.isWipeRequest(b), "not a wipe request");
            check(!Misc.isWipeRequest(new byte[2048]), "zeros are a wipe request");
        });
        t("avb: vbmeta flags |= 3 changes exactly the 4 flag bytes", () -> {
            byte[] v = Scenario.vbmetaImage(5, 65536);
            byte[] w = Avb.withFlags(v, 3);
            eq(Avb.flags(w), 3L, "flags");
            for (int i = 0; i < v.length; i++) if (i < 120 || i > 123) check(v[i] == w[i], "byte " + i + " changed");
            eq(Avb.flags(Avb.withFlags(Avb.withFlags(v, 2), 1)), 3L, "or");
        });
        String avb = System.getProperty("avbtool", "");
        if (!avb.isEmpty()) {
            t("avb: hash tree of an avbtool footer recomputed; one flipped byte fails", () -> {
                Scenario s = hb("avb");
                try (Blk b = s.d.open(s.d.mapper("system_gsi"), false)) {
                    Avb.Footer f = Avb.footer(b);
                    check(f != null, "no footer");
                    eq(f.originalImageSize, 8L << 20, "original size");
                    Avb.VbMeta v = Avb.footerVbmeta(b, f);
                    eq(v.hashtrees.size(), 1, "hashtrees");
                    Avb.Hashtree h = v.hashtrees.get(0);
                    eq(h.partition, "system", "partition");
                    String[] sha = new String[1];
                    check(Avb.verifyHashtree(b, h, sha, null), "hash tree mismatch on a good image");
                    eq(sha[0], Bin.hex(Bin.sha256(Arrays.copyOf(Files.readAllBytes(s.system.toPath()), 8 << 20))), "sha of the data");
                }
                try (Blk w = s.d.open(s.d.mapper("system_gsi"), true)) { w.write(4096 * 1000 + 7, new byte[] {42}, 0, 1); }
                try (Blk b = s.d.open(s.d.mapper("system_gsi"), false)) {
                    Avb.Footer f = Avb.footer(b);
                    check(!Avb.verifyHashtree(b, Avb.footerVbmeta(b, f).hashtrees.get(0), null, null), "corruption not seen");
                }
            });
        } else System.out.println("skip avb hash tree test (no -Davbtool)");
        t("apex: name from apex_manifest.pb, payload offset of a stored entry; .capex inflated", () -> {
            File d = dir("apex");
            byte[] payload = "payload bytes 1234567890".getBytes(StandardCharsets.US_ASCII);
            for (boolean capex : new boolean[] {false, true}) {
                File f = new File(d, capex ? "x.capex" : "x.apex");
                Files.write(f.toPath(), Scenario.apexZip("com.android.vndk.v34", payload, capex));
                eq(Apex.nameOf(f), "com.android.vndk.v34", "name");
                Apex.Payload p = Apex.payload(f, d);
                byte[] got = new byte[(int) p.size];
                try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(p.file, "r")) { r.seek(p.offset); r.readFully(got); }
                check(Arrays.equals(got, payload), "payload bytes (capex " + capex + ")");
            }
        });
        t("blobs: from= deletes exactly the lines sed 'N,Md' deletes", () -> {
            File d = dir("sed");
            StringBuilder b = new StringBuilder();
            for (int i = 1; i <= 500; i++) b.append("line ").append(i).append('\n');
            b.append("no newline at the end");
            File in = new File(d, "in");
            Files.write(in.toPath(), b.toString().getBytes(StandardCharsets.US_ASCII));
            String cmd = "113,115d;182,184d;254,256d;386,389d;464,465d";
            Process p = new ProcessBuilder("sed", cmd, in.getPath()).start();
            byte[] want = p.getInputStream().readAllBytes();
            p.waitFor();
            check(Arrays.equals(Blobs.deleteLines(b.toString().getBytes(StandardCharsets.US_ASCII), cmd), want), "differs from sed");
        });
        t("blobs: the real X50 allow-list parses (label=, mode=, need=eye) with all eleven lines", () -> {
            String g = System.getProperty("gsi", "");
            File f = new File(g, "devices/g0111/image/x50_blobs_allow.txt");
            check(f.isFile(), "no " + f);
            Blobs.Allow al = Blobs.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            eq(al.lines.size(), 11, "lines");
            check(al.lines.stream().anyMatch(l -> l.rel.equals("bin/nativeui")), "nativeui line");
            // stock v1.2.54 (stock analysis) and the overseas v1.2.99: only the
            // eye-protection pair has its own copy there
            eq(al.set, "x50-v1264-c", "set");
            for (Blobs.Line l : al.lines) {
                boolean pair = l.rel.equals("bin/nativeui") || l.rel.equals("lib64/xgimi.hardware.gmpf-V1-ndk.so");
                eq(l.eye, pair, "need=eye " + l.rel);
                eq(l.alts.size(), pair ? 4 : 0, "alt= of " + l.rel);
                if (pair) {
                    boolean nui = l.rel.equals("bin/nativeui");
                    eq(l.alts.get(0)[0] + ":" + l.alts.get(0)[1].substring(0, 8), nui ? "v1.2.54:bd9b56a0" : "v1.2.54:00a7ceba", "v1.2.54 copy of " + l.rel);
                    eq(l.alts.get(1)[0] + ":" + l.alts.get(1)[1].substring(0, 8), nui ? "v1.2.99:edd1d8c6" : "v1.2.99:78599a56", "v1.2.99 copy of " + l.rel);
                    // stock v1.3.38 (stock analysis): the nine sources unchanged, its own eye pair
                    eq(l.alts.get(2)[0] + ":" + l.alts.get(2)[1].substring(0, 8), nui ? "v1.3.38:3fc2bf2d" : "v1.3.38:e033e75a", "v1.3.38 copy of " + l.rel);
                    // the overseas TITAN v1.3.44 (stock analysis): the nine sources unchanged, its own eye pair
                    eq(l.alts.get(3)[0] + ":" + l.alts.get(3)[1].substring(0, 8), nui ? "v1.3.44:51a474e3" : "v1.3.44:cf900c10", "v1.3.44 copy of " + l.rel);
                }
            }
            try { Blobs.parse("set=x\n" + "0".repeat(64) + " a /system/a evil=1\n"); throw new AssertionError("unknown option accepted"); } catch (IOException ok) { }
        });
        t("blobs: the real Z9X and HB allow-lists parse", () -> {
            String g = System.getProperty("gsi", "");
            for (String a : new String[] {"release/ota/image/blobs_allow.txt", "installer/lib/hb/blobs_allow.txt"}) {
                Blobs.Allow al = Blobs.parse(new String(Files.readAllBytes(new File(g, a).toPath()), StandardCharsets.UTF_8));
                check(al.lines.size() >= 2, a + ": " + al.lines.size() + " lines");
            }
            // the HB audio policy: one from= per stock firmware (V6.16.24 d4783b3e, V6.17.12 93a25325 with the 3 Dusun
            // lines more), both giving the one allow-listed file 1f5cb656
            Blobs.Allow hb = Blobs.parse(new String(Files.readAllBytes(new File(g, "installer/lib/hb/blobs_allow.txt").toPath()), StandardCharsets.UTF_8));
            Blobs.Line ap = hb.lines.stream().filter(l -> l.rel.equals("etc/xgimi/hb_audio_policy_configuration.xml")).findFirst().orElse(null);
            check(ap != null && ap.sha256.startsWith("1f5cb656"), "HB audio policy line");
            eq(ap.froms.size(), 2, "HB audio policy sources");
            eq(ap.froms.get(0)[0].substring(0, 8) + ":" + ap.froms.get(0)[1], "d4783b3e:282,285d;402,403d", "6.16.24 source");
            eq(ap.froms.get(1)[0].substring(0, 8) + ":" + ap.froms.get(1)[1], "93a25325:282,285d;402,403d;440,442d", "6.17.12 source");
            eq(hb.set, "hb-v61624-a", "the set id of the file set (the same two files from either firmware)");
            check(Arrays.equals(Files.readAllBytes(new File(g, "installer/lib/hb/blobs_allow.txt").toPath()),
                    Files.readAllBytes(new File(g, "devices/g0130/image/blobs_allow.txt").toPath())), "installer and image allow-lists differ");
            try {
                Blobs.parse("set=x\n" + "0".repeat(64) + " a /vendor/a from=" + "1".repeat(64) + ":1d from=" + "1".repeat(64) + ":2d\n");
                throw new AssertionError("the same from= source twice accepted");
            } catch (IOException ok) { }
        });
        t("blobs: several from= sources: each stock original gives the file, another original is refused", () -> {
            File d = dir("froms");
            byte[] a = "1\n2\nx\n3\n".getBytes(StandardCharsets.US_ASCII), b = "1\n2\nx\n3\ny\nz\n".getBytes(StandardCharsets.US_ASCII);
            byte[] want = "1\n2\n3\n".getBytes(StandardCharsets.US_ASCII);
            String allow = "set=t\n" + Bin.hex(Bin.sha256(want)) + " etc/p.xml /vendor/p.xml from=" + Bin.hex(Bin.sha256(a)) + ":3d from="
                    + Bin.hex(Bin.sha256(b)) + ":3d;5,6d\n";
            for (byte[][] c : new byte[][][] {{a, "derived from " .getBytes()}, {b, null}, {"1\n2\n3\nq\n".getBytes(StandardCharsets.US_ASCII), null}}) {
                File v = new File(d, "v" + Arrays.hashCode(c[0]));
                new File(v, "vendor").mkdirs();
                Files.write(new File(v, "vendor/p.xml").toPath(), c[0]);
                Blobs.StockView sv = p -> new File(v, p);
                boolean other = c[0] != a && c[0] != b;
                try {
                    Blobs.Collected col = Blobs.collect(Blobs.parse(allow), sv);
                    check(!other, "an unknown original was accepted");
                    check(Arrays.equals(col.data.get(0), want), "derived bytes");
                    check(col.sources.get(0).contains("derived from " + Bin.hex(Bin.sha256(c[0])).substring(0, 8)), "source " + col.sources);
                } catch (IOException e) {
                    check(other, "a listed original refused: " + e);
                }
            }
        });
        t("blobs: alt= copies (X50 v1.2.54 eye pair): only on exactly that firmware, never mixed with base copies", () -> {
            File d = dir("alts");
            byte[] nb = "nui base\n".getBytes(StandardCharsets.US_ASCII), na = "nui v1.2.54\n".getBytes(StandardCharsets.US_ASCII);
            byte[] lb = "lib base\n".getBytes(StandardCharsets.US_ASCII), la = "lib v1.2.54\n".getBytes(StandardCharsets.US_ASCII);
            byte[] cx = "codec\n".getBytes(StandardCharsets.US_ASCII);
            String allow = "set=t\n" + Bin.hex(Bin.sha256(cx)) + " lib/c.so /system/lib/c.so\n"
                    + Bin.hex(Bin.sha256(nb)) + " bin/nativeui /system/bin/nativeui label=nativeui_main_exec mode=0755 need=eye alt=v1.2.54:"
                    + Bin.hex(Bin.sha256(na)) + "\n"
                    + Bin.hex(Bin.sha256(lb)) + " lib64/g.so /system/lib64/g.so need=eye alt=v1.2.54:" + Bin.hex(Bin.sha256(la)) + "\n";
            Blobs.Allow al = Blobs.parse(allow);
            // {nativeui, library, firmware, accepted?}
            Object[][] cases = {
                    {nb, lb, "v1.2.64", true}, {nb, lb, "v1.2.54", true}, {nb, lb, "", true},
                    {na, la, "v1.2.54", true}, {na, la, "1.2.54", true}, {na, la, "V1.2.54 ", true},
                    {na, la, "v1.2.64", false}, {na, la, "", false}, {na, la, "v1.2.5", false}, {na, la, "v1.2.540", false},
                    {na, lb, "v1.2.54", false}, {nb, la, "v1.2.54", false}};
            int n = 0;
            for (Object[] c : cases) {
                File v = new File(d, "v" + (n++));
                new File(v, "system/bin").mkdirs(); new File(v, "system/lib").mkdirs(); new File(v, "system/lib64").mkdirs();
                Files.write(new File(v, "system/lib/c.so").toPath(), cx);
                Files.write(new File(v, "system/bin/nativeui").toPath(), (byte[]) c[0]);
                Files.write(new File(v, "system/lib64/g.so").toPath(), (byte[]) c[1]);
                Blobs.StockView sv = q -> new File(v, q);
                try {
                    Blobs.Collected col = Blobs.collect(al, sv, null, (String) c[2]);
                    check((Boolean) c[3], "accepted on " + c[2] + ": " + col.sources);
                    check(Arrays.equals(col.data.get(1), (byte[]) c[0]) && Arrays.equals(col.data.get(2), (byte[]) c[1]), "bytes");
                    check(new String(Blobs.manifest(col), StandardCharsets.US_ASCII).contains("bin/nativeui " + Bin.hex(Bin.sha256((byte[]) c[0]))),
                            "manifest names the copy taken");
                } catch (IOException e) {
                    check(!(Boolean) c[3], "refused on " + c[2] + ": " + e.getMessage());
                }
            }
            // the source slot's own lumen_blobs partition: the same rule
            java.util.Map<String, byte[]> part = new java.util.HashMap<>();
            part.put("lib/c.so", cx); part.put("bin/nativeui", na); part.put("lib64/g.so", la);
            File empty = new File(d, "empty"); empty.mkdirs();
            Blobs.collect(al, q -> new File(empty, q), part, "v1.2.54");
            try { Blobs.collect(al, q -> new File(empty, q), part, "v1.2.64"); throw new AssertionError("partition alt on v1.2.64"); }
            catch (IOException ok) { }
            for (String bad : new String[] {"alt=1.2.54:" + "1".repeat(64), "alt=v1.2.54:" + "1".repeat(63), "alt=v1.2.54",
                    "alt=v1.2.54:" + "1".repeat(64) + " alt=v1.2.54:" + "2".repeat(64), "alt=v1.2.54:" + "0".repeat(64)}) {
                try { Blobs.parse("set=x\n" + "0".repeat(64) + " a /system/a " + bad + "\n"); throw new AssertionError("accepted " + bad); }
                catch (IOException ok) { }
            }
        });
        String heads = System.getProperty("heads", "");
        for (String h : heads.isEmpty() ? new String[0] : heads.split(",")) {
            String[] kv = h.split(":", 2);
            t("lp: " + kv[0] + " stock super head, all 6 metadata copies re-serialize byte for byte", () -> {
                byte[] head = Files.readAllBytes(new File(kv[1]).toPath());
                Lp.Geometry g = Lp.geometry(head);
                int n = 0;
                for (int s = 0; s < g.slotCount; s++)
                    for (int c = 0; c < 2; c++) {
                        long off = Lp.slotOffsets(g, s)[c];
                        Lp.Metadata m = Lp.readSlot(head, s, c == 1);
                        byte[] blob = Lp.serialize(m);
                        check(Arrays.equals(blob, Arrays.copyOfRange(head, (int) off, (int) off + blob.length)), kv[0] + " slot " + s + " copy " + c);
                        n++;
                    }
                eq(n, 6, "copies");
            });
        }
        if (heads.isEmpty()) System.out.println("skip real super heads (no -Dheads)");
    }

    // ------------------------------------------------------------------------------------------------ planning
    static void planning() throws Exception {
        t("plan: fake HB, system_b and lumen_blobs_b in free space, vendor/product/system_ext shared, slot a table untouched", () -> {
            Scenario s = hb("plan");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "checks");
            Lp.Plan lp = p.lp;
            eq(lp.targetSlot, 1, "target metadata slot");
            eq(lp.shared.toString(), "[vendor_b, product_b, system_ext_b]", "shared");
            Lp.Placement sy = lp.placed.get("system_b"), bl = lp.placed.get("lumen_blobs_b");
            check(sy.startSector >= 2048 + 131072 + 65536 + 16384 + 8192, "system_b overlaps stock");
            eq(sy.startSector % 2048, 0L, "1 MiB alignment");
            check(bl.startSector >= sy.startSector + sy.numSectors, "blobs after system");
            eq(bl.bytes(), 4L << 20, "blobs size");
            Lp.Metadata nt = lp.table;
            eq(nt.find("lumen_blobs_b").group, "default", "blobs group");
            eq(nt.find("system_b").group, "group_oem_b", "system group");
            check(nt.find("system_a") == null, "target table keeps _a entries");
            eq(p.copy.toString(), "[armfw, optee, vbmeta_system, xgimiconfig]", "copied partitions (the differing XGIMI set, the stock order)");
            eq(Avb.flags(p.vbmetaNew), 3L, "vbmeta flags");
        });
        String heads = System.getProperty("heads", "");
        for (String h : heads.isEmpty() ? new String[0] : heads.split(",")) {
            String[] kv = h.split(":", 2);
            if (!kv[0].equals("hb")) continue;
            t("plan: real HB stock super head, Lumen 1.0.9 HB image (633720832 bytes) + 4 MiB blobs fit, nothing overlaps", () -> {
                byte[] head = Files.readAllBytes(new File(kv[1]).toPath());
                Lp.Spec sp = new Lp.Spec();
                sp.fresh.put("system", 633720832L + 4096 * 5000L);   // with an AVB hash tree footer (~0.8 %)
                sp.fresh.put("lumen_blobs", 4L << 20);
                sp.share.addAll(Profile.HB.share);
                Lp.Plan lp = Lp.planInactive(head, sp);
                // DESIGN.md says ~1281 MiB free (super minus slot a); counted in 1 MiB-aligned gaps it is 1279 MiB
                check(lp.freeBytesBefore >= 1270L << 20, "free " + (lp.freeBytesBefore >> 20) + " MiB");
                Lp.Metadata a = Lp.readSlot(head, 0, false);
                for (Lp.Placement pl : lp.placed.values())
                    for (Lp.Partition q : a.parts)
                        for (Lp.Extent e : q.extents)
                            check(pl.startSector >= e.targetData + e.numSectors || pl.startSector + pl.numSectors <= e.targetData, pl.name + " overlaps " + q.name);
                System.out.println("     HB: system_b at sector " + lp.placed.get("system_b").startSector + ", free before " + (lp.freeBytesBefore >> 20) + " MiB");
            });
        }
        for (String h : heads.isEmpty() ? new String[0] : heads.split(",")) {
            String[] kv = h.split(":", 2);
            if (!kv[0].equals("x50")) continue;
            t("plan: real X50 stock super head (full dump 2026-11-08), the X50 DSU image (1006141440 bytes) + 16 MiB blobs fit", () -> {
                byte[] head = Files.readAllBytes(new File(kv[1]).toPath());
                Lp.Metadata a = Lp.readSlot(head, 0, false);
                // the dump: super holds only the _a partitions, every _b entry is empty, all three metadata slots equal
                for (Lp.Partition q : a.parts) check(q.name.endsWith("_a") ? !q.extents.isEmpty() : q.extents.isEmpty(), q.name);
                eq(Lp.readSlot(head, 1, false).sha256, a.sha256, "metadata slot 1 = slot 0");
                Lp.Spec sp = new Lp.Spec();
                sp.fresh.put("system", 1006141440L);     // x50-t7 DSU copy (partition_size of the hashtree footer)
                sp.fresh.put("lumen_blobs", (long) Profile.X50.blobsSize);
                sp.share.addAll(Profile.X50.share);
                sp.drop.addAll(Profile.X50.drop);
                Lp.Plan lp = Lp.planInactive(head, sp);
                check(lp.freeBytesBefore >= 1870L << 20, "free " + (lp.freeBytesBefore >> 20) + " MiB");
                eq(lp.shared.toString(), "[vendor_b, product_b, system_ext_b]", "shared");
                for (Lp.Placement pl : lp.placed.values())
                    for (Lp.Partition q : a.parts)
                        for (Lp.Extent e : q.extents)
                            check(pl.startSector >= e.targetData + e.numSectors || pl.startSector + pl.numSectors <= e.targetData, pl.name + " overlaps " + q.name);
                long use = 0;
                for (Lp.Partition q : lp.table.parts) if ("group_oem_b".equals(q.group)) use += q.bytes();
                long max = 0;
                for (Lp.Group g : lp.table.groups) if (g.name.equals("group_oem_b")) max = g.maxSize;
                check(use <= max, "group_oem_b " + use + " > " + max);
                eq(lp.table.find("lumen_blobs_b").group, "default", "blobs group");
                eq(Lp.readSlot(head, 0, false).sha256, a.sha256, "running table untouched by planning");
                // room left for a second plan (a later retry) is not needed, but the whole of Lumen must fit with margin
                long after = lp.freeBytesBefore - lp.placed.get("system_b").bytes() - lp.placed.get("lumen_blobs_b").bytes();
                check(after >= 512L << 20, "free after " + (after >> 20) + " MiB");
                System.out.println("     X50: system_b at sector " + lp.placed.get("system_b").startSector + ", lumen_blobs_b at "
                        + lp.placed.get("lumen_blobs_b").startSector + ", free " + (lp.freeBytesBefore >> 20) + " -> " + (after >> 20)
                        + " MiB, group_oem_b " + (use >> 20) + " of " + (max >> 20) + " MiB");
            });
        }
        t("plan: -cow partitions in the running table refuse", () -> {
            Scenario s = hb("cow");
            byte[] head = Scenario.buildHead(s.hbTable(true), 3, 65536, 4096);
            Lp.Spec sp = new Lp.Spec();
            sp.fresh.put("system", 1L << 20);
            sp.share.addAll(Profile.HB.share);
            try { Lp.planInactive(head, sp); throw new AssertionError("planned"); } catch (Lp.LpException e) { check(e.getMessage().contains("-cow"), e.getMessage()); }
        });
        t("plan: an unknown stock partition refuses (profile must name every partition)", () -> {
            Scenario s = hb("unknown");
            Lp.Spec sp = new Lp.Spec();
            sp.fresh.put("system", 1L << 20);
            sp.share.add("vendor");
            try { Lp.planInactive(s.head, sp); throw new AssertionError("planned"); } catch (Lp.LpException e) { check(e.getMessage().contains("product_a"), e.getMessage()); }
        });
        t("plan: no room in super refuses", () -> {
            Scenario s = hb("full");
            Lp.Spec sp = new Lp.Spec();
            sp.fresh.put("system", 500L << 20);
            sp.share.addAll(Profile.HB.share);
            try { Lp.planInactive(s.head, sp); throw new AssertionError("planned"); } catch (Lp.LpException e) { check(e.getMessage().contains("no free region"), e.getMessage()); }
        });
        t("plan: Z9X profile drops product/system_ext and shares vendor only", () -> {
            Scenario s = hb("z9xplan");
            Lp.Spec sp = new Lp.Spec();
            sp.fresh.put("system", 8L << 20);
            sp.fresh.put("lumen_blobs", 4L << 20);
            sp.share.addAll(Profile.Z9X.share);
            sp.drop.addAll(Profile.Z9X.drop);
            Lp.Plan lp = Lp.planInactive(s.head, sp);
            eq(lp.shared.toString(), "[vendor_b]", "shared");
            eq(lp.dropped.toString(), "[product_b, system_ext_b]", "dropped");
        });
        t("profiles: every profile is gated by Revisions; the Lumen OS Live only models and Play 6 refused by model", () -> {
            eq(Profile.LIVE_MODELS.toString(), "[G0130]", "live models (legacy list)");
            for (Profile p : Profile.ALL) check(Revisions.has(p.id), p.id + " has rows in Revisions");
            for (String m : new String[] {"G0104", "G0109", "G0110"}) check(Profile.of(m) == null && Profile.refusal(m) != null, "Lumen OS Live only " + m);
            check(Profile.of("G0058") == null && Profile.refusal("G0058") != null, "Play 6");
        });
        t("profiles: every RS model has its own profile and at least one stock version open for installation", () -> {
            eq(Profile.HIDL_IMAGES.size(), 10, "the nine RS 20 codes and the T10");
            eq(Profile.ARM32_IMAGES.size(), 9, "the nine RS30 codes");
            for (Profile p : Profile.HIDL_IMAGES) {
                check(Profile.of(p.model) == p && Profile.refusal(p.model) == null, p.model + " profile");
                eq(p.id, p.model.toLowerCase(java.util.Locale.ROOT), p.model + " id = codename");
                check(p.arm64 && p.imageFamily == null && p.blobsSize == 4 << 20 && Profile.ALLOW_SHARED.equals(p.allowList) && !p.eyeSwitch
                        && "aidl".equals(p.hal) && "f2fs".equals(p.dataFs), p.model + " HIDL image data");
                eq(p.share.toString(), "[vendor, product, system_ext]", p.model + " shares what Lumen OS Live runs");
                check(!Revisions.live(p.id).isEmpty(), p.model + " has LIVE rows");
                eq(Revisions.lookup(p.id, p.model, "9.9.9").verdict, RevisionVerdict.REFUSE, p.model + " other versions refused");
            }
            for (Profile p : Profile.ARM32_IMAGES) {
                check(Profile.of(p.model) == p && Profile.refusal(p.model) == null, p.model + " profile");
                check(!p.arm64 && "".equals(p.imageFamily) && p.blobsSize == 16 << 20 && Profile.ALLOW_WITH_EYE.equals(p.allowList) && p.eyeSwitch
                        && "aidl".equals(p.hal) && "f2fs".equals(p.dataFs), p.model + " 32-bit image data");
                eq(p.share.toString(), "[vendor, product, system_ext]", p.model + " shares what Lumen OS Live runs");
                check(!Revisions.live(p.id).isEmpty(), p.model + " has LIVE rows");
                eq(Revisions.lookup(p.id, p.model, "9.9.9").verdict, RevisionVerdict.REFUSE, p.model + " other versions refused");
            }
            eq(Revisions.live("g0171").toString(), "[G0171 1.2.28, G0171 1.2.11]", "G0171 LIVE rows");
            eq(Revisions.live("g0155").toString(), "[G0155 1.2.28, G0155 1.1.78, G0155 1.1.66]", "G0155 LIVE rows");
            eq(Revisions.live("g0169").toString(), "[G0169 1.2.28, G0169 1.2.11, G0169 1.1.78]", "G0169 LIVE rows");
            eq(Revisions.lookup("g0171", "G0171", "v1.1.78").verdict, RevisionVerdict.DRY, "G0171 earlier build");
            eq(Revisions.lookup("g0171", "G0171", "v1.1.66").verdict, RevisionVerdict.DRY, "G0171 first build");
            eq(Revisions.lookup("g0169", "G0169", "v1.1.66").verdict, RevisionVerdict.DRY, "G0169 earlier build");
            eq(Revisions.lookup("g0155", "G0155", "v1.1.42").verdict, RevisionVerdict.DRY, "G0155 earlier build");
            eq(Revisions.lookup("g0155", "G0155", "v1.2.11").verdict, RevisionVerdict.REFUSE, "G0155 has no 1.2.11");
            eq(Revisions.live("g0114").toString(), "[G0114 1.2.27, G0114 1.1.47]", "G0114 LIVE rows");
            eq(Revisions.live("g0170").toString(), "[G0170 1.2.5]", "G0170 LIVE rows");
            eq(Revisions.live("g0063").toString(), "[G0063 1.6.52]", "G0063 LIVE rows");
            eq(Revisions.live("g0086").toString(), "[G0086 1.6.50]", "G0086 LIVE rows");
            eq(Revisions.live("g0087").toString(), "[G0087 1.6.55]", "G0087 LIVE rows");
            eq(Revisions.live("g0070").toString(), "[G0070 1.6.3]", "T10 LIVE rows");
            eq(Revisions.lookup("g0171", "G0171", "v1.1.66").product, "Product_athena35profs", "G0171 product (read live)");
            eq(Revisions.lookup("g0063", "G0063", "1.6.52").blobsSet, null, "RS 20: any blobs set (the image's own allow-list rows decide)");
        });
        t("profiles: an RS image is taken only by its own model (device, ABI, image family)", () -> {
            Scenario s = new Scenario(dir("rsimg"));
            Profile g0171 = Profile.of("G0171"), g0155 = Profile.of("G0155"), g0063 = Profile.of("G0063");
            Profile g0082 = Profile.of("G0082"), g0111 = Profile.of("G0111");
            s.d.props.put("ro.lumen.device", "g0171");
            s.d.props.put("ro.lumen.image_family", "");
            s.d.props.put("ro.product.cpu.abilist64", "");
            check(g0171.imageMismatch(s.d) == null, "the G0171 image accepted on the G0171");
            check(g0155.imageMismatch(s.d) != null, "another RS30 model's image refused");
            check(g0111.imageMismatch(s.d) != null && g0082.imageMismatch(s.d) != null, "refused by the G0111 and G0082 profiles");
            s.d.props.put("ro.lumen.image_family", "other");
            check(g0171.imageMismatch(s.d) != null, "an image that names another image family refused on the RS30");
            s.d.props.put("ro.lumen.image_family", "");
            s.d.props.put("ro.product.cpu.abilist64", "arm64-v8a");
            check(g0171.imageMismatch(s.d) != null, "a 64-bit image refused on the 32-bit RS30");
            s.d.props.put("ro.lumen.device", "g0063");
            check(g0063.imageMismatch(s.d) == null, "the RS 20 Plus image accepted on the G0063");
            check(g0082.imageMismatch(s.d) != null, "an RS 20 image refused by the G0082 profile (it names its device)");
            check(Profile.of("G0067").imageMismatch(s.d) != null, "another RS 20 model refuses it");
            s.d.props.put("ro.product.cpu.abilist64", "");
            check(g0063.imageMismatch(s.d) != null, "a 32-bit image refused on the RS 20");
        });
        t("profiles: the image must be the one of this X50 model (g0100 on G0100, g0111 on G0111, never a Z9X image)", () -> {
            Scenario s = x50("idmax");
            s.d.props.put("ro.lumen.device", "g0100");
            check(Profile.X50MAX.imageMismatch(s.d) == null, "g0100 image accepted by the Ultra Max");
            check(Profile.X50.imageMismatch(s.d) != null, "g0100 image refused by the Ultra profile");
            s.d.props.put("ro.lumen.device", "g0111");
            check(Profile.X50MAX.imageMismatch(s.d) != null, "g0111 image refused by the Ultra Max profile");
            s.d.props.put("ro.lumen.device", "");
            check(Profile.X50MAX.imageMismatch(s.d) != null && Profile.X50.imageMismatch(s.d) != null,
                    "an X50 build that names no model (ro.lumen.image_family=x50, no ro.lumen.device) refused on both");
            s.d.props.put("ro.lumen.image_family", "z9x");
            s.d.props.put("ro.lumen.version", "1.0.9");
            check(Profile.X50MAX.imageMismatch(s.d) != null && Profile.X50.imageMismatch(s.d) != null, "Z9X image refused on the X50 family");
        });
    }

    // ------------------------------------------------------------------------------------------------ end to end
    static void endToEnd() throws Exception {
        t("e2e: check publishes ready + plan id; the check writes nothing", () -> {
            Scenario s = hb("check");
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            String id = checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.state"), "ready", "state");
            eq(id.length(), 64, "plan id");
            eq(s.snapshot(), before, "by-name partitions");
            check(Arrays.equals(sup, s.superBytes()), "super changed");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hal")), "write or HAL in check: " + s.d.events);
        });
        t("e2e: dry run with the plan id writes nothing and ends dry_done", () -> {
            Scenario s = hb("dry");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            eq(RootMain.run(s.d, "dry", id, QUIET), 0, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "dry_done", "state");
            eq(s.snapshot(), before, "by-name partitions");
            check(Arrays.equals(sup, s.superBytes()), "super changed");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hal") || e.contains(" rw")), "write in dry run: " + s.d.events);
            check(s.d.gsiCalls.equals(Arrays.asList("status", "status")), "gsi calls " + s.d.gsiCalls);
        });
        t("e2e: real install on the fake HB: every planned write done and read back, nothing else changed", () -> {
            Scenario s = hb("real");
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            Map<String, String> before = s.snapshot();
            byte[] sup0 = s.superBytes();
            byte[] misc0 = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            byte[] va0 = Files.readAllBytes(s.d.f(s.d.byName("vbmeta_a")).toPath());
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
            eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
            eq(s.d.prop("sys.lumen.dsu.pct"), "100", "pct");
            // 1.0.10-beta6: the record of the stock system of slot a in the MANIFEST of lumen_blobs_b
            // (stock_system: the first sector of system_a, then the sha256 of its first 4096 bytes; stock_table: slot a's
            // primary LP metadata offset, then the sha256 of its first 80 bytes, which the install leaves as they were)
            Lp.Partition sa = Lp.readSlot(p.head, 0, false).find("system_a");
            long sec = sa.extents.get(0).targetData;
            byte[] h = Arrays.copyOfRange(sup0, (int) (sec * 512), (int) (sec * 512) + 4096);
            int tab = (int) Lp.slotOffsets(Lp.geometry(p.head), 0)[0];
            eq(tab, 12288, "slot a's primary LP metadata offset");
            byte[] supAfter = s.superBytes();
            check(Arrays.equals(Arrays.copyOfRange(supAfter, tab, tab + 80), Arrays.copyOfRange(sup0, tab, tab + 80)), "slot a's table header changed by the install");
            check(Arrays.equals(Arrays.copyOfRange(supAfter, (int) (sec * 512), (int) (sec * 512) + 4096), h), "the start of system_a changed by the install");
            String rec = "stock_slot=_a\nstock_system=" + sec + ":" + Bin.hex(Bin.sha256(h))
                    + "\nstock_table=12288:" + Bin.hex(Bin.sha256(Arrays.copyOfRange(sup0, tab, tab + 80))) + "\n";
            eq(p.stockRecord, rec, "stock record");
            check(new String(Blobs.manifest(p.blobs), java.nio.charset.StandardCharsets.US_ASCII).endsWith(rec), "record at the end of MANIFEST");
            check(new String(p.blobsImage, java.nio.charset.StandardCharsets.ISO_8859_1).contains(rec), "record in the lumen_blobs_b image");
            int iAct = -1, iVa = -1;
            for (int i = 0; i < s.d.log.size(); i++) {
                if (s.d.log.get(i).startsWith("slot b active")) iAct = i;
                if (s.d.log.get(i).startsWith("written: vbmeta_a")) iVa = i;
            }
            check(iAct >= 0 && iVa > iAct, "vbmeta_a written only after the verified switch: " + iAct + " / " + iVa);
            Map<String, String> after = s.snapshot();
            for (String k : before.keySet()) {
                boolean changed = !before.get(k).equals(after.get(k));
                boolean expected = Arrays.asList("optee_b", "armfw_b", "xgimiconfig_b", "vbmeta_system_b", "vbmeta_b", "vbmeta_a", "misc").contains(k);
                check(changed == expected, k + (changed ? " changed" : " did not change"));
            }
            for (String n : new String[] {"optee", "armfw", "xgimiconfig", "vbmeta_system"})
                eq(after.get(n + "_b"), before.get(n + "_a"), n + "_b = " + n + "_a");
            eq(after.get("vbmeta_system_a"), before.get("vbmeta_system_a"), "vbmeta_system_a untouched");
            byte[] vb = Files.readAllBytes(s.d.f(s.d.byName("vbmeta_b")).toPath());
            byte[] va = Files.readAllBytes(s.d.f(s.d.byName("vbmeta_a")).toPath());
            check(Arrays.equals(vb, Avb.withFlags(va0, 3)), "vbmeta_b = the stock vbmeta_a with flags 3");
            check(Arrays.equals(va, Avb.withFlags(va0, 3)), "vbmeta_a = the stock vbmeta_a with flags 3 (beta6: updates to slot a boot)");
            eq(Avb.flags(va0), 0L, "stock vbmeta flags were 0");
            int diff = 0;
            for (int i = 0; i < va.length; i++) if (va[i] != va0[i]) { diff++; check(i >= 120 && i < 124, "vbmeta_a byte " + i + " changed"); }
            check(diff > 0, "vbmeta_a flag bytes changed");
            // misc: wipe request in the BCB, slot b active, slot a still the successful fallback
            byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            check(Misc.isWipeRequest(Arrays.copyOf(misc, 2048)), "no wipe request");
            Misc.Bcab bc = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
            eq(bc.describe(), "a: priority 14, tries 2, successful 1; b: priority 15, tries 6, successful 0", "A/B block");
            check(Arrays.equals(Arrays.copyOfRange(misc, 2080, misc.length), Arrays.copyOfRange(misc0, 2080, misc0.length)), "misc beyond the two blocks changed");
            // super: only the planned extents and the slot-b metadata copies changed
            byte[] sup = s.superBytes();
            List<long[]> allowed = new ArrayList<>();
            for (Lp.Placement pl : p.lp.placed.values()) allowed.add(new long[] {pl.offsetBytes(), pl.offsetBytes() + pl.bytes()});
            allowed.add(new long[] {p.lp.primaryOffset, p.lp.primaryOffset + p.lp.metadataMaxSize});
            allowed.add(new long[] {p.lp.backupOffset, p.lp.backupOffset + p.lp.metadataMaxSize});
            for (int i = 0; i < sup.length; i += 4096) {
                if (Arrays.equals(Arrays.copyOfRange(sup, i, i + 4096), Arrays.copyOfRange(sup0, i, i + 4096))) continue;
                boolean ok = false;
                for (long[] r : allowed) if (i >= r[0] && i < r[1]) ok = true;
                check(ok, "super changed outside the plan at byte " + i);
            }
            // the new table: slot a copies identical, slot b = plan, system_b and lumen_blobs_b hold the right bytes
            byte[] head = Arrays.copyOf(sup, s.head.length);
            eq(Lp.readSlot(head, 0, false).sha256, Lp.readSlot(s.head, 0, false).sha256, "slot a table");
            eq(Lp.readSlot(head, 1, false).sha256, p.lp.newTableSha256, "slot b primary");
            eq(Lp.readSlot(head, 1, true).sha256, p.lp.newTableSha256, "slot b backup");
            Lp.Metadata nb = Lp.readSlot(head, 1, false);
            byte[] img = Files.readAllBytes(s.system.toPath());
            eq(Bin.hex(Bin.sha256(viaTable(sup, nb.find("system_b"), img.length))), Bin.hex(Bin.sha256(img)), "system_b content");
            byte[] blobs = viaTable(sup, nb.find("lumen_blobs_b"), 4 << 20);
            check(Arrays.equals(blobs, p.blobsImage), "lumen_blobs_b content");
            for (String part : new String[] {"vendor", "product", "system_ext"}) {
                Lp.Partition qa = Lp.readSlot(head, 0, false).find(part + "_a"), qb = nb.find(part + "_b");
                eq(qb.extents.get(0).targetData, qa.extents.get(0).targetData, part + " shared");
            }
            check(s.d.gsiCalls.contains("wipe"), "DSU not wiped: " + s.d.gsiCalls);
            check(new File(s.d.workDir(), "installed").isFile(), "marker");
            // order: unbootable before any write to slot b, wipe request before the slot switch
            List<String> ev = s.d.events;
            int unb = ev.indexOf("hal setUnbootable 1"), firstWrite = -1, act = ev.indexOf("hal setActive 1"), miscW = -1;
            for (int i = 0; i < ev.size(); i++) {
                if (firstWrite < 0 && ev.get(i).startsWith("write-open") && !ev.get(i).contains("lumen_dsu/")) firstWrite = i;
                if (ev.get(i).equals("write-open /dev/block/by-name/misc")) miscW = i;
            }
            check(unb >= 0 && unb < firstWrite, "slot b not marked unbootable before the first write: " + ev);
            check(miscW >= 0 && miscW < act, "wipe request not before the slot switch: " + ev);
            // restart: only after the install, and into recovery
            eq(RootMain.run(s.d, "reboot", null, QUIET), 0, "reboot rc");
            check(ev.contains("reboot reboot,recovery"), "reboot reason: " + ev);
        });
        t("privacy: the statistics choice of the install screen goes to misc + 48 KiB for the installed system, nothing else of misc changes", () -> {
            for (String v : new String[] {"0", "1"}) {
                Scenario s = new Scenario(dir("stats" + v));
                String id = checkOk(s);
                byte[] misc0 = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
                s.d.props.put(Engine.STATS_CHOICE, v);
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
                byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
                byte[] block = Arrays.copyOfRange(misc, org.lumen.privacy.Choice.MISC_OFFSET, org.lumen.privacy.Choice.MISC_OFFSET + 64);
                check(Arrays.equals(block, org.lumen.privacy.Choice.miscBlock("1".equals(v))), "the choice block " + v);
                eq(org.lumen.privacy.Choice.read(block), "1".equals(v), "read back " + v);
                check(Arrays.equals(Arrays.copyOfRange(misc, 2080, org.lumen.privacy.Choice.MISC_OFFSET), Arrays.copyOfRange(misc0, 2080, org.lumen.privacy.Choice.MISC_OFFSET))
                        && Arrays.equals(Arrays.copyOfRange(misc, org.lumen.privacy.Choice.MISC_OFFSET + 64, misc.length),
                                Arrays.copyOfRange(misc0, org.lumen.privacy.Choice.MISC_OFFSET + 64, misc0.length)), "misc beyond the blocks changed " + v);
            }
            // no choice or a malformed one: nothing written there
            for (String v : new String[] {"", "2", "yes"}) {
                Scenario s = new Scenario(dir("statsno" + v.length() + v));
                String id = checkOk(s);
                byte[] misc0 = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
                if (!v.isEmpty()) s.d.props.put(Engine.STATS_CHOICE, v);
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
                byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
                check(Arrays.equals(Arrays.copyOfRange(misc, 2080, misc.length), Arrays.copyOfRange(misc0, 2080, misc0.length)), "misc beyond the two blocks changed '" + v + "'");
            }
            // the guard: the boot request and exactly the choice block, nothing else of misc
            Scenario s = new Scenario(dir("statsguard"));
            checkOk(s);
            Engine.WriteGuard g = new Engine(s.d, null).new WriteGuard(plan(s));
            String m = s.d.byName("misc");
            eq(g.why(m, 0, 2048), null, "boot request");
            eq(g.why(m, org.lumen.privacy.Choice.MISC_OFFSET, 64), null, "choice block");
            check(g.why(m, org.lumen.privacy.Choice.MISC_OFFSET, 65) != null, "65 bytes refused");
            check(g.why(m, org.lumen.privacy.Choice.MISC_OFFSET + 1, 64) != null, "another offset refused");
            check(g.why(m, 32 * 1024, 64) != null, "the Virtual A/B message refused");
            check(g.why(m, 2048, 32) != null, "the A/B block refused");
        });
        t("e2e: probe outside a DSU try: read-only, warns, no plan id, nothing installable", () -> {
            Scenario s = hb("probe");
            s.d.props.put("ro.gsid.image_running", "0");
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            eq(RootMain.run(s.d, "probe", null, QUIET), 0, "probe rc");
            Engine.Plan p = new Engine(s.d, null).check(true);
            eq(p.id, null, "probe plan id");
            check(p.checks.stream().anyMatch(c -> c.id.equals("dsu") && c.level == Engine.WARN), "no probe warning");
            eq(RootMain.run(s.d, "install", "0".repeat(64), QUIET), 1, "install after probe");
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(sup, s.superBytes()), "super");
        });
        t("e2e: source slot on public Lumen: codec files from its lumen_blobs partition, lumen_gapps_addon not carried over", () -> {
            Scenario s = new Scenario(dir("lumensrc"), true);
            Engine.Plan p = plan(s);
            eq(failing(p), null, "checks");
            check(p.blobs.sources.stream().allMatch(x -> x.contains("lumen_blobs partition")), "sources " + p.blobs.sources);
            check(p.lp.dropped.contains("lumen_gapps_addon_b"), "gapps dropped: " + p.lp.dropped);
            check(p.lp.table.find("lumen_blobs_b") != null && p.lp.placed.containsKey("lumen_blobs_b"), "fresh blobs_b");
            String id = checkOk(s);
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
        });
        t("e2e: the blobs partition is a tar the image's lumen_blobs.sh reads (MANIFEST + files)", () -> {
            Scenario s = hb("tar");
            Engine.Plan p = plan(s);
            File out = new File(s.root, "lumen_blobs.img");
            Files.write(out.toPath(), p.blobsImage);
            Process pr = new ProcessBuilder("tar", "-tf", out.getPath()).redirectErrorStream(true).start();
            String list = new String(pr.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
            pr.waitFor();
            check(list.startsWith("MANIFEST\n"), "MANIFEST first: " + list);
            for (String r : s.files.keySet()) check(list.contains(r + "\n"), r + " missing: " + list);
            File x = new File(s.root, "x");
            x.mkdirs();
            Process px = new ProcessBuilder("tar", "-xf", out.getPath()).directory(x).redirectErrorStream(true).start();
            px.getInputStream().readAllBytes();
            eq(px.waitFor(), 0, "tar -x");
            for (Map.Entry<String, byte[]> e : s.files.entrySet())
                check(Arrays.equals(Files.readAllBytes(new File(x, e.getKey()).toPath()), e.getValue()), e.getKey() + " content");
            String man = new String(Files.readAllBytes(new File(x, "MANIFEST").toPath()), StandardCharsets.US_ASCII);
            check(man.startsWith("set=hb-v61624-a\n"), "manifest set: " + man);
        });
    }

    static byte[] viaTable(byte[] sup, Lp.Partition q, int n) {
        byte[] out = new byte[n];
        int at = 0;
        for (Lp.Extent e : q.extents) {
            int k = (int) Math.min(n - at, e.numSectors * 512);
            System.arraycopy(sup, (int) (e.targetData * 512), out, at, k);
            at += k;
            if (at >= n) break;
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------ X50
    static void x50EndToEnd() throws Exception {
        t("x50 (t11 live): the stock vendor_a is the running /vendor (busy): its files are read there, never mounted again", () -> {
            Scenario s = x50("x50busy");
            checkOk(s);
            check(s.d.events.stream().noneMatch(e -> e.equals("mount vendor_a")), "vendor_a mounted again: " + s.d.events);
            check(s.d.log.stream().anyMatch(l -> l.contains("vendor_a is the running")), "no log line: " + s.d.log);
            check(plan(s).checks.stream().anyMatch(c -> c.id.equals("blobs") && c.level == Engine.OK), "blobs not ok");
        });
        t("x50: a busy vendor_a that is not the running /vendor still refuses with the kernel's error", () -> {
            Scenario s = x50("x50busy2");
            String dir = s.d.running.remove("vendor_a");
            s.d.mountDirs.remove("vendor_a");
            s.d.running.put("vendor_a_other", dir);
            refused(s, "blobs", "nothing to mount");
        });
        t("HB live (beta3 trial): the stock vendor_a is the running /vendor: read there, never mounted again", () -> {
            Scenario s = hb("hbvendor");
            checkOk(s);
            check(s.d.events.stream().noneMatch(e -> e.equals("mount vendor_a")), "vendor_a mounted again: " + s.d.events);
            check(s.d.log.stream().anyMatch(l -> l.contains("vendor_a is the running")), "no log line: " + s.d.log);
            check(plan(s).checks.stream().anyMatch(c -> c.id.equals("blobs") && c.level == Engine.OK), "blobs not ok");
        });
        t("HB live (beta3 trial): vendor_a held under a dm-verity layer at /vendor and the mount refused as busy: read from /vendor", () -> {
            Scenario s = hb("hbverity");
            String dir = s.d.running.remove("vendor_a");
            s.d.busy.add("vendor_a");
            s.d.stacks.put("/vendor", Arrays.asList("vendor-verity", "vendor_a"));
            s.d.mountPoints.put("/vendor", dir);
            checkOk(s);
            check(s.d.events.stream().noneMatch(e -> e.equals("mount vendor_a")), "vendor_a mounted: " + s.d.events);
            check(s.d.log.stream().anyMatch(l -> l.contains("busy and stacked under the running /vendor")), "no log line: " + s.d.log);
            String id = checkOk(s);
            eq(RootMain.run(s.d, "dry", id, QUIET), 0, "dry run rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "dry_done", "dry state");
        });
        t("HB: busy, but the /vendor stack holds another partition -> the kernel's error stands", () -> {
            Scenario s = hb("hbbusyother");
            String dir = s.d.running.remove("vendor_a");
            s.d.busy.add("vendor_a");
            s.d.stacks.put("/vendor", Arrays.asList("vendor-verity", "vendor_b"));
            s.d.mountPoints.put("/vendor", dir);
            refused(s, "blobs", "Device or resource busy");
        });
        t("HB live (beta4 trial): the VNDK blob comes from the stock flattened APEX, never the running GSI's", () -> {
            Scenario s = hb("hbflat");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan");
            int i = p.blobs.rels.indexOf("lib/hb_vndk33/libstagefright_foundation.so");
            check(i >= 0, "no VNDK blob");
            check(!Arrays.equals(p.blobs.data.get(i), s.gsiFoundation), "the GSI copy was collected");
            check(p.blobs.sources.get(i).startsWith("/apex/com.android.vndk.v33/"), "source " + p.blobs.sources.get(i));
            check(s.d.log.stream().anyMatch(l -> l.contains("the flattened") && l.contains("com.android.vndk.current")), "no flattened log: " + s.d.log);
        });
        t("HB: no stock VNDK APEX and the stock /system/system_ext link leads into the running GSI: never read there", () -> {
            Scenario s = hb("hbgsi");
            s.deleteStockVndk();
            String why = failing(plan(s));
            // not found (since the live Z9X 2026-11-11 the line names why: no stock APEX of that name), never a GSI copy
            // read and refused by its sha256
            check(why != null && why.contains("libstagefright_foundation") && why.contains("no stock APEX named com.android.vndk.v33")
                    && !why.contains("has sha256"), "why: " + why);
        });
        t("HB: an absolute link in the stock image is a stock path again (/system/system_ext -> the stock system_ext_a)", () -> {
            Scenario s = hb("hblink");
            s.deleteStockVndk();
            File link = new File(s.root, "stock/system/system/system_ext");
            Files.delete(link.toPath());
            Files.createSymbolicLink(link.toPath(), new File("/system_ext").toPath());
            File flat = new File(s.root, "stock/system_ext/apex/com.android.vndk.current");   // stock system_ext_a
            new File(flat, "lib").mkdirs();
            Files.write(new File(flat, "apex_manifest.pb").toPath(), Scenario.manifestPb("com.android.vndk.v33"));
            Files.write(new File(flat, "lib/libstagefright_foundation.so").toPath(),
                    s.files.get("lib/hb_vndk33/libstagefright_foundation.so"));
            eq(failing(plan(s)), null, "plan from the stock system_ext_a through the link");
        });
        t("HB: the running system holding a stock system partition is not read there (only /vendor, /odm are)", () -> {
            Scenario s = hb("hbrunsys");
            s.d.running.put("system_a", new File(s.root, "running").getPath());
            String why = failing(plan(s));
            check(why != null && why.contains("busy"), "why: " + why);
        });
        t("HB: a mount error other than busy is never answered with the running /vendor", () -> {
            Scenario s = hb("hbnotbusy");
            String dir = s.d.running.remove("vendor_a");
            s.d.mountDirs.remove("vendor_a");
            s.d.stacks.put("/vendor", Arrays.asList("vendor-verity", "vendor_a"));
            s.d.mountPoints.put("/vendor", dir);
            refused(s, "blobs", "nothing to mount");
        });
        t("mounts: a device is found under the mount point that stacks it (by major:minor, through dm layers)", () -> {
            File r = dir("mounts");
            for (String[] b : new String[][] {{"dm-3", "253:3"}, {"dm-5", "253:5"}, {"dm-7", "253:7"}, {"dm-9", "253:9"}}) {
                File k = new File(r, "sys/class/block/" + b[0]);
                k.mkdirs();
                Files.write(new File(k, "dev").toPath(), (b[1] + "\n").getBytes(StandardCharsets.US_ASCII));
                new File(r, "dev/block").mkdirs();
                Files.write(new File(r, "dev/block/" + b[0]).toPath(), new byte[0]);
            }
            new File(r, "sys/class/block/dm-5/slaves").mkdirs();
            Files.write(new File(r, "sys/class/block/dm-5/slaves/dm-3").toPath(), new byte[0]);   // verity over vendor_a
            new File(r, "sys/class/block/dm-9/slaves").mkdirs();
            Files.write(new File(r, "sys/class/block/dm-9/slaves/dm-5").toPath(), new byte[0]);   // a second layer
            new File(r, "dev/block/mapper").mkdirs();
            Files.createSymbolicLink(new File(r, "dev/block/mapper/vendor_a").toPath(), new File("../dm-3").toPath());
            new File(r, "proc").mkdirs();
            Mounts m = new Mounts(r);
            String[][] cases = {
                {"/dev/block/dm-5 /vendor ext4 ro 0 0", "/vendor", "verity layer over vendor_a"},
                {"/dev/block/dm-3 /vendor ext4 ro 0 0", "/vendor", "vendor_a itself"},
                {"/dev/block/mapper/vendor_a /vendor ext4 ro 0 0", "/vendor", "the mapper link in /proc/mounts"},
                {"/dev/block/dm-9 /vendor ext4 ro 0 0", "/vendor", "two layers"},
                {"/dev/block/dm-7 /odm ext4 ro 0 0", null, "an unrelated device"},
                {"/dev/block/dm-3 /data/lumen_dsu/mnt/vendor ext4 ro 0 0", null, "our own mount (skipped)"},
                {"/dev/block/dm-5 /vendor ext4 ro 0 0\n/dev/block/dm-3 /vendor/odm_dlkm ext4 ro 0 0", "/vendor", "the shortest mount point"},
            };
            for (String[] c : cases) {
                Files.write(new File(r, "proc/mounts").toPath(), (c[0] + "\n").getBytes(StandardCharsets.US_ASCII));
                eq(m.mountOf("/dev/block/mapper/vendor_a", "/data/lumen_dsu"), c[1], c[2]);
            }
            eq(m.mountOf("/dev/block/mapper/nothing", null), null, "a device that does not exist");
        });
        t("x50: the fake kernel refuses a second mount of a mounted device (the t11 error text)", () -> {
            Scenario s = x50("x50busy3");
            try {
                s.d.mountRo(s.d.mapper("vendor_a"), "vendor");
                throw new AssertionError("mounted twice");
            } catch (java.io.IOException e) {
                check(e.getMessage().contains("Device or resource busy"), e.getMessage());
            }
        });
        for (String[] eye : new String[][] {{"0", "off"}, {null, "not known yet"}}) {
            t("x50 (review P0.2): no install while the stock eye protection is " + eye[1], () -> {
                Scenario s = x50("x50eye" + eye[1].length());
                if (eye[0] == null) s.d.props.remove("sys.lumen.eye");
                else s.d.props.put("sys.lumen.eye", eye[0]);
                refused(s, "eye", eye[1]);
                check(!plan(s).ok(), "plan ok with the eye switch " + eye[1]);
            });
        }
    }

    // ------------------------------------------------------------------------------------------------ refusals
    static void refusals() throws Exception {
        t("refuse: HB image on an X50 (G0111 with ro.lumen.device=goat_elegant)", () -> {
            Scenario s = hb("x50hbimg");
            s.d.props.put("ro.boot.xgimi.modelname", "G0111");
            s.d.props.put("ro.vendor.build.version.incremental", "v1.2.64");   // the X50 LIVE row, so the image check decides
            s.d.props.put("ro.vendor.xgimi.product.name", "Product_dianapro");
            File cf = s.d.f(Profile.XGIMICONFIG + "/G0111/system.ini");
            cf.getParentFile().mkdirs();
            Files.write(cf.toPath(), "[G0111]\n".getBytes(StandardCharsets.US_ASCII));
            refused(s, "image", "X50");
        });
        t("refuse: X50 image on an X50 but ro.lumen.image_family is not x50", () -> { Scenario s = x50("x50z9xdev"); s.d.props.put("ro.lumen.image_family", "z9x"); refused(s, "image", "not the build of the XGIMI X50 Ultra"); });
        t("refuse: X50 image on the Z9X (G0082) and on the HB (G0130)", () -> {
            Scenario s = x50("x50onz9x");
            s.d.props.put("ro.boot.xgimi.modelname", "G0082");
            s.d.props.put("ro.vendor.build.version.incremental", "v6.15.58");   // the Z9X LIVE row, so the image check decides
            s.d.props.put("ro.vendor.xgimi.product.name", "Product_dapeng");
            File cf = s.d.f(Profile.XGIMICONFIG + "/G0082/system.ini");
            cf.getParentFile().mkdirs();
            Files.write(cf.toPath(), "[G0082]\n".getBytes(StandardCharsets.US_ASCII));
            refused(s, "image", "g0111");
            Scenario h = x50("x50onhb");
            h.d.props.put("ro.boot.xgimi.modelname", "G0130");
            h.d.props.put("ro.vendor.build.version.incremental", "v6.16.24");   // the HB LIVE row, so the image check decides
            h.d.props.put("ro.vendor.xgimi.product.name", "Product_dapengse");
            File hc = h.d.f(Profile.XGIMICONFIG + "/G0130/system.ini");
            hc.getParentFile().mkdirs();
            Files.write(hc.toPath(), "[G0130]\n".getBytes(StandardCharsets.US_ASCII));
            refused(h, "image", "Z9X HB");
        });
        t("refuse: X50 with the HB boot HAL client (bootctl)", () -> { Scenario s = x50("x50hal"); s.d.halKind = "bootctl"; refused(s, "hal", "aidl"); });
        t("refuse: X50 without the eye-protection drawer in the stock slot (need=eye: all or nothing)", () -> {
            Scenario s = x50("x50nonui");
            Files.delete(new File(s.root, "stock/system/system/bin/nativeui").toPath());
            refused(s, "blobs", "nativeui");
        });
        t("refuse: a Lumen OS Live only model (G0109)", () -> { Scenario s = new Scenario(dir("liveonly")); s.d.props.put("ro.boot.xgimi.modelname", "G0109"); refused(s, "model", "Lumen OS Live only"); });
        t("refuse: an RS30 (G0155) on a stock version its rows do not name", () -> { Scenario s = hb("rs30"); s.d.props.put("ro.boot.xgimi.modelname", "G0155"); refused(s, "revision", "only 1.2.28, 1.1.42"); });
        t("refuse: unknown model", () -> { Scenario s = hb("unk"); s.d.props.put("ro.boot.xgimi.modelname", "G9999"); refused(s, "model", "not supported"); });
        t("refuse: not running from DSU", () -> { Scenario s = hb("nodsu"); s.d.props.put("ro.gsid.image_running", "0"); refused(s, "dsu", null); });
        t("refuse: image of another projector (Z9X image on the HB)", () -> { Scenario s = hb("img"); s.d.props.put("ro.lumen.device", ""); refused(s, "image", null); });
        t("refuse: kill switch ro.lumen.dsu_install=0", () -> { Scenario s = hb("kill"); s.d.props.put("ro.lumen.dsu_install", "0"); refused(s, "switch", null); });
        t("refuse: green/locked boot state", () -> { Scenario s = hb("green"); s.d.props.put("ro.boot.verifiedbootstate", "green"); refused(s, "orange", null); });
        t("refuse: stock slot not marked successful", () -> {
            Scenario s = hb("unsucc");
            s.d.edit(st -> { st.slots[0].successful = 0; st.raw = Misc.encode(st); return st; });
            refused(s, "misc", "fallback");
        });
        t("refuse: stock slot successful but tries 0 (MBOOT's U-Boot android_ab skips it)", () -> {
            Scenario s = hb("tries0");
            s.d.edit(st -> { st.slots[0].tries = 0; st.raw = Misc.encode(st); return st; });
            refused(s, "misc", "fallback");
        });
        t("refuse: stock slot marked verity-corrupted", () -> {
            Scenario s = hb("verity");
            s.d.edit(st -> { st.slots[0].verityCorrupted = 1; st.raw = Misc.encode(st); return st; });
            refused(s, "misc", "fallback");
        });
        t("refuse: an update pending (/metadata/ota/snapshot-boot)", () -> { Scenario s = hb("ota"); s.put("/metadata/ota/snapshot-boot", "_b".getBytes()); refused(s, "ota", null); });
        t("hb: boot_b differs from boot_a: in the copy plan of the XGIMI set", () -> {
            Scenario s = hb("boot");
            byte[] b = Files.readAllBytes(s.d.f(s.d.byName("boot_b")).toPath());
            b[7] ^= 1;
            s.put(s.d.byName("boot_b"), b);
            Engine.Plan p = plan(s);
            check(p.ok() && p.copy.contains("boot"), "plan " + p.copy + " " + failing(p));
        });
        t("hb fw: mboot_b differs from mboot_a: in the copy plan like the rest of the XGIMI set (2026-11-17), no refusal", () -> {
            Scenario s = hb("mboot");
            byte[] b = Files.readAllBytes(s.d.f(s.d.byName("mboot_b")).toPath());
            b[7] ^= 1;
            s.put(s.d.byName("mboot_b"), b);
            Engine.Plan p = plan(s);
            check(p.ok() && p.copy.contains("mboot"), "plan " + p.copy + " " + failing(p));
            check(org.lumen.fwcopy.FwModel.HB.keepEqual.isEmpty(), "the HB keeps nothing out of the install copy");
            eq(org.lumen.fwcopy.FwModel.HB.installOnly.toString(), "[mboot]", "mboot stays out of Lumen's own update on the HB");
        });
        t("hb fw: no slot-set rule on the HB (its two stock builds have different kernels): no marks, nothing kept as the other slot's own", () -> {
            check(Profile.HB.marks.isEmpty() && Profile.HB.vendorPaired.isEmpty(), "Profile.HB marks " + Profile.HB.marks);
        });
        for (String[] mv : new String[][] {{"G0130", "6.16.24"}, {"G0130", "6.17.12"}, {"G0130", "6.17.18"}, {"G0148", "6.17.12"}, {"G0148", "6.17.18"},
                {"G0118", "6.17.12"}, {"G0118", "6.17.18"}})
            t("hb fw: " + mv[0] + " on " + mv[1] + ", the other slot holds another stock build after XGIMI's own update (every pair differs, the MBoot "
                    + "too): the whole set copied from the running slot with the consent, read back, slot a untouched, the first stages (the same "
                    + "build in both areas) untouched", () -> {
                Scenario s = hbRev("hbfw" + mv[0] + mv[1].replace(".", ""), mv[0], mv[1]);
                String[] set = {"armfw", "boot", "bootdata", "dtbo", "mboot", "optee", "tvconfig", "tvservice", "vbmeta_system", "xgimiconfig"};
                for (String n : set) {
                    byte[] b = Files.readAllBytes(s.d.f(s.d.byName(n + "_b")).toPath());
                    b[100] ^= 1;
                    b[b.length - 1] ^= 1;
                    s.put(s.d.byName(n + "_b"), b);
                }
                String id = checkOk(s);
                Engine.Plan p = plan(s);
                eq(p.copy.toString(), Arrays.asList(set).toString(), "copied");
                check(p.kept.isEmpty() && p.otherStock == null, "kept as the other slot's own: " + p.kept + " " + p.otherStock);
                for (Engine.Check c : p.checks) check(!c.id.equals("slotset"), "a slot-set line on the HB: " + c.text);
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
                Map<String, String> after = s.snapshot();
                for (String n : set) eq(after.get(n + "_b"), before.get(n + "_a"), n + "_b = " + n + "_a");
                for (String k : before.keySet()) if (k.endsWith("_a") && !k.equals("vbmeta_a")) eq(after.get(k), before.get(k), k + " (the stock slot) untouched");
                eq(after.get("rom_emmc_boot_b"), before.get("rom_emmc_boot_b"), "rom_emmc_boot_b untouched: it holds the running vendor's file");
                check(s.d.events.stream().noneMatch(e -> e.contains("rom_emmc_boot") || e.startsWith("sys ")), "the eMMC boot areas opened: " + s.d.events);
            });
        firstStage();
        consent();
        t("hb fw: the MBoot differs and the user did not allow the copy (or allowed another plan): refused, nothing written", () -> {
            for (String consent : new String[] {"", "0000000000000000000000000000000000000000000000000000000000000000"}) {
                Scenario s = hb("hbfwno" + consent.length());
                byte[] b = Files.readAllBytes(s.d.f(s.d.byName("mboot_b")).toPath());
                b[7] ^= 1;
                s.put(s.d.byName("mboot_b"), b);
                String id = checkOk(s);
                check(plan(s).copy.contains("mboot") && FwConsent.ask(s.d.prop(Engine.FW_PLAN)), "the app asks about the copy: " + s.d.prop(Engine.FW_PLAN));
                s.d.props.put(Engine.FW_CONSENT, consent);
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
                eq(s.snapshot(), before, "written");
                check(s.d.events.stream().noneMatch(e -> e.startsWith("hal") || e.startsWith("write")), "touched: " + s.d.events);
            }
        });
        t("hb fw: fwcopy (read only, any system): the MBoot in the set and in the dry run, vbmeta left out, nothing written", () -> {
            Scenario s = hb("hbfwdry");
            byte[] b = Files.readAllBytes(s.d.f(s.d.byName("mboot_b")).toPath());
            b[7] ^= 1;
            s.put(s.d.byName("mboot_b"), b);
            Map<String, String> before = s.snapshot();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            eq(RootMain.run(s.d, "fwcopy", null, new PrintStream(bo)), 0, "rc");
            String out = bo.toString();
            check(out.contains("SET\tvbmeta\tLEFT_OUT") && out.contains("SET\tmboot\tCOPY") && out.contains("FW\tboot\tsame") && out.contains("FW\tmboot\tcopy")
                    && out.contains("WOULD: copy mboot_a -> mboot_b") && out.contains("dry run: dry run: ") && !out.contains("differs-kept"), out);
            eq(s.snapshot(), before, "written");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("hal") || e.startsWith("write")), "touched: " + s.d.events);
        });
        t("refuse: a codec file of another firmware", () -> {
            Scenario s = hb("blob");
            Files.write(new File(s.root, "stock/system/system/lib/libcodec2_soft_common.so").toPath(), "other".getBytes());
            refused(s, "blobs", "libcodec2_soft_common.so");
        });
        t("refuse: no VNDK APEX in the stock slot", () -> {
            Scenario s = hb("noapex");
            s.deleteStockVndk();
            refused(s, "blobs", "libstagefright_foundation");
            String why = failing(plan(s));
            check(why.contains("no stock APEX named com.android.vndk.v33") && !why.contains("has sha256"), "the GSI copy was looked at: " + why);
        });
        t("refuse: wrong boot HAL client (aidl on the HB)", () -> { Scenario s = hb("hal"); s.d.halKind = "aidl"; refused(s, "hal", null); });
        t("refuse: Z9X on stock 6.15.19 plans and dry-runs, but a real install is refused (DRY row)", () -> {
            Scenario s = Z9xTests.z9xAt("z9x", "6.15.19");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "z9x plan");
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", p.id, QUIET), 1, "real install rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            eq(s.snapshot(), before, "written");
            eq(RootMain.run(s.d, "dry", p.id, QUIET), 0, "dry rc");
        });
        t("refuse: install with a stale plan id writes nothing", () -> {
            Scenario s = hb("stale");
            String id = checkOk(s);
            s.put(s.d.byName("optee_a"), s.random(1 << 20));   // the projector changed after the user saw the plan
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.snapshot(), before, "written");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("hal")), "HAL called");
        });
        t("refuse: reboot without a finished install", () -> {
            Scenario s = hb("noreboot");
            eq(RootMain.run(s.d, "reboot", null, QUIET), 1, "rc");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("reboot")), "rebooted");
        });
    }

    // ------------------------------------------------------------------------------------------------ failures
    // ------------------------------------------------------------------------------------------------ HB revisions
    /**
     * The verdict for THIS image (2026-11-10, the design notes with the 6.17.12 changes in the
     * image; 2026-11-11 for the public beta 1.0.10-beta9: G0148 on 6.17.12 LIVE before a live G0148 test;
     * 2026-12-01: G0118 on 6.17.12 LIVE, its six stock reports byte-equal to the G0148 6.17.12 dump but the amplifier):
     * 2026-12-26: 6.17.18 as 6.17.12 on all three.
     * G0130 on 6.16.24, 6.17.12 and 6.17.18 LIVE, G0148 and G0118 on 6.17.12 and 6.17.18 LIVE, the rest REFUSE (G0148 on 6.16.24 is
     * cross-flashed, no G0118 on 6.16.24 was ever read, other firmware unknown).
     */
    static RevisionVerdict matrix(String m, String v) {
        if ("G0130".equals(m) && "6.16.24".equals(v)) return RevisionVerdict.LIVE;
        if ("6.17.12".equals(v) || "6.17.18".equals(v)) return RevisionVerdict.LIVE;
        return RevisionVerdict.REFUSE;
    }

    /**
     * The table with the G0148 6.17.12 row as it was before 2026-11-11 (DRY: check and dry run only): the DRY machinery
     * (no write, the refusal text, the live prop reset, no switch opens it) keeps its cases although no row of THIS
     * image is DRY any more.
     */
    static void withG0148Dry(Case c) throws Exception {
        List<Revisions.Row> keep = Revisions.rows;
        try {
            List<Revisions.Row> dry = new java.util.ArrayList<>();
            for (Revisions.Row r : Revisions.TABLE) {
                dry.add(r.model.equals("G0148") && r.version.equals("6.17.12")
                        ? Revisions.row(r.profile, r.model, r.label, r.version, RevisionVerdict.DRY, r.product, r.blobsSet,
                                "test: check and dry run only")
                        : r);
            }
            Revisions.rows = dry;
            c.run();
        } finally {
            Revisions.rows = keep;
        }
    }

    /**
     * The first boot stage (2026-11-18, vendors/xgimi/modules/lumen-fwcopy PostWrite): copied the stock way only where every
     * rule holds, refused with the reason otherwise, nothing written then. The copy end to end needs XGIMI's real
     * post-install step (LF_POSTINST): a stand-in is refused by its sha256, as on a projector with an unknown firmware.
     */
    static void firstStage() {
        t("hb first stage: slot b's area holds another first stage (as after XGIMI's update) and the post-install step is not one whose code "
                + "was read: refused at the check with that reason, nothing written, no force_ro touched", () -> {
            Scenario s = hb("hbfsstandin");
            byte[] older = s.random(s.firstStage.length);
            older[0] = 2;
            s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(older));
            Engine.Plan p = plan(s);
            check(!p.ok() && failing(p).contains("post-install step /vendor/bin/postinst_mtk") && failing(p).contains("not one whose code was read"), failing(p));
            check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("sys ")), "written: " + s.d.events);
        });
        String[][] bad = {
                {"ext_csd 0x10", "EXT_CSD[179] of mmcblk0 is 0x10 (boot area 2)"},
                {"ext_csd 0x38", "EXT_CSD[179] of mmcblk0 is 0x38 (boot area 7)"},
                {"no ext_csd", "the eMMC boot areas cannot be read"},
                {"link", "rom_emmc_boot_b points at mmcblk0boot0, not mmcblk0boot1"},
                {"running area", "rom_emmc_boot_a differs from /vendor/bin/rom_emmc_boot.bin at 0x10"},
                {"package", "is a multi-chip package"},
                {"short file", "the projector's own ranges of the model do not fit"}};
        for (String[] c : bad)
            t("hb first stage, " + c[0] + ": the first stage is not written, the install refused at the check (" + c[1] + "), nothing written", () -> {
                Scenario s = hb("hbfsbad" + c[0].replace(" ", ""));
                byte[] older = s.random(s.firstStage.length);
                older[0] = 2;
                s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(older));
                if (c[0].equals("ext_csd 0x10")) s.extCsd(0x10);
                if (c[0].equals("ext_csd 0x38")) s.extCsd(0x38);
                if (c[0].equals("no ext_csd")) Files.delete(s.d.f("/sys/kernel/debug/mmc0/mmc0:0001/ext_csd").toPath());
                if (c[0].equals("link")) s.d.links.put("/dev/block/by-name/rom_emmc_boot_b", "/dev/block/mmcblk0boot0");
                if (c[0].equals("running area")) {
                    byte[] a = Scenario.area(s.firstStage);
                    a[0x10] ^= 1;
                    s.put(s.d.byName("rom_emmc_boot_a"), a);
                }
                if (c[0].equals("package") || c[0].equals("short file")) {
                    byte[] f = c[0].equals("package") ? s.firstStage.clone() : Arrays.copyOf(s.firstStage, 0x40000);
                    if (c[0].equals("package")) System.arraycopy("MOPF".getBytes(StandardCharsets.US_ASCII), 0, f, 0, 4);
                    s.sys(Scenario.FIRST_STAGE_FILE, f);
                    byte[] a = Scenario.area(s.firstStage);   // the running area holds the new file, the same size as area b
                    Arrays.fill(a, 0, s.firstStage.length, (byte) 0);
                    System.arraycopy(f, 0, a, 0, f.length);
                    s.put(s.d.byName("rom_emmc_boot_a"), a);
                }
                Engine.Plan p = plan(s);
                check(!p.ok() && failing(p).contains(c[1]), failing(p));
                check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("sys ")), "written: " + s.d.events);
            });
        t("hb first stage, the real post-install step (LF_POSTINST): slot b's older first stage replaced by the running vendor's file after mboot and "
                + "the rest, before the switch, force_ro 0 only around it, read back, area a untouched", () -> {
            Scenario s = hb("hbfsreal");
            if (!s.realWriter("hb")) { System.out.println("     (skipped: no LF_POSTINST hb)"); return; }
            String[] set = {"armfw", "boot", "bootdata", "dtbo", "mboot", "optee", "tvconfig", "tvservice", "vbmeta_system", "xgimiconfig"};
            for (String n : set) {
                byte[] b = Files.readAllBytes(s.d.f(s.d.byName(n + "_b")).toPath());
                b[100] ^= 1;
                s.put(s.d.byName(n + "_b"), b);
            }
            byte[] older = s.random(s.firstStage.length);
            older[0] = 2;
            byte[] areaB = Scenario.area(older);
            areaB[areaB.length - 1] = 9;   // past the file: stock never writes there, neither does the copy
            s.put(s.d.byName("rom_emmc_boot_b"), areaB);
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            eq(p.copy.get(p.copy.size() - 1), "rom_emmc_boot", "the first stage is the last copy: " + p.copy);
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
            Map<String, String> after = s.snapshot();
            byte[] b = Files.readAllBytes(s.d.f(s.d.byName("rom_emmc_boot_b")).toPath());
            check(Arrays.equals(Arrays.copyOf(b, s.firstStage.length), s.firstStage), "area b holds the running vendor's file at 0");
            eq(b[b.length - 1], (byte) 9, "nothing past the file written");
            eq(after.get("rom_emmc_boot_a"), before.get("rom_emmc_boot_a"), "area a (the running one) untouched");
            for (String n : set) eq(after.get(n + "_b"), before.get(n + "_a"), n + "_b = " + n + "_a");
            List<String> ev = s.d.events;
            int off = ev.indexOf("sys /sys/block/mmcblk0boot1/force_ro 0"), on = ev.lastIndexOf("sys /sys/block/mmcblk0boot1/force_ro 1");
            int w = ev.indexOf("write-open /dev/block/by-name/rom_emmc_boot_b"), act = ev.indexOf("hal setActive 1");
            int lastSet = -1;
            for (int i = 0; i < ev.size(); i++)
                for (String n : set) if (ev.get(i).equals("write-open /dev/block/by-name/" + n + "_b")) lastSet = i;
            check(lastSet >= 0 && lastSet < off && off < w && w < on && on < act, "order: last set write " + lastSet + ", force_ro 0 " + off
                    + ", first stage " + w + ", force_ro 1 " + on + ", switch " + act + ": " + ev);
            eq(ev.stream().filter(e -> e.contains("mmcblk0boot0") || e.contains("rom_emmc_boot_a")).count(), 0L, "area a never opened or unlocked");
            eq(new String(Files.readAllBytes(s.d.f("/sys/block/mmcblk0boot1/force_ro").toPath()), StandardCharsets.US_ASCII).trim(), "1", "force_ro 1 again");
            check(String.join("\n", s.d.log).contains("EXT_CSD[179] of mmcblk0 now"), "the boot area after the switch in the report");
        });
    }

    /**
     * The app and its root wrapper on the fake (InstallActivity.confirm and startInstall, image/lumen_dsu_install.sh):
     * the XGIMI files dialog when FwConsent.ask says so, the user's answer, then the install request of the plan shown.
     * Returns {1 when the dialog was shown, the install's exit status}.
     */
    static int[] appInstall(Scenario s, boolean allow) {
        String planId = s.d.prop("sys.lumen.dsu.plan");
        s.d.setProp(Engine.FW_CONSENT, "");                                   // confirm(): no allowance yet
        boolean asked = FwConsent.ask(s.d.prop(Engine.FW_PLAN));
        String allowedFor = asked && allow ? planId : "";                     // Allow names the plan shown
        s.d.setProp(Engine.FW_CONSENT, FwConsent.request(planId, allowedFor)); // startInstall()
        String fw = s.d.prop(Engine.FW_CONSENT);                              // the wrapper hands it to RootMain
        return new int[] {asked ? 1 : 0, RootMain.run(s.d, "install", planId, fw, QUIET)};
    }

    /** an HB whose mboot_b differs (one file to copy), checked: the plan id */
    static String hbOneCopy(Scenario s) throws IOException {
        byte[] b = Files.readAllBytes(s.d.f(s.d.byName("mboot_b")).toPath());
        b[7] ^= 1;
        s.put(s.d.byName("mboot_b"), b);
        eq(RootMain.run(s.d, "check", null, QUIET), 0, "check");
        return s.d.prop("sys.lumen.dsu.plan");
    }

    /**
     * The live failure on the G0130 of 2026-11-18 (stock 6.17.12 in slot b, test 1.0.10-beta18): XGIMI's update had
     * left every file of the set and the first boot stage different in the other half, the check planned 11 copies,
     * the app never asked about them and the install stopped at "Checking once more" with 01-01 (the copy was not
     * allowed for this plan), nothing written.
     */
    static void consent() {
        t("consent: the whole XGIMI set of every model with an install, the first stage included, fits the property the app's dialog reads", () -> {
            for (org.lumen.fwcopy.FwModel m : org.lumen.fwcopy.FwModel.ALL) {
                if (m.refusal != null) continue;
                List<String> all = new ArrayList<>(m.pairs);
                all.removeAll(org.lumen.fwcopy.FwSet.NEVER);
                String v = FwConsent.published(all);
                check(v.length() <= Device.PROP_VALUE_MAX, m.family + ": '" + v + "' is " + v.length() + " bytes");
                check(FwConsent.ask(v), m.family + ": the app does not ask about " + all);
            }
        });
        t("consent, hb live 2026-11-18 (G0130 on 6.17.12 after XGIMI's update): every file of the set and the first stage differ, the app "
                + "asks about the copy, the user allows it, the install copies all 11 from the running half", () -> {
            Scenario s = hbRev("hbconsent", "G0130", "6.17.12");
            if (!s.realWriter("hb")) { System.out.println("     (skipped: no LF_POSTINST hb)"); return; }
            String[] set = {"armfw", "boot", "bootdata", "dtbo", "mboot", "optee", "tvconfig", "tvservice", "vbmeta_system", "xgimiconfig"};
            for (String n : set) {
                byte[] b = Files.readAllBytes(s.d.f(s.d.byName(n + "_b")).toPath());
                b[100] ^= 1;
                s.put(s.d.byName(n + "_b"), b);
            }
            byte[] older = s.random(s.firstStage.length);
            older[0] = 2;
            s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(older));
            eq(RootMain.run(s.d, "check", null, QUIET), 0, "check");
            Engine.Plan p = plan(s);
            eq(p.copy.size(), 11, "copies " + p.copy);
            Map<String, String> before = s.snapshot();
            int[] r = appInstall(s, true);
            check(r[0] == 1 && r[1] == 0, "dialog shown " + (r[0] == 1) + " (published '" + s.d.prop(Engine.FW_PLAN) + "'), install rc " + r[1]
                    + ": " + (s.d.log.isEmpty() ? "" : s.d.log.get(s.d.log.size() - 1)) + ", refused " + refused(s));
            Map<String, String> after = s.snapshot();
            for (String n : set) eq(after.get(n + "_b"), before.get(n + "_a"), n + "_b = " + n + "_a");
            byte[] b = Files.readAllBytes(s.d.f(s.d.byName("rom_emmc_boot_b")).toPath());
            check(Arrays.equals(Arrays.copyOf(b, s.firstStage.length), s.firstStage), "area b holds the running vendor's file");
            eq(refused(s).toString(), "[]", "properties refused");
        });
        t("consent: the dialog shows unless the check said nothing is copied (an unread or empty value asks too)", () -> {
            check(FwConsent.ask("1") && FwConsent.ask("11") && FwConsent.ask("") && !FwConsent.ask("0"), "ask");
            Scenario s = hb("hbconsentnone");
            for (String n : plan(s).copy) s.put(s.d.byName(n + "_b"), Files.readAllBytes(s.d.f(s.d.byName(n + "_a")).toPath()));
            eq(RootMain.run(s.d, "check", null, QUIET), 0, "check");
            eq(s.d.prop(Engine.FW_PLAN), "0", "nothing to copy on the same halves");
            int[] r = appInstall(s, false);
            check(r[0] == 0 && r[1] == 0, "no question, install rc " + r[1] + " " + s.d.log);
        });
        t("consent: Not now: the install request carries no consent, refused at the check step, nothing written", () -> {
            Scenario s = hb("hbconsentno");
            hbOneCopy(s);
            Map<String, String> before = s.snapshot();
            int[] r = appInstall(s, false);
            check(r[0] == 1 && r[1] == 1, "asked " + r[0] + ", rc " + r[1]);
            eq(s.d.prop("sys.lumen.dsu.fail"), "check", "stopped at");
            eq(s.snapshot(), before, "written");
        });
        t("consent: a new check of the same plan keeps the user's allowance, a check that gives another plan drops it and that install is refused", () -> {
            Scenario s = hb("hbconsentkeep");
            String id = hbOneCopy(s);
            s.d.setProp(Engine.FW_CONSENT, id);                    // the user allowed it
            eq(RootMain.run(s.d, "check", null, QUIET), 0, "the same check again");
            eq(s.d.prop("sys.lumen.dsu.plan"), id, "the same plan");
            eq(s.d.prop(Engine.FW_CONSENT), id, "the allowance kept");
            byte[] b = Files.readAllBytes(s.d.f(s.d.byName("optee_b")).toPath());
            b[9] ^= 1;
            s.put(s.d.byName("optee_b"), b);
            eq(RootMain.run(s.d, "check", null, QUIET), 0, "a check of another plan");
            check(!s.d.prop("sys.lumen.dsu.plan").equals(id), "another plan id");
            eq(s.d.prop(Engine.FW_CONSENT), "", "the allowance dropped");
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", s.d.prop("sys.lumen.dsu.plan"), id, QUIET), 1, "the old allowance with the new plan");
            eq(s.snapshot(), before, "written");
        });
        t("consent: a refused check drops the allowance", () -> {
            Scenario s = hb("hbconsentfail");
            String id = hbOneCopy(s);
            s.d.setProp(Engine.FW_CONSENT, id);
            s.d.props.put("ro.boot.xgimi.modelname", "G0999");
            eq(RootMain.run(s.d, "check", null, QUIET), 1, "refused");
            eq(s.d.prop(Engine.FW_CONSENT), "", "the allowance dropped");
        });
        t("consent: the plan cannot be handed to the app (a property not kept): the check is blocked, no plan id, the app shows an internal error", () -> {
            Scenario s = hb("hbconsentpub");
            s.d.refuseProps.add(Engine.FW_PLAN);
            byte[] b = Files.readAllBytes(s.d.f(s.d.byName("mboot_b")).toPath());
            b[7] ^= 1;
            s.put(s.d.byName("mboot_b"), b);
            eq(RootMain.run(s.d, "check", null, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "blocked", "state");
            eq(s.d.prop("sys.lumen.dsu.plan"), "", "plan id");
            eq(s.d.prop("sys.lumen.dsu.live"), "0", "live");
            String last = null;
            for (String l : report(s).split("\n")) if (l.startsWith("2\t")) last = l;
            check(last != null && last.startsWith("2\treport\tthe plan could not be handed to the app"), "report " + last);
            eq(CheckText.failKey("report", ""), "chk_internal", "shown as");
        });
    }

    static List<String> refused(Scenario s) {
        List<String> r = new ArrayList<>();
        for (String e : s.d.events) if (e.startsWith("setprop refused")) r.add(e);
        return r;
    }

    static Scenario hbRev(String n, String m, String v) throws Exception {
        Scenario s = hb(n);
        s.d.props.put("ro.boot.xgimi.modelname", m);
        if (v.isEmpty()) s.d.props.remove("ro.vendor.build.version.incremental");
        else s.d.props.put("ro.vendor.build.version.incremental", "v" + v);
        Revisions.Row r = Revisions.lookup("hb", m, v);
        if (r != null && r.product != null) s.d.props.put("ro.vendor.xgimi.product.name", r.product);
        if (v.startsWith("6.17.1")) s.stockPolicy61712();   // the audio policy original of 6.17.12 and 6.17.18 (second from=)
        return s;
    }

    static String report(Scenario s) throws IOException {
        return new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8);
    }

    /** the HB model codes x stock versions of Revisions: verdict, published gate, dry run, real install (2026-11-09) */
    static void revisions() throws Exception {
        t("revisions: the table = the matrix (LIVE G0130 on 6.16.24, 6.17.12 and 6.17.18, G0148 and G0118 on 6.17.12 and 6.17.18; the rest REFUSE)", () -> {
            eq(Revisions.live("hb").toString(), "[G0130 6.16.24, G0130 6.17.12, G0130 6.17.18, G0148 6.17.12, G0148 6.17.18, G0118 6.17.12, G0118 6.17.18]",
                    "LIVE rows (decisions 2026-11-10, 2026-11-11, 2026-12-01, 2026-12-26)");
            check(Revisions.G0148_LIVE, "G0148_LIVE is on (2026-11-11, public beta 1.0.10-beta9)");
            eq(Revisions.lookup("hb", "G0148", "6.17.12").verdict, RevisionVerdict.LIVE, "G0148 6.17.12 follows G0148_LIVE");
            eq(Revisions.lookup("hb", "G0148", "6.16.24").verdict, RevisionVerdict.REFUSE, "G0148 6.16.24 (cross-flash) refused");
            eq(Revisions.lookup("hb", "G0118", "6.17.12").verdict, RevisionVerdict.LIVE, "G0118 6.17.12 live (2026-12-01)");
            for (String v : new String[] {"6.16.24", "6.18.3"})
                eq(Revisions.lookup("hb", "G0118", v).verdict, RevisionVerdict.REFUSE, "G0118 " + v + " refused (never read)");
            for (Revisions.Row r : Revisions.TABLE)   // the HB rows; the Z9X keeps its 6.15.19 DRY row (Z9xTests)
                check(!"hb".equals(r.profile) || r.verdict != RevisionVerdict.DRY, "no HB DRY row in this image: " + r);
            eq(Revisions.models("hb").toString(), "[G0130, G0148, G0118]", "HB model codes");
            for (String m : Revisions.models("hb")) {
                check(Profile.of(m) == Profile.HB, m + " -> HB profile");
                Revisions.Row any = Revisions.lookup("hb", m, "9.9.9");
                check(any != null && Revisions.ANY.equals(any.version), m + " has an ANY row");
                eq(any.verdict, RevisionVerdict.REFUSE, m + ": an unknown stock version is refused (matrix: other firmware)");
                for (String v : new String[] {"6.16.24", "6.17.12", "6.17.17", "6.17.18", "6.17.19"}) eq(Revisions.lookup("hb", m, v).verdict, matrix(m, v), m + " " + v);
            }
            for (Revisions.Row r : Revisions.TABLE) {
                if (!r.profile.equals("hb")) continue;
                // the name users see (devices/g0130/device.conf name and model_names): G0118 is the Flagship edition
                check(r.note != null && !r.note.isBlank() && !r.note.contains(".md")   // the reason itself, no file that nobody has
                        && r.label.equals(r.model.equals("G0118") ? "XGIMI Z9X Flagship (G0118)" : "XGIMI Z9X HB" + (r.model.equals("G0130") ? "" : " (" + r.model + ")")),
                        "row text " + r);
                check(r.verdict == RevisionVerdict.REFUSE || r.product != null, "a row that may run names its stock product: " + r);
            }
            eq(Revisions.lookup("hb", "G0130", "6.16.24").blobsSet, "hb-v61624-a", "the LIVE row pins the image's blobs set");
            for (Revisions.Row r : Revisions.TABLE) {
                if (r.profile.equals("hb") && r.verdict != RevisionVerdict.REFUSE) eq(r.blobsSet, "hb-v61624-a", "a row that may run pins the blobs set: " + r);
            }
            for (String v : new String[] {"6.17.12", "6.17.18"}) {
                eq(Revisions.lookup("hb", "G0148", v).product, "Product_dapengfhm", "G0148 product (dump getprop)");
                eq(Revisions.lookup("hb", "G0118", v).product, "Product_dapenghm", "G0118 product (report LR-UXZ7KR getprop)");
            }
            check(Profile.of("G0101") == null, "an HB-family code without rows is not supported");
            check(Revisions.has("x50") && Revisions.has("x50max") && Revisions.has("z9x"), "every profile is gated by the table");
        });
        t("revisions: stock version from ro.vendor.build.version.incremental, the vendor fingerprint as fallback", () -> {
            eq(Revisions.normalize("v6.16.24"), "6.16.24", "v prefix");
            eq(Revisions.normalize(" V6.17.12 "), "6.17.12", "V prefix, spaces");
            eq(Revisions.normalize("6.17.12"), "6.17.12", "bare");
            eq(Revisions.normalize("eng.build"), "", "not a version");
            eq(Revisions.normalize(null), "", "null");
            Scenario s = hb("revver");
            eq(Revisions.stockVersion(s.d), "6.16.24", "incremental");
            s.d.props.remove("ro.vendor.build.version.incremental");
            s.d.props.put("ro.vendor.build.fingerprint", "XGIMI/Product_dapengfhm/goat_elegant:13/TP1A.220624.021.A1/v6.17.12:user/dev-keys");
            eq(Revisions.stockVersion(s.d), "6.17.12", "fingerprint fallback");
            s.d.props.put("ro.vendor.build.fingerprint", "XGIMI/x/goat_elegant:13/TP1A/1234:user/dev-keys");
            eq(Revisions.stockVersion(s.d), "", "no version anywhere");
        });
        String[] versions = {"6.16.24", "6.17.12", "6.17.18", "6.18.3", ""};
        for (String m : Revisions.models("hb")) {
            for (String v : versions) {
                RevisionVerdict want = matrix(m, v);
                String vl = v.isEmpty() ? "unknown" : v;
                String who = m + " on stock " + (v.isEmpty() ? "of unknown version" : v);
                t("revisions: " + m + " on stock " + vl + " -> " + want + (want == RevisionVerdict.LIVE ? ": check, dry run and the real install"
                        : want == RevisionVerdict.DRY ? ": check and dry run, real install refused, nothing written" : ": check fails, no plan, no dry run, nothing written"), () -> {
                    Scenario s = hbRev("rev" + m + vl, m, v);
                    Map<String, String> before = s.snapshot();
                    byte[] sup = s.superBytes();
                    if (want == RevisionVerdict.REFUSE) {
                        refused(s, "revision", who + ":");
                        eq(RootMain.run(s.d, "check", null, QUIET), 1, "check rc");
                        eq(s.d.prop("sys.lumen.dsu.state"), "blocked", "state");
                        eq(s.d.prop("sys.lumen.dsu.plan"), "", "plan id");
                        eq(s.d.prop("sys.lumen.dsu.live"), "0", "live");
                        eq(s.d.prop("sys.lumen.dsu.gate"), "refuse", "gate");
                        eq(s.d.prop("sys.lumen.dsu.model") + "|" + s.d.prop("sys.lumen.dsu.stock"), m + "|" + v, "model and stock props");
                        check(report(s).contains("2\trevision\t" + who + ":"), "report names model and version: " + report(s));
                        eq(RootMain.run(s.d, "dry", "0".repeat(64), QUIET), 1, "dry rc");
                        eq(RootMain.run(s.d, "install", "0".repeat(64), QUIET), 1, "install rc");
                    } else {
                        boolean live = want == RevisionVerdict.LIVE;
                        String id = checkOk(s);
                        eq(s.d.prop("sys.lumen.dsu.state"), "ready", "state");
                        eq(s.d.prop("sys.lumen.dsu.gate"), live ? "live" : "dry", "gate");
                        eq(s.d.prop("sys.lumen.dsu.model") + "|" + s.d.prop("sys.lumen.dsu.stock"), m + "|" + v, "model and stock props");
                        eq(s.d.prop("sys.lumen.dsu.live"), live ? "1" : "0", "live prop");
                        Engine.Check rv = null;
                        for (Engine.Check c : plan(s).checks) if (c.id.equals("revision")) rv = c;
                        check(rv != null && rv.level == (live ? Engine.OK : Engine.INFO) && rv.text.startsWith(who), "revision line " + rv);
                        eq(RootMain.run(s.d, "dry", id, QUIET), 0, "dry rc");
                        eq(s.d.prop("sys.lumen.dsu.state"), "dry_done", "dry state");
                        eq(s.snapshot(), before, "dry run wrote a partition");
                        s.d.events.clear();
                        int rc = RootMain.run(s.d, "install", id, QUIET);
                        if (live) {
                            eq(rc, 0, "real install rc " + s.d.log);
                            eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
                            check(!s.snapshot().get("vbmeta_b").equals(before.get("vbmeta_b")), "vbmeta_b not written");
                            return;
                        }
                        eq(rc, 1, "real install rc");
                        eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
                        String rep = report(s);
                        check(rep.contains(who + " is not cleared"), "refusal names model and version: " + rep);
                        check(rep.contains("cleared: " + String.join(", ", Revisions.live("hb"))), "refusal names the cleared revisions");
                    }
                    eq(s.snapshot(), before, "partitions written");
                    check(Arrays.equals(sup, s.superBytes()), "super written");
                    check(s.d.events.stream().noneMatch(e -> e.startsWith("hal") || e.startsWith("write-open")), "HAL or write: " + s.d.events);
                    check(!new File(s.d.workDir(), "installed").exists(), "marker");
                });
            }
        }
        t("revisions: a check after a LIVE check resets sys.lumen.dsu.live (a DRY row; a refused stock; a blocked check)", () -> {
            Scenario s = hb("revreset");
            checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.live"), "1", "live first");
            s.d.props.put("ro.boot.xgimi.modelname", "G0148");
            s.d.props.put("ro.vendor.xgimi.product.name", "Product_dapengfhm");
            s.d.props.put("ro.vendor.build.version.incremental", "v6.17.12");
            checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.live"), "1", "G0148 6.17.12 is live (2026-11-11)");
            eq(s.d.prop("sys.lumen.dsu.gate"), "live", "gate G0148 6.17.12");
            withG0148Dry(() -> {
                checkOk(s);
                eq(s.d.prop("sys.lumen.dsu.live"), "0", "live after the row turned DRY");
                eq(s.d.prop("sys.lumen.dsu.gate"), "dry", "gate");
            });
            checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.live"), "1", "live again on the image's table");
            s.d.props.put("ro.vendor.build.version.incremental", "v6.16.24");
            eq(RootMain.run(s.d, "check", null, QUIET), 1, "G0148 on 6.16.24 check rc");
            eq(s.d.prop("sys.lumen.dsu.live"), "0", "a refused cross-flash leaves no live=1 behind");
            s.d.props.put("ro.boot.xgimi.modelname", "G0130");
            s.d.props.put("ro.vendor.xgimi.product.name", "Product_dapengse");
            checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.live"), "1", "live again");
            s.d.props.put("ro.lumen.dsu_install", "0");
            eq(RootMain.run(s.d, "check", null, QUIET), 1, "blocked check rc");
            eq(s.d.prop("sys.lumen.dsu.live"), "0", "a blocked check leaves no live=1 behind");
        });
        t("revisions: G0130 on 6.17.12: the audio policy comes from its own original (second from=), real install done", () -> {
            Scenario s = hbRev("rev61712blobs", "G0130", "6.17.12");
            String id = checkOk(s);
            Engine.Check bl = null;
            for (Engine.Check c : plan(s).checks) if (c.id.equals("blobs")) bl = c;
            check(bl != null && bl.level == Engine.OK, "blobs line " + bl);
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "real install rc " + s.d.log);
            Scenario n = hbRev("rev61712unknown", "G0130", "6.17.12");
            Files.write(new File(n.vendorDir, "etc/audio_policy_configuration.xml").toPath(), "<another firmware/>\n".getBytes(StandardCharsets.US_ASCII));
            refused(n, "blobs", "hb_audio_policy_configuration.xml");
        });
        t("revisions: G0148_LIVE is the only switch: the G0148 6.17.12 row installs (switch on), as DRY it never writes", () -> {
            Scenario s = hbRev("revg0148on", "G0148", "6.17.12");
            String id = checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.live"), "1", "live with the switch on");
            eq(s.d.prop("sys.lumen.dsu.gate"), "live", "gate with the switch on");
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "real install rc " + s.d.log);
            eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
            check(!s.snapshot().get("vbmeta_b").equals(before.get("vbmeta_b")), "vbmeta_b not written");
            withG0148Dry(() -> {
                Scenario o = hbRev("revg0148off", "G0148", "6.17.12");
                String oid = checkOk(o);
                eq(o.d.prop("sys.lumen.dsu.gate"), "dry", "gate with the switch off");
                Map<String, String> b0 = o.snapshot();
                eq(RootMain.run(o.d, "install", oid, QUIET), 1, "real install rc");
                eq(o.snapshot(), b0, "written with the switch off");
                check(report(o).contains("G0148 on stock 6.17.12 is not cleared"), "refusal text: " + report(o));
            });
        });
        t("revisions: G0148 on 6.17.12 (live): the audio policy comes from that stock's own original, its product and config folder", () -> {
            Scenario s = hbRev("rev148blobs", "G0148", "6.17.12");
            String id = checkOk(s);
            Engine.Check bl = null, pr = null, cf = null;
            for (Engine.Check c : plan(s).checks) {
                if (c.id.equals("blobs")) bl = c;
                if (c.id.equals("product")) pr = c;
                if (c.id.equals("config")) cf = c;
            }
            check(bl != null && bl.level == Engine.OK, "blobs line " + bl);
            check(pr != null && pr.level == Engine.OK && pr.text.contains("Product_dapengfhm"), "product line " + pr);
            check(cf != null && cf.level == Engine.OK && cf.text.contains("G0148"), "config line " + cf);
            Scenario n = hbRev("rev148prod", "G0148", "6.17.12");
            n.d.props.put("ro.vendor.xgimi.product.name", "Product_dapengse");
            refused(n, "product", "expected Product_dapengfhm");
            Scenario u = hbRev("rev148unknown", "G0148", "6.17.12");
            Files.write(new File(u.vendorDir, "etc/audio_policy_configuration.xml").toPath(), "<another firmware/>\n".getBytes(StandardCharsets.US_ASCII));
            refused(u, "blobs", "hb_audio_policy_configuration.xml");
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "real install rc " + s.d.log);
        });
        t("revisions: G0118 on 6.17.12 (live): the audio policy comes from that stock's own original, its product and config folder", () -> {
            Scenario s = hbRev("rev118blobs", "G0118", "6.17.12");
            String id = checkOk(s);
            Engine.Check bl = null, pr = null, cf = null;
            for (Engine.Check c : plan(s).checks) {
                if (c.id.equals("blobs")) bl = c;
                if (c.id.equals("product")) pr = c;
                if (c.id.equals("config")) cf = c;
            }
            check(bl != null && bl.level == Engine.OK, "blobs line " + bl);
            check(pr != null && pr.level == Engine.OK && pr.text.contains("Product_dapenghm"), "product line " + pr);
            check(cf != null && cf.level == Engine.OK && cf.text.contains("G0118"), "config line " + cf);
            Scenario n = hbRev("rev118prod", "G0118", "6.17.12");
            n.d.props.put("ro.vendor.xgimi.product.name", "Product_dapengfhm");
            refused(n, "product", "expected Product_dapenghm");
            Scenario c = hbRev("rev118nocfg", "G0118", "6.17.12");
            Files.delete(c.d.f(Profile.XGIMICONFIG + "/G0118/system.ini").toPath());
            Files.delete(c.d.f(Profile.XGIMICONFIG + "/G0118").toPath());
            refused(c, "config", "G0118");
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "real install rc " + s.d.log);
            eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
        });
        t("revisions: an old X50 user switch property opens no DRY HB row (G0148 on 6.17.12 as DRY) and no refused one (G0148 6.16.24, G0118 6.16.24)", () -> {
            withG0148Dry(() -> {
                Scenario s = hbRev("revswitch", "G0148", "6.17.12");
                String id = checkOk(s);
                X50Tests.oldSwitch(s, id);
                eq(RootMain.run(s.d, "check", null, QUIET), 0, "check rc");
                eq(s.d.prop("sys.lumen.dsu.live"), "0", "live with the old X50 switch");
                Map<String, String> before = s.snapshot();
                s.d.events.clear();
                eq(RootMain.run(s.d, "install", id, QUIET), 1, "real install rc");
                eq(s.snapshot(), before, "written");
                check(s.d.events.stream().noneMatch(e -> e.startsWith("hal") || e.startsWith("write-open")), "HAL or write: " + s.d.events);
            });
            for (String[] mv : new String[][] {{"G0148", "6.16.24"}, {"G0118", "6.16.24"}}) {
                Scenario s = hbRev("revswitch" + mv[0] + mv[1], mv[0], mv[1]);
                X50Tests.oldSwitch(s, "0".repeat(64));
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "check", null, QUIET), 1, mv[0] + " " + mv[1] + " check rc");
                eq(RootMain.run(s.d, "install", "0".repeat(64), QUIET), 1, mv[0] + " " + mv[1] + " install rc");
                eq(s.snapshot(), before, mv[0] + " " + mv[1] + " written");
            }
        });
        t("revisions: a stock product that is not the row's (cross-flash) fails the check", () -> {
            Scenario s = hb("revprod");
            s.d.props.put("ro.vendor.xgimi.product.name", "Product_dapengfhm");
            refused(s, "product", "expected Product_dapengse");
        });
        t("revisions: an empty stock product only warns (LIVE stays LIVE)", () -> {
            Scenario s = hb("revprodempty");
            s.d.props.remove("ro.vendor.xgimi.product.name");
            checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.live"), "1", "live");
            check(plan(s).checks.stream().anyMatch(c -> c.id.equals("product") && c.level == Engine.WARN), "product warning");
        });
        t("revisions: the stock vendor without the model's config folder fails; no xgimiconfig at all only warns", () -> {
            Scenario s = hb("revcfg");
            Files.delete(s.d.f(Profile.XGIMICONFIG + "/G0130/system.ini").toPath());
            refused(s, "config", "no config folder for the G0130");
            Scenario n = hb("revcfgnone");
            deleteTree(n.d.f(Profile.XGIMICONFIG));
            checkOk(n);
            eq(n.d.prop("sys.lumen.dsu.live"), "1", "live without a readable xgimiconfig");
            check(plan(n).checks.stream().anyMatch(c -> c.id.equals("config") && c.level == Engine.WARN), "config warning");
        });
        t("revisions: G0101 (goat_elegant code without rows) refused as not supported", () -> {
            Scenario s = hb("revg0101");
            s.d.props.put("ro.boot.xgimi.modelname", "G0101");
            refused(s, "model", "not supported");
        });
        t("revisions: a REFUSE row of the exact version wins over the model's other rows; dry run refused", () -> {
            List<Revisions.Row> keep = Revisions.rows;
            try {
                Revisions.rows = Arrays.asList(
                        Revisions.row("hb", "G0130", "XGIMI Z9X HB", "6.16.24", RevisionVerdict.REFUSE, null, null, "test: refused revision"),
                        Revisions.row("hb", "G0130", "XGIMI Z9X HB", Revisions.ANY, RevisionVerdict.LIVE, "Product_dapengse", null, "test any"));
                Scenario s = hb("revrefuse");
                refused(s, "revision", "G0130 on stock 6.16.24: test: refused revision");
                eq(RootMain.run(s.d, "check", null, QUIET), 1, "check rc");
                eq(s.d.prop("sys.lumen.dsu.gate"), "refuse", "gate");
                eq(RootMain.run(s.d, "dry", "0".repeat(64), QUIET), 1, "dry rc");
            } finally {
                Revisions.rows = keep;
            }
        });
        t("revisions: the blobs-set quirk of a row refuses an image whose allow-list is another set", () -> {
            List<Revisions.Row> keep = Revisions.rows;
            try {
                Revisions.rows = Arrays.asList(Revisions.row("hb", "G0130", "XGIMI Z9X HB", "6.16.24", RevisionVerdict.LIVE, "Product_dapengse", "hb-v61712-x", "test quirk"),
                        Revisions.row("hb", "G0130", "XGIMI Z9X HB", Revisions.ANY, RevisionVerdict.DRY, null, null, "test any"));
                refused(hb("revquirk"), "blobs", "needs set hb-v61712-x");
            } finally {
                Revisions.rows = keep;
            }
            Scenario s = hb("revquirkok");
            checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.live"), "1", "live with the matching set hb-v61624-a");
        });
        t("strings: the gate texts (values, values-ru) name the model (%1$s) and the stock version (%2$s), no long dashes", () -> {
            String g = System.getProperty("gsi");
            for (String loc : new String[] {"values", "values-ru"}) {
                String x = new String(Files.readAllBytes(new File(g, "apps/live-installer/res/" + loc + "/strings.xml").toPath()), StandardCharsets.UTF_8);
                java.util.regex.Matcher dry = java.util.regex.Pattern.compile("name=\"gate_dry\">([^<]*)<").matcher(x);
                java.util.regex.Matcher ref = java.util.regex.Pattern.compile("name=\"gate_refuse\">([^<]*)<").matcher(x);
                check(dry.find() && dry.group(1).contains("%1$s") && dry.group(1).contains("%2$s") && dry.group(1).contains("%3$s"), loc + " gate_dry");
                check(ref.find() && ref.group(1).contains("%1$s") && ref.group(1).contains("%2$s"), loc + " gate_refuse");
                check(x.contains("name=\"stock_unknown\""), loc + " stock_unknown");
                check(x.indexOf('\u2014') < 0 && x.indexOf('\u2013') < 0, loc + ": em or en dash");
            }
        });
    }

    static void failures() throws Exception {
        t("fail: HAL refuses setActive -> wipe request and slot-b table taken back, stock stays active", () -> {
            Scenario s = hb("noact");
            String id = checkOk(s);
            byte[] misc0 = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            s.d.failSetActive = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            check(Arrays.equals(Arrays.copyOf(misc, 2048), Arrays.copyOf(misc0, 2048)), "BCB not restored");
            Misc.Bcab bc = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
            eq(bc.slots[0].toString(), "priority 15, tries 2, successful 1", "stock slot");
            eq(bc.slots[1].tries, 0, "slot b unbootable (tries 0: AOSP keeps the priority)");
            byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
            check(Arrays.equals(head, s.head), "LP metadata not restored");
            check(!s.d.gsiCalls.contains("wipe"), "DSU wiped after a failure");
            eq(Avb.flags(Files.readAllBytes(s.d.f(s.d.byName("vbmeta_a")).toPath())), 0L, "stock vbmeta_a untouched when the switch fails (beta6)");
            check(s.d.log.stream().noneMatch(x -> x.startsWith("written: vbmeta_a")), "vbmeta_a written before the verified switch");
        });
        t("beta6: a stock vbmeta that already has flags 3 is not written again; the record still goes to MANIFEST", () -> {
            Scenario s = hb("va3");
            java.nio.file.Path pa = s.d.f(s.d.byName("vbmeta_a")).toPath();
            Files.write(pa, Avb.withFlags(Files.readAllBytes(pa), 3));
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            check(p.vbmetaStockNew == null, "vbmeta_a planned although it has flags 3");
            check(p.stockRecord != null && p.stockRecord.startsWith("stock_slot=_a\nstock_system="), "record " + p.stockRecord);
            byte[] va0 = Files.readAllBytes(pa);
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
            check(Arrays.equals(Files.readAllBytes(pa), va0), "vbmeta_a changed");
            check(s.d.log.stream().noneMatch(x -> x.startsWith("written: vbmeta_a")), "vbmeta_a written");
        });
        t("fail: HAL says yes but the A/B block is unchanged -> back to stock", () -> {
            Scenario s = hb("noop");
            String id = checkOk(s);
            s.d.noopSetActive = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            check(!Misc.isWipeRequest(Arrays.copyOf(misc, 2048)), "wipe request left");
            Misc.Bcab bc = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
            check(bc.slots[0].priority > bc.slots[1].priority, "stock not first: " + bc.describe());
        });
        t("fail: a HAL that zeroes only the priority (tries left) -> slot b counts as bootable, nothing else written", () -> {
            Scenario s = hb("prio0");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            s.d.zeroPriorityOnly = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            for (String k : before.keySet()) if (!k.equals("misc")) eq(s.snapshot().get(k), before.get(k), k);
            check(Arrays.equals(sup, s.superBytes()), "super");
        });
        for (String mode : new String[] {"bad switch", "HAL says no but switched"}) {
            t("fail: " + mode + " and no way back -> nothing taken back (slot b keeps its table and the wipe request)", () -> {
                Scenario s = hb("noback");
                String id = checkOk(s);
                Engine.Plan p = plan(s);
                if (mode.startsWith("bad")) s.d.badActivate = true; else s.d.lieSetActive = true;
                s.d.noWayBack = true;
                eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
                eq(s.d.prop("sys.lumen.dsu.state"), "failed", "state");
                byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
                check(Misc.isWipeRequest(Arrays.copyOf(misc, 2048)), "wipe request taken back while slot b may be active");
                byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
                eq(Lp.readSlot(head, 1, false).sha256, p.lp.newTableSha256, "slot b table taken back while slot b may be active");
                eq(Lp.readSlot(head, 1, true).sha256, p.lp.newTableSha256, "slot b backup table");
                eq(Lp.readSlot(head, 0, false).sha256, Lp.readSlot(s.head, 0, false).sha256, "slot a table");
            });
        }
        t("fail: bad switch and a way back that answers yes but changes nothing -> judged by the read-back, nothing taken back", () -> {
            Scenario s = hb("noopback");
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            s.d.badActivate = true;
            s.d.noopWayBack = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed", "state");
            byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            check(Misc.isWipeRequest(Arrays.copyOf(misc, 2048)), "wipe request taken back while slot b is active");
            byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
            eq(Lp.readSlot(head, 1, false).sha256, p.lp.newTableSha256, "slot b table taken back while slot b is active");
        });
        t("fail: an error after the verified slot switch -> nothing taken back, reported as not stock-safe", () -> {
            Scenario s = hb("postswitch");
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            s.d.throwOnGsiWipe = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed", "state");
            byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            check(Misc.isWipeRequest(Arrays.copyOf(misc, 2048)), "wipe request taken back after the switch");
            Misc.Bcab bc = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
            check(bc.slots[1].priority > bc.slots[0].priority && bc.slots[1].tries > 0, "slot b not active: " + bc.describe());
            byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
            eq(Lp.readSlot(head, 1, false).sha256, p.lp.newTableSha256, "slot b table taken back after the switch");
            eq(Lp.readSlot(head, 1, true).sha256, p.lp.newTableSha256, "slot b backup table");
        });
        t("fail: HAL says no but switched, the way back works -> stock active, slot b unbootable, everything taken back", () -> {
            Scenario s = hb("lieback");
            String id = checkOk(s);
            byte[] misc0 = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            s.d.lieSetActive = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            check(Arrays.equals(Arrays.copyOf(misc, 2048), Arrays.copyOf(misc0, 2048)), "BCB not restored");
            Misc.Bcab bc = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
            check(bc.slots[0].successful == 1 && bc.slots[0].tries > 0 && bc.slots[0].priority > bc.slots[1].priority, "stock not first: " + bc.describe());
            eq(bc.slots[1].tries, 0, "slot b unbootable");
            check(Arrays.equals(Arrays.copyOf(s.superBytes(), s.head.length), s.head), "LP metadata not restored");
        });
        t("fail: HAL refuses unbootable -> nothing written", () -> {
            Scenario s = hb("nounb");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            s.d.failUnbootable = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(sup, s.superBytes()), "super");
        });
        if (!System.getProperty("avbtool", "").isEmpty()) {
            t("fail: damaged DSU image (hash tree mismatch) -> nothing written", () -> {
                Scenario s = hb("damaged");
                String id = checkOk(s);
                try (Blk w = s.d.open(s.d.mapper("system_gsi"), true)) { w.write(12345, new byte[] {1, 2, 3}, 0, 3); }
                Map<String, String> before = s.snapshot();
                byte[] sup = s.superBytes();
                eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
                check(s.d.log.stream().anyMatch(x -> x.contains("hash tree")), "no hash tree message: " + s.d.log);
                eq(s.snapshot(), before, "partitions");
                check(Arrays.equals(sup, s.superBytes()), "super");
            });
        }
    }

    /** Never through a link: it could lead out of the folder. */
    static void deleteTree(File f) {
        File[] c = Files.isSymbolicLink(f.toPath()) ? null : f.listFiles();
        if (c != null) for (File x : c) deleteTree(x);
        f.delete();
    }
}
