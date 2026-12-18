// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.lumen.dsuinstall.DsuTests.QUIET;
import static org.lumen.dsuinstall.DsuTests.check;
import static org.lumen.dsuinstall.DsuTests.checkOk;
import static org.lumen.dsuinstall.DsuTests.eq;
import static org.lumen.dsuinstall.DsuTests.plan;
import static org.lumen.dsuinstall.DsuTests.refused;
import static org.lumen.dsuinstall.DsuTests.t;

/**
 * The Z9X after a stock A/B update (gsi-stock analysis): the update wrote only the running slot, the other
 * slot keeps the older stock build's static set (boot, dtbo, mboot, tvconfig, tvservice, bootdata) while super holds
 * only the new build. Fixtures shaped like the real images: boot with a v2 header, a plain kernel holding the real
 * 6.15.x banner and an AVB footer with the build fingerprint property; dtbo with a DT table and its footer; MBoot with
 * its androidboot.bootloader string; tvconfig, tvservice and bootdata as ext4 (mke2fs -d) with the files whose sha256
 * names the build. The table rows are the real ones (fingerprints, MBoot ids); only the sha256 of the three ext4 files
 * are those of the fixtures' own files (the real XGIMI files are never committed). Every case name starts "z9x: slot
 * set" (tools/devices/test/dsu_slotset_mutate.py runs exactly these).
 */
final class SlotSetTests {
    private SlotSetTests() {}

    static final String BANNER = "Linux version 5.15.167-android14-11-g6af14f615a75-dirty (build-user@build-host) (Android (10087095, +pgo, +bolt, "
            + "+lto, -mlgo, based on r487747c) clang version 17.0.2, LLD 17.0.2) #1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025";
    /** version -> build stamp of the fingerprint, MBoot id (the real values of the official images) */
    static final Map<String, String[]> BUILDS = new LinkedHashMap<>();
    static {
        BUILDS.put("6.15.19", new String[] {"10140135", "01.01.251014"});
        BUILDS.put("6.15.58", new String[] {"02091218", "01.01.260209"});
        BUILDS.put("6.15.62", new String[] {"03251550", "01.01.260325"});
    }
    static final String[] SET = {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata"};
    static final String MAPPING = "config/dtbo_mapping.ini", DIRECTFB = "glibc/directfb/libdirectfb-1.4.so.0.2.0";
    static final int PART = 1 << 20, EXT4 = 2 << 20;

    static String fp(String v) { return Revisions.Z9X_FP + BUILDS.get(v)[0] + Revisions.Z9X_FP_END; }

    static byte[] mappingOf(String v) { return ("[dtbo]\nindex_of_" + v + " = 1\n").getBytes(StandardCharsets.US_ASCII); }

    static byte[] directfbOf(String v) { return ("directfb built for " + v + "\n").getBytes(StandardCharsets.US_ASCII); }

    /** the real table with the three ext4 marks of every Z9X row replaced by the sha256 of the fixtures' files */
    static List<Revisions.Row> rows() {
        List<Revisions.Row> out = new ArrayList<>();
        for (Revisions.Row r : Revisions.TABLE) {
            if (r.marks.isEmpty()) { out.add(r); continue; }
            Map<String, String> m = new LinkedHashMap<>(r.marks);
            String map = Bin.hex(Bin.sha256(mappingOf(r.version)));
            m.put("tvconfig", map);
            m.put("bootdata", map);
            m.put("tvservice", Bin.hex(Bin.sha256(directfbOf(r.version))));
            List<String> kv = new ArrayList<>();
            for (Map.Entry<String, String> e : m.entrySet()) { kv.add(e.getKey()); kv.add(e.getValue()); }
            out.add(Revisions.row(r.profile, r.model, r.label, r.version, r.verdict, r.product, r.blobsSet, r.note, r.chain, kv.toArray(new String[0])));
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------ images

    static byte[] be64(long v) { byte[] b = new byte[8]; for (int i = 0; i < 8; i++) b[i] = (byte) (v >>> (56 - 8 * i)); return b; }

    /** a vbmeta struct (no signature) whose aux block holds one property descriptor per key, value pair */
    static byte[] vbmeta(String... kv) throws Exception {
        ByteArrayOutputStream d = new ByteArrayOutputStream();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            byte[] k = kv[i].getBytes(StandardCharsets.UTF_8), v = kv[i + 1].getBytes(StandardCharsets.UTF_8);
            int body = 16 + k.length + 1 + v.length + 1, nbf = (body + 7) / 8 * 8;
            d.write(be64(0)); d.write(be64(nbf)); d.write(be64(k.length)); d.write(be64(v.length));
            d.write(k); d.write(0); d.write(v); d.write(0);
            d.write(new byte[nbf - body]);
        }
        byte[] desc = d.toByteArray();
        int aux = (desc.length + 63) / 64 * 64;
        byte[] b = new byte[Avb.HEADER_SIZE + aux];
        b[0] = 'A'; b[1] = 'V'; b[2] = 'B'; b[3] = '0';
        Bin.put32be(b, 4, 1);
        System.arraycopy(be64(aux), 0, b, 20, 8);                // auxiliary_data_block_size
        System.arraycopy(be64(desc.length), 0, b, 104, 8);      // descriptors_size (offset 0 in aux)
        System.arraycopy(desc, 0, b, Avb.HEADER_SIZE, desc.length);
        return b;
    }

    /** content in a partition of size bytes with an AVB footer whose vbmeta carries the properties */
    static byte[] withFooter(byte[] content, int size, String... kv) throws Exception {
        byte[] img = Arrays.copyOf(content, size), vb = vbmeta(kv);
        int at = (content.length + 4095) / 4096 * 4096;
        System.arraycopy(vb, 0, img, at, vb.length);
        int f = size - Avb.FOOTER_SIZE;
        img[f] = 'A'; img[f + 1] = 'V'; img[f + 2] = 'B'; img[f + 3] = 'f';
        Bin.put32be(img, f + 4, 1);
        System.arraycopy(be64(content.length), 0, img, f + 12, 8);
        System.arraycopy(be64(at), 0, img, f + 20, 8);
        System.arraycopy(be64(vb.length), 0, img, f + 28, 8);
        return img;
    }

    // ------------------------------------------------------------------------------------------------ kernels

    /** the config of the fixture kernels (the module lines of the real Z9X config) */
    static final String CONFIG = "CONFIG_MODVERSIONS=y\nCONFIG_MODULE_SIG=y\n# CONFIG_MODULE_SIG_FORCE is not set\nCONFIG_MODULE_SIG_PROTECT=y\n";
    /** the fixture's exported symbols: STD_SYMS in __ksymtab ("k_0000".."k_0499"), the rest in __ksymtab_gpl ("a_0000"..) */
    static final int SYMS = 1200, STD_SYMS = 500, TABLE_AT = 64 * 1024;
    /**
     * The real banners of the beta5 refusal (2026-11-13, read on the user's unit): boot_a holds the factory build of
     * 2025-10-21, boot_b the 6.15.58 OTA. They differ only in the time zone name of the build stamp.
     */
    static final String USER_BANNER_A = "Linux version 5.15.167-android14-11-g6af14f615a75-dirty (build-user@build-host) (Android (10087095, +pgo, +bolt, "
            + "+lto, -mlgo, based on r487747c) clang version 17.0.2 (https://android.googlesource.com/toolchain/llvm-project "
            + "d9f89f4d16663d5012e5c09495f3b30ece3d2362), LLD 17.0.2) #1 SMP PREEMPT Wed Aug 20 13:52:29 CST 2025",
            USER_BANNER_B = USER_BANNER_A.replace(" CST 2025", " HKT 2025");
    static final String FACTORY_STAMP = "#1 SMP PREEMPT Wed Aug 20 13:52:29 CST 2025";

    static long crcOf(int j) { return (0x9e3779b9L * (j + 1)) & 0xffffffffL; }

    /** what a fixture kernel looks like: banner, config (null = none), the symbol table and its CRCs */
    static final class Kern {
        String banner = BANNER, config = CONFIG;
        int syms = SYMS, std = STD_SYMS, bump = -1, gap = 0;
        boolean table = true;

        Kern banner(String b) { banner = b; return this; }
        Kern config(String c) { config = c; return this; }
        /** the CRC of symbol j differs */
        Kern bump(int j) { bump = j; return this; }
        Kern syms(int n) { syms = n; return this; }
        /** std of the symbols in __ksymtab, the rest in __ksymtab_gpl */
        Kern std(int n) { std = n; return this; }
        /** bytes between the CRCs and the names (no such kernel: the table cannot be trusted) */
        Kern gap(int n) { gap = n; return this; }
        Kern noTable() { table = false; return this; }
    }

    static Kern kern() { return new Kern(); }

    static byte[] gzip(String text) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream z = new java.util.zip.GZIPOutputStream(b)) { z.write(text.getBytes(StandardCharsets.US_ASCII)); }
        return b.toByteArray();
    }

    /**
     * A plain arm64 kernel Image in the 5.15 layout {@link Kernel} reads, random bytes around: a decoy "Linux version "
     * (no digit), the banner, the gzip config between IKCFG_ST and IKCFG_ED, __ksymtab + __ksymtab_gpl (three
     * self-relative offsets per entry, each list sorted by name), __kcrctab + __kcrctab_gpl, then the names.
     */
    static byte[] kernelImage(Kern k, Scenario s) throws Exception {
        byte[] img = s.random(160 * 1024);
        byte[] decoy = "Linux version \n".getBytes(StandardCharsets.US_ASCII), ban = (k.banner + "\n\0").getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(decoy, 0, img, 1000, decoy.length);
        System.arraycopy(ban, 0, img, 40000, ban.length);
        if (k.config != null) {
            ByteArrayOutputStream c = new ByteArrayOutputStream();
            c.write("IKCFG_ST".getBytes(StandardCharsets.US_ASCII));
            c.write(gzip(k.config));
            c.write("IKCFG_ED".getBytes(StandardCharsets.US_ASCII));
            System.arraycopy(c.toByteArray(), 0, img, 48000, c.size());
        }
        if (!k.table) return img;
        int n = k.syms, crcAt = TABLE_AT + 12 * n, str = crcAt + 4 * n + k.gap;
        for (int j = 0; j < n; j++) {
            String name = j < k.std ? String.format(java.util.Locale.ROOT, "k_%04d", j) : String.format(java.util.Locale.ROOT, "a_%04d", j - k.std);
            byte[] nb = name.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(nb, 0, img, str, nb.length);
            img[str + nb.length] = 0;
            int p = TABLE_AT + 12 * j;
            Bin.put32le(img, p, 0x1000 - p);
            Bin.put32le(img, p + 4, str - (p + 4));
            // the empty namespace: the NUL after the name, or offset 0 as an export from assembly writes it (every 50th)
            Bin.put32le(img, p + 8, j % 50 == 7 ? 0 : str + nb.length - (p + 8));
            Bin.put32le(img, crcAt + 4 * j, j == k.bump ? crcOf(j) ^ 1 : crcOf(j));
            str += nb.length + 1;
        }
        return img;
    }

    /** boot image header v2, page 2048, a plain kernel with a decoy "Linux version " (no digit) and the banner */
    static byte[] boot(String fp, String banner, Scenario s) throws Exception {
        return boot(fp, kern().banner(banner), s);
    }

    static byte[] boot(String fp, Kern k, Scenario s) throws Exception {
        byte[] kernel = kernelImage(k, s);
        byte[] c = new byte[2048 + kernel.length];
        System.arraycopy("ANDROID!".getBytes(StandardCharsets.US_ASCII), 0, c, 0, 8);
        Bin.put32le(c, 8, kernel.length);
        Bin.put32le(c, 36, 2048);
        Bin.put32le(c, 40, 2);
        System.arraycopy(kernel, 0, c, 2048, kernel.length);
        return withFooter(c, PART, "com.android.build.boot.os_version", "14", "com.android.build.boot.fingerprint", fp);
    }

    static byte[] dtbo(String fp, Scenario s) throws Exception {
        byte[] c = s.random(200 * 1024);
        c[0] = (byte) 0xd7; c[1] = (byte) 0xb7; c[2] = (byte) 0xab; c[3] = 0x1e;
        return withFooter(c, PART, "com.android.build.dtbo.fingerprint", fp);
    }

    static byte[] mboot(String id, Scenario s) {
        byte[] c = s.random(PART);
        byte[] u = ("U-Boot2019.04-g656d6b1d-dirty\0androidboot.bootloader=" + id + "\0").getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(u, 0, c, 300000, u.length);
        return c;
    }

    static final Map<String, byte[]> EXT4_CACHE = new LinkedHashMap<>();

    static byte[] ext4(String rel, byte[] content) throws Exception {
        String key = rel + ":" + Bin.hex(Bin.sha256(content));
        byte[] img = EXT4_CACHE.get(key);
        if (img != null) return img;
        File dir = DsuTests.dir("ext4src");
        File f = new File(dir, rel);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), content);
        Files.write(new File(dir, "other.txt").toPath(), "x".getBytes(StandardCharsets.US_ASCII));
        img = Mkfs.image(dir, EXT4, "-t", "ext4", "-b", "4096", "-O", "^has_journal", "-I", "256");
        EXT4_CACHE.put(key, img);
        return img;
    }

    /** slot (suffix) holds the static set of stock version v; per-part overrides: part -> another version */
    static void set(Scenario s, String slot, String v, Map<String, String> other, String banner) throws Exception {
        for (String n : SET) {
            String w = other != null && other.containsKey(n) ? other.get(n) : v;
            byte[] img;
            switch (n) {
                case "boot": img = boot(fp(w), banner, s); break;
                case "dtbo": img = dtbo(fp(w), s); break;
                case "mboot": img = mboot(BUILDS.get(w)[1], s); break;
                case "tvservice": img = ext4(DIRECTFB, directfbOf(w)); break;
                default: img = ext4(MAPPING, mappingOf(w)); break;
            }
            s.put(s.d.byName(n + slot), img);
        }
    }

    static Map<String, String> parts(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    /** bytes no reader of the marks understands: a squashfs magic and random bytes */
    static byte[] squash(Scenario s, int n) {
        byte[] b = s.random(n);
        b[0] = 'h'; b[1] = 's'; b[2] = 'q'; b[3] = 's';
        return b;
    }

    static String sha(byte[] b, int n) { return Bin.hex(Bin.sha256(b, 0, n)); }

    interface Body { void run() throws Exception; }

    /** runs body with these KnownParts rows instead of the real table */
    static void known(Body body, KnownParts.Row... rows) throws Exception {
        List<KnownParts.Row> keep = KnownParts.rows;
        KnownParts.rows = Arrays.asList(rows);
        try {
            body.run();
        } finally {
            KnownParts.rows = keep;
        }
    }

    static KnownParts.Row known(String model, String part, long bytes, String sha, String version) {
        return KnownParts.row("z9x", model, part, bytes, sha, version, "test");
    }

    /** the PART lines of report.txt by partition name */
    static Map<String, String> partLines(Scenario s) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        for (String l : new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8).split("\n")) {
            String[] f = l.split("\t", 3);
            if (f.length == 3 && f[0].equals("PART")) out.put(f[1], l);
        }
        return out;
    }

    /** every compared partition of both slots has its PART line with the real size, sha256 and first 4 KiB */
    static void reportComplete(Scenario s) throws Exception {
        Map<String, String> lines = partLines(s);
        List<String> names = FwSet.of(FwModel.Z9X, null).compared();
        eq(lines.size(), names.size() * 2, "PART lines " + lines.keySet());
        for (String n : names)
            for (String sl : new String[] {"_a", "_b"}) {
                String l = lines.get(n + sl);
                check(l != null, "PART line of " + n + sl);
                byte[] img = Files.readAllBytes(s.d.f(s.d.byName(n + sl)).toPath());
                check(l.contains("\tbytes=" + img.length + " "), n + sl + " size");
                check(l.contains(" sha256=" + Bin.hex(Bin.sha256(img)) + " "), n + sl + " sha256");
                check(l.endsWith("\thead=" + Bin.hex(Arrays.copyOf(img, Math.min(4096, img.length)))), n + sl + " first 4 KiB");
                check(l.contains(" format=") && l.contains(" version=") && l.contains(" via="), n + sl + " format, build, how");
            }
        check(!s.d.prop("sys.lumen.dsu.msg").startsWith("PART"), "the screen message is no PART line");
    }

    /** the plain fake Z9X on stock 6.15.58 in slot a; slot a holds the 6.15.58 set, slot b the given one */
    static Scenario z9x(String n, String slotB, Map<String, String> other, String bannerB) throws Exception {
        Scenario s = Z9xTests.z9xAt(n, "6.15.58");
        set(s, "_a", "6.15.58", null, BANNER);
        set(s, "_b", slotB, other, bannerB);
        return s;
    }

    /** sha256 of the whole super file, streamed (a real head makes it 4.6 GB, sparse) */
    static String superSha(Scenario s) throws Exception {
        try (Blk b = new Blk.Raf(s.d.f(s.d.byName("super")).getPath(), false, 0)) { return Bin.sha256Of(b, b.size()); }
    }

    /**
     * Not taken by the slot-set rule (2026-11-15: no refusal any more): the check names the reason in its slots
     * line, slot b keeps nothing of its own, the whole differing set is copied from the running slot after the user's
     * consent; a wrong plan id writes nothing.
     */
    static void refusedSet(Scenario s, String why) throws Exception {
        Map<String, String> before = s.snapshot();
        String sup = superSha(s);
        Engine.Plan p = plan(s);
        check(p.ok() && p.id != null, "check " + DsuTests.failing(p));
        check(p.otherStock == null && p.kept.isEmpty(), "nothing kept as slot b's own: " + p.otherStock + " " + p.kept);
        String line = null;
        for (Engine.Check c : p.checks) if (c.id.equals("slots")) line = c.text;
        check(line != null && line.contains("copied from the running slot") && line.contains(why), "slots line '" + line + "' lacks '" + why + "'");
        for (Engine.Check c : p.checks) check(!c.id.equals("slotset"), "a slot-set line: " + c);
        for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata"})
            check(p.copy.contains(n) == !p.same.contains(n), n + " copied when it differs: " + p.copy);
        eq(RootMain.run(s.d, "install", "0000000000000000000000000000000000000000000000000000000000000000", QUIET) == 0, false, "a wrong plan id refused");
        eq(s.snapshot(), before, "nothing written");
        eq(superSha(s), sup, "super unchanged");
    }

    // ------------------------------------------------------------------------------------------------ cases

    static void all() {
        Revisions.rows = rows();
        try {
            cases();
        } finally {
            Revisions.rows = Revisions.TABLE;
        }
    }

    static void cases() {
        t("z9x: slot set: the real table names 6.15.19, 6.15.58 and 6.15.62 by their marks, one boot chain", () -> {
            for (String v : BUILDS.keySet()) {
                Revisions.Row r = Revisions.lookup("z9x", "G0082", v);
                eq(r.version, v, "row " + v);
                eq(r.chain, Revisions.Z9X_CHAIN, "chain " + v);
                eq(Revisions.versionOf("z9x", "G0082", "boot", fp(v)), v, "boot " + v);
                eq(Revisions.versionOf("z9x", "G0082", "mboot", BUILDS.get(v)[1]), v, "mboot " + v);
            }
            eq(Revisions.versionOf("z9x", "G0082", "boot", Revisions.Z9X_FP + "99999999" + Revisions.Z9X_FP_END), null, "unknown build");
            eq(Revisions.versionOf("z9x", "G0082", "boot", "01.01.251014"), null, "an MBoot id is no boot mark");
            eq(Revisions.versionOf("z9x", "G0082", "mboot", fp("6.15.19")), null, "a fingerprint is no MBoot mark");
            eq(Revisions.versionOf("z9x", "G0130", "boot", fp("6.15.58")), null, "another model");
            eq(Revisions.versionOf("hb", "G0130", "boot", fp("6.15.58")), null, "the HB has no marks");
            Revisions.Row any = Revisions.lookup("z9x", "G0082", "6.15.70");
            check(any.chain == null && any.marks.isEmpty(), "the ANY row has no chain");
            eq(Profile.Z9X.vendorPaired.toString(), "[xgimiconfig]", "only xgimiconfig follows the vendor");
            check(Profile.HB.marks.isEmpty() && Profile.X50.marks.isEmpty() && Profile.X50MAX.marks.isEmpty(), "other models keep the old rule");
        });
        t("z9x: slot set: AVB property descriptors and the kernel banner read from real-shaped images", () -> {
            Scenario s = z9x("z9xssread", "6.15.19", null, BANNER);
            eq(SlotSet.read(s.d, Profile.Z9X.marks.get(0), "_b"), fp("6.15.19"), "boot fingerprint");
            eq(SlotSet.read(s.d, Profile.Z9X.marks.get(2), "_b"), "01.01.251014", "mboot id");
            try (Blk b = s.d.open(s.d.byName("boot_b"), false)) { eq(Kernel.of(b).banner, BANNER, "banner after the decoy"); }
            try (Blk b = s.d.open(s.d.byName("mboot_b"), false)) { eq(Kernel.of(b), null, "no boot image"); }
        });
        t("z9x: slot set: both slots the same stock build: as before, no slot-set line, the plan id has no slot_set", () -> {
            Scenario s = z9x("z9xsssame", "6.15.58", null, BANNER);
            for (String n : SET) s.put(s.d.byName(n + "_b"), Files.readAllBytes(s.d.f(s.d.byName(n + "_a")).toPath()));
            Engine.Plan p = plan(s);
            check(p.ok(), "check " + p.checks);
            check(p.otherStock == null && p.kept.isEmpty(), "no other build");
            for (Engine.Check c : p.checks) check(!c.id.equals("slotset"), "no slot-set line");
            eq(p.copy.toString(), "[optee, owl, satf, vbmeta_system, xgimiconfig]", "the differing XGIMI set (vbmeta_system too, as XGIMI's update)");
        });
        t("z9x: slot set: slot b holds the older stock 6.15.19 set: accepted, only xgimiconfig copied, the boot chain never written", () -> {
            Scenario s = z9x("z9xss19", "6.15.19", null, BANNER);
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            eq(p.id, id, "plan id stable");
            eq(p.otherStock, "6.15.19", "slot b's build");
            eq(p.copy.toString(), "[xgimiconfig]", "copied (the vendor's config)");
            eq(p.kept.toString(), "[optee, owl, satf, vbmeta_system]", "kept as slot b's own");
            String line = null;
            for (Engine.Check c : p.checks) if (c.id.equals("slotset")) line = c.level + " " + c.text;
            check(line != null && line.startsWith(Engine.OK + " ") && line.contains("holds stock 6.15.19") && line.contains("running stock is 6.15.58"), "line " + line);
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "dry", id, QUIET), 0, "dry rc");
            eq(s.snapshot(), before, "the dry run wrote");
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
            Map<String, String> after = s.snapshot();
            List<String> written = Arrays.asList("xgimiconfig_b", "vbmeta_b", "vbmeta_a", "misc");
            for (String k : before.keySet()) {
                boolean changed = !before.get(k).equals(after.get(k));
                check(changed == written.contains(k), k + (changed ? " changed" : " did not change"));
            }
            eq(after.get("xgimiconfig_b"), before.get("xgimiconfig_a"), "xgimiconfig_b = the running one");
            for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata", "optee", "owl", "satf"})
                eq(after.get(n + "_b"), before.get(n + "_b"), n + "_b kept");
            String log = String.join("\n", s.d.log);
            check(!log.contains("copy optee") && !log.contains("copy owl") && !log.contains("copy satf"), "no boot-chain copy");
            eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
        });
        t("z9x: slot set: slot b holds the older 6.15.19 set and its own older first stage: the first stage stays with that chain (kept, never "
                + "written, no post-install check), only xgimiconfig copied", () -> {
            Scenario s = z9x("z9xss19fs", "6.15.19", null, BANNER);
            byte[] older = s.random(s.firstStage.length);
            older[0] = 2;
            s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(older));
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            eq(p.otherStock, "6.15.19", "slot b's build");
            eq(p.copy.toString(), "[xgimiconfig]", "copied");
            eq(p.kept.toString(), "[optee, owl, satf, vbmeta_system, rom_emmc_boot]", "kept as slot b's own, its first stage too");
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
            eq(s.snapshot().get("rom_emmc_boot_b"), before.get("rom_emmc_boot_b"), "slot b's first stage kept");
            check(s.d.events.stream().noneMatch(e -> e.contains("rom_emmc_boot") || e.startsWith("sys ")), "a boot area touched: " + s.d.events);
        });
        t("z9x: slot set: the 6.15.19 set in an unbootable slot b with its older first stage: the chain is copied, so its first stage must be: "
                + "refused with a stand-in post-install step (nothing written), copied after the chain with the real one (LF_POSTINST mt5877)", () -> {
            Scenario s = z9x("z9xssunbfs", "6.15.19", null, BANNER);
            s.d.edit(st -> { st.slots[1].tries = 0; st.slots[1].successful = 0; st.raw = Misc.encode(st); return st; });
            byte[] older = s.random(s.firstStage.length);
            older[0] = 2;
            s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(older));
            boolean real = s.realWriter("mt5877");
            Engine.Plan p = plan(s);
            eq(p.otherStock, null, "no other build kept");
            if (!real) {
                check(!p.ok() && DsuTests.failing(p).contains("not one whose code was read"), DsuTests.failing(p));
                check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("sys ")), "written: " + s.d.events);
                System.out.println("     (the copy itself skipped: no LF_POSTINST mt5877)");
                return;
            }
            check(p.ok(), "check " + DsuTests.failing(p));
            eq(p.copy.get(p.copy.size() - 1), "rom_emmc_boot", "the first stage copied last: " + p.copy);
            check(p.copy.contains("mboot") && p.copy.contains("boot"), "the chain copied: " + p.copy);
            String id = checkOk(s);   // the check as the app runs it, with the user's consent to this plan
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
            byte[] b = Files.readAllBytes(s.d.f(s.d.byName("rom_emmc_boot_b")).toPath());
            check(Arrays.equals(Arrays.copyOf(b, s.firstStage.length), s.firstStage), "area b holds the running vendor's file");
        });
        t("z9x: slot set: slot b holds the newer stock 6.15.62 set (the same chain): accepted", () -> {
            Scenario s = z9x("z9xss62", "6.15.62", null, BANNER);
            Engine.Plan p = plan(s);
            check(p.ok(), "check " + p.checks);
            eq(p.otherStock, "6.15.62", "build");
        });
        t("z9x: slot set: the 6.15.19 set in a slot b the boot record marks unbootable (a cut copy or update): copied from the running slot, never kept", () -> {
            Scenario s = z9x("z9xssunb", "6.15.19", null, BANNER);
            s.d.edit(st -> { st.slots[1].tries = 0; st.slots[1].successful = 0; st.raw = Misc.encode(st); return st; });
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            eq(p.otherStock, null, "no other build kept");
            check(p.kept.isEmpty(), "nothing kept: " + p.kept);
            for (String n : new String[] {"boot", "dtbo", "mboot", "optee", "xgimiconfig"}) check(p.copy.contains(n), n + " copied: " + p.copy);
            for (Engine.Check c : p.checks) check(!c.id.equals("slotset"), "no slot-set line: " + c.text);
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
            Map<String, String> after = s.snapshot();
            for (String n : new String[] {"boot", "dtbo", "mboot", "optee", "xgimiconfig"}) {
                eq(after.get(n + "_b"), before.get(n + "_a"), n + "_b = the running one");
                eq(after.get(n + "_a"), before.get(n + "_a"), n + "_a untouched");
            }
        });
        t("z9x: slot set: the same build in another packaging (bytes differ, marks equal): copied, never kept (a cut copy reads the same)", () -> {
            Scenario s = z9x("z9xsspack", "6.15.58", null, BANNER);
            set(s, "_b", "6.15.58", null, BANNER);        // other random bytes around the same marks
            Engine.Plan p = plan(s);
            check(p.ok(), "check " + p.checks);
            eq(p.otherStock, null, "no other build");
            for (String n : new String[] {"boot", "optee", "xgimiconfig"}) check(p.copy.contains(n), n + " copied: " + p.copy);
            check(p.kept.isEmpty(), "nothing kept");
        });
        t("z9x: slot set: an unknown stock build in slot b: refused, nothing written", () -> {
            Scenario s = z9x("z9xssunk", "6.15.19", null, BANNER);
            s.put(s.d.byName("boot_b"), boot(Revisions.Z9X_FP + "07010101" + Revisions.Z9X_FP_END, BANNER, s));
            refusedSet(s, "boot_b is no stock build");
        });
        t("z9x: slot set: a boot without a fingerprint, an MBoot without its id, an unreadable ext4: refused", () -> {
            Scenario s = z9x("z9xssnofp", "6.15.19", null, BANNER);
            s.put(s.d.byName("boot_b"), withFooter(new byte[4096], PART, "com.android.build.boot.os_version", "14"));
            refusedSet(s, "unfinished: boot");   // a boot without its header reads like a cut copy (its first 4 KiB zero)
            s = z9x("z9xssnoid", "6.15.19", null, BANNER);
            s.put(s.d.byName("mboot_b"), s.random(PART));
            refusedSet(s, "mboot_b");
            s = z9x("z9xssnoext", "6.15.19", null, BANNER);
            s.put(s.d.byName("tvservice_b"), s.random(EXT4));
            refusedSet(s, "no ext4");
        });
        for (String part : SET)
            t("z9x: slot set: slot b mixes stock builds (" + part + " of 6.15.58 in a 6.15.19 set): refused, nothing written", () -> {
                Scenario s = z9x("z9xssmix" + part, "6.15.19", parts(part, "6.15.58"), BANNER);
                refusedSet(s, "mixes stock builds");
            });
        t("z9x: slot set: slot b's kernel is another build: refused", () -> {
            Scenario s = z9x("z9xsskern", "6.15.19", null, BANNER.replace("g6af14f615a75", "g0000000000aa"));
            refusedSet(s, "not the running kernel build");
        });
        kernelCases();
        t("z9x: slot set: slot b's boot holds no plain kernel banner (compressed kernel): refused", () -> {
            Scenario s = z9x("z9xssnoban", "6.15.19", null, BANNER.replace("Linux version ", "Linux versioX "));
            refusedSet(s, "is not the running kernel build");
        });
        t("z9x: slot set: a build of another boot chain in slot b: refused", () -> {
            List<Revisions.Row> rs = new ArrayList<>(rows());
            for (int i = 0; i < rs.size(); i++) {
                Revisions.Row r = rs.get(i);
                if (r.version.equals("6.15.19") && "z9x".equals(r.profile)) {
                    List<String> kv = new ArrayList<>();
                    for (Map.Entry<String, String> e : r.marks.entrySet()) { kv.add(e.getKey()); kv.add(e.getValue()); }
                    rs.set(i, Revisions.row(r.profile, r.model, r.label, r.version, r.verdict, r.product, r.blobsSet, r.note, "another chain",
                            kv.toArray(new String[0])));
                }
            }
            List<Revisions.Row> keep = Revisions.rows;
            Revisions.rows = rs;
            try {
                refusedSet(z9x("z9xsschain", "6.15.19", null, BANNER), "does not share the boot chain");
            } finally {
                Revisions.rows = keep;
            }
        });
        t("z9x: slot set: the running slot's marks do not name the running vendor's version: refused", () -> {
            Scenario s = z9x("z9xssrun", "6.15.19", null, BANNER);
            set(s, "_a", "6.15.62", null, BANNER);       // vendor says 6.15.58, its own set says 6.15.62
            refusedSet(s, "of the running stock is stock 6.15.62");
            s = z9x("z9xssrunmix", "6.15.19", null, BANNER);
            set(s, "_a", "6.15.58", parts("bootdata", "6.15.19"), BANNER);
            refusedSet(s, "bootdata_a of the running stock is stock 6.15.19");
        });
        t("z9x: slot set: the running stock of a version without a chain (DRY on an unknown version): refused", () -> {
            Scenario s = z9x("z9xssnochain", "6.15.19", null, BANNER);
            s.d.props.put("ro.vendor.build.version.incremental", "v6.15.70");
            refused(s, "revision", null);   // the ANY row refuses first, as before
        });
        t("z9x: slot set: by-name nodes are 0 bytes long to Java (as on Android): the ext4 marks read through the device's size", () -> {
            Scenario s = z9x("z9xssblk", "6.15.19", null, BANNER);
            try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(s.d.file(s.d.byName("tvconfig_b")), "r")) {
                eq(r.length(), 0L, "the fake hands out a by-name node like Android does");
            }
            eq(SlotSet.read(s.d, Profile.Z9X.marks.get(3), "_b"), Bin.hex(Bin.sha256(mappingOf("6.15.19"))), "tvconfig_b");
            eq(SlotSet.read(s.d, Profile.Z9X.marks.get(4), "_a"), Bin.hex(Bin.sha256(directfbOf("6.15.58"))), "tvservice_a");
            eq(SlotSet.read(s.d, Profile.Z9X.marks.get(5), "_b"), Bin.hex(Bin.sha256(mappingOf("6.15.19"))), "bootdata_b");
        });
        t("z9x: slot set: a partition its reader cannot read is named by its known whole sha256: accepted", () -> {
            Scenario s = z9x("z9xsshash", "6.15.19", null, BANNER);
            byte[] odd = squash(s, EXT4);
            s.put(s.d.byName("tvconfig_b"), odd);
            known(() -> {
                Engine.Plan p = plan(s);
                check(p.ok(), "check " + p.checks);
                eq(p.otherStock, "6.15.19", "build");
                SlotPart x = p.parts.get("tvconfig_b");
                eq(x.version, "6.15.19", "tvconfig_b by its sha256");
                check(x.via.startsWith("sha256 of the whole partition (test)"), "via " + x.via);
                eq(x.format, "squashfs", "format");
            }, known("G0082", "tvconfig", odd.length, sha(odd, odd.length), "6.15.19"));
        });
        t("z9x: slot set: an image shorter than its partition (the OTA's MBoot) is named by the sha256 of its first bytes: accepted", () -> {
            Scenario s = z9x("z9xssprefix", "6.15.19", null, BANNER);
            byte[] odd = squash(s, EXT4);
            s.put(s.d.byName("tvservice_b"), odd);
            int img = EXT4 / 2 + 4096 * 3 + 512;
            known(() -> {
                Engine.Plan p = plan(s);
                check(p.ok(), "check " + p.checks);
                SlotPart x = p.parts.get("tvservice_b");
                eq(x.version, "6.15.19", "tvservice_b by the sha256 of its first bytes");
                check(x.via.startsWith("sha256 of its first " + img + " bytes"), "via " + x.via);
            }, known("G0082", "tvservice", 4096, sha(odd, 4095), "6.15.62"), known("G0082", "tvservice", img, sha(odd, img), "6.15.19"));
        });
        t("z9x: slot set: the running slot named by its known sha256 when its reader cannot: accepted", () -> {
            Scenario s = z9x("z9xsshashrun", "6.15.19", null, BANNER);
            byte[] odd = squash(s, EXT4);
            s.put(s.d.byName("bootdata_a"), odd);
            known(() -> {
                Engine.Plan p = plan(s);
                check(p.ok(), "check " + p.checks);
                eq(p.parts.get("bootdata_a").version, "6.15.58", "running bootdata");
            }, known("G0082", "bootdata", odd.length, sha(odd, odd.length), "6.15.58"));
        });
        t("z9x: slot set: slot b holds a factory build known only by its whole sha256 and a dated name: accepted, nothing of the set written", () -> {
            Scenario s = z9x("z9xssfact", "6.15.19", null, BANNER);
            List<KnownParts.Row> rs = new ArrayList<>();
            for (String n : SET) {
                byte[] img = n.equals("boot") ? boot(Revisions.Z9X_FP + "10210640" + Revisions.Z9X_FP_END, BANNER, s)
                        : n.equals("dtbo") ? dtbo(Revisions.Z9X_FP + "10210640" + Revisions.Z9X_FP_END, s)
                        : n.equals("mboot") ? mboot("01.01.251021", s)
                        : n.equals("tvservice") ? ext4(DIRECTFB, directfbOf("2025-10-21")) : ext4(MAPPING, mappingOf("2025-10-21"));
                s.put(s.d.byName(n + "_b"), img);
                rs.add(known("G0082", n, img.length, sha(img, img.length), Revisions.Z9X_FACTORY_251021));
            }
            known(() -> {
                Engine.Plan p = plan(s);
                check(p.ok(), "check " + p.checks);
                eq(p.otherStock, Revisions.Z9X_FACTORY_251021, "slot b's build by its name");
                eq(p.copy.toString(), "[xgimiconfig]", "copied (the vendor's config)");
                for (String n : SET) check(p.parts.get(n + "_b").via.startsWith("sha256 of the whole partition"), n + "_b by its sha256");
            }, rs.toArray(new KnownParts.Row[0]));
            known(() -> refusedSet(s, "boot_b is no stock build of the G0082 known here (its mark "), rs.subList(1, rs.size()).toArray(new KnownParts.Row[0]));
        });
        t("z9x: slot set: unreadable and in no table (or a row of another model, too long, another sha256): refused in plain words, nothing written", () -> {
            Scenario s = z9x("z9xsshashno", "6.15.19", null, BANNER);
            byte[] odd = squash(s, EXT4);
            s.put(s.d.byName("tvconfig_b"), odd);
            String sh = sha(odd, odd.length);
            known(() -> refusedSet(s, "tvconfig_b is no stock build of the G0082 known here (its mark cannot be read: no ext4 filesystem, its sha256 "
                    + sh.substring(0, 16) + " is in no table of known images)"),
                    known("G0130", "tvconfig", odd.length, sh, "6.15.19"), known("G0082", "tvconfig", odd.length + 4096L, sh, "6.15.19"),
                    known("G0082", "bootdata", odd.length, sh, "6.15.19"), known("G0082", "tvconfig", odd.length, sha(odd, odd.length - 1), "6.15.19"));
            Scenario r = z9x("z9xsshashnorun", "6.15.19", null, BANNER);
            r.put(r.d.byName("tvservice_a"), squash(r, EXT4));
            known(() -> refusedSet(r, "what tvservice_a of the running stock is cannot be told: its mark cannot be read: no ext4 filesystem"));
        });
        t("z9x: slot set: the report has a PART line per compared partition and slot (size, sha256, first 4 KiB, format, build)", () -> {
            Scenario s = z9x("z9xssrep", "6.15.19", null, BANNER);
            eq(RootMain.run(s.d, "check", null, QUIET), 0, "check rc");
            reportComplete(s);
            Map<String, String> l = partLines(s);
            check(l.get("boot_a").contains(" format=android boot image v2 + AVB footer version=6.15.58 via=mark " + fp("6.15.58")), "boot_a " + l.get("boot_a").substring(0, 300));
            check(l.get("dtbo_b").contains(" format=dtbo table + AVB footer version=6.15.19 via=mark "), "dtbo_b");
            check(l.get("mboot_b").contains(" format=raw (starts ") && l.get("mboot_b").contains(" version=6.15.19 via=mark 01.01.251014"), "mboot_b");
            check(l.get("tvconfig_b").contains(" format=ext4 (4096-byte blocks, 512 blocks, incompat 0x"), "tvconfig_b " + l.get("tvconfig_b").substring(0, 300));
            check(l.get("tvservice_a").contains(" version=6.15.58 via=mark "), "tvservice_a");
            check(l.get("xgimiconfig_b").contains(" version=? via=its sha256 "), "xgimiconfig_b has no mark and no known sha256");
        });
        t("z9x: slot set: the report of a refusal has every PART line too, the unknown one says why", () -> {
            Scenario s = z9x("z9xssrepno", "6.15.19", null, BANNER);
            s.put(s.d.byName("tvconfig_b"), squash(s, EXT4));
            eq(RootMain.run(s.d, "check", null, QUIET), 0, "check rc (the set is copied)");
            reportComplete(s);
            String l = partLines(s).get("tvconfig_b");
            check(l.contains(" format=squashfs version=? via=its mark cannot be read: no ext4 filesystem, its sha256 "), "tvconfig_b " + l.substring(0, 300));
        });
        t("z9x: slot set: the format of a partition from its first 4 KiB and its AVB footer", () -> {
            byte[] h = new byte[4096], none = new byte[0], foot = new byte[64];
            foot[0] = 'A'; foot[1] = 'V'; foot[2] = 'B'; foot[3] = 'f';
            eq(SlotPart.format(h, none), "zeros (first 4096 bytes)", "zeros");
            Bin.put16le(h, 1024 + 0x38, Ext4.MAGIC);
            Bin.put32le(h, 1024 + 0x18, 2);
            Bin.put32le(h, 1024 + 0x04, 40960);
            Bin.put32le(h, 1024 + 0x60, 0x2c2);
            eq(SlotPart.format(h, foot), "ext4 (4096-byte blocks, 40960 blocks, incompat 0x2c2) + AVB footer", "ext4 with dm-verity");
            byte[] e = new byte[4096];
            Bin.put32le(e, 1024, 0xE0F5E1E2L);
            eq(SlotPart.format(e, none), "erofs", "erofs");
            byte[] f2 = new byte[4096];
            Bin.put32le(f2, 1024, 0xF2F52010L);
            eq(SlotPart.format(f2, none), "f2fs", "f2fs");
            byte[] sp = new byte[4096];
            Bin.put32le(sp, 0, 0xED26FF3AL);
            eq(SlotPart.format(sp, none), "android sparse image", "sparse");
            byte[] b = new byte[4096];
            System.arraycopy("ANDROID!".getBytes(StandardCharsets.US_ASCII), 0, b, 0, 8);
            Bin.put32le(b, 40, 4);
            eq(SlotPart.format(b, foot), "android boot image v4 + AVB footer", "boot v4");
            byte[] dt = new byte[4096];
            Bin.put32be(dt, 0, 0xd7b7ab1eL);
            eq(SlotPart.format(dt, none), "dtbo table", "dtbo");
            byte[] vb = new byte[4096];
            System.arraycopy("AVB0".getBytes(StandardCharsets.US_ASCII), 0, vb, 0, 4);
            eq(SlotPart.format(vb, none), "vbmeta", "vbmeta");
            byte[] raw = new byte[4096];
            raw[1] = 4;
            eq(SlotPart.format(raw, none), "raw (starts 0004000000000000)", "raw");
            eq(SlotPart.format(new byte[0], none), "zeros (first 0 bytes)", "empty");
        });
        t("z9x: slot set: the real table of known images: the six parts of 6.15.19, 6.15.58 and 6.15.62 from the official OTAs and two real units", () -> {
            eq(KnownParts.TABLE.size(), 37, "rows");
            for (KnownParts.Row r : KnownParts.TABLE) {
                check(r.sha256.matches("[0-9a-f]{64}") && r.bytes > 0, "row " + r);
                Revisions.Row rev = Revisions.lookup(r.profile, r.model, r.version);
                check(rev != null && r.version.equals(rev.version) && Revisions.Z9X_CHAIN.equals(rev.chain), "a known build of the chain " + r);
                check(Arrays.asList(SET).contains(r.part), "a part of the set " + r);
            }
            for (String v : BUILDS.keySet())
                for (String n : SET) {
                    int ota = 0;
                    for (KnownParts.Row r : KnownParts.TABLE) if (r.version.equals(v) && r.part.equals(n) && r.source.equals(KnownParts.OTA)) ota++;
                    eq(ota, 1, "the OTA row of " + n + " " + v);
                }
            Revisions.Row f = Revisions.lookup("z9x", "G0082", Revisions.Z9X_FACTORY_251021);
            eq(f.version, Revisions.Z9X_FACTORY_251021, "the factory build of 2025-10-21 is found by its name");
            check(f.verdict == RevisionVerdict.REFUSE && Revisions.Z9X_CHAIN.equals(f.chain), "never a running stock, the Z9X chain");
            eq(Revisions.lookup("z9x", "G0082", "2025-10-21").version, Revisions.ANY, "a date alone is no version");
            for (KnownParts.Row a : KnownParts.TABLE)
                for (KnownParts.Row b : KnownParts.TABLE)
                    check(a == b || !a.sha256.equals(b.sha256) || a.version.equals(b.version), "one sha256 names one build: " + a + " / " + b);
            for (String src : new String[] {KnownParts.DUMP_62, KnownParts.UNIT_58, KnownParts.UNIT_A251021}) {
                List<String> got = new ArrayList<>();
                for (KnownParts.Row r : KnownParts.TABLE) if (r.source.equals(src)) got.add(r.part);
                eq(got.toString(), Arrays.toString(SET), "the whole set of " + src);
            }
            eq(KnownParts.cuts("z9x", "G0082", "mboot", 10485760).toString(), "[7180288, 7188480]", "the OTA MBoot images are shorter than the partition");
            check(KnownParts.cuts("z9x", "G0082", "tvconfig", 167772160).isEmpty(), "tvconfig images fill the partition");
        });
        t("z9x: slot set: random bytes in a differing boot_b (the old fixture) refuse by the slot-set rule, never written", () -> {
            Scenario s = Z9xTests.z9x("z9xssrnd");
            s.put(s.d.byName("boot_b"), s.random(1 << 20));
            refusedSet(s, "boot");
        });
    }

    /** slot b holds the 6.15.19 set whose boot carries kernel k; stock 6.15.58 runs in slot a with the fixture kernel */
    static Scenario z9xKernel(String n, Kern k) throws Exception {
        Scenario s = z9x(n, "6.15.19", null, BANNER);
        s.put(s.d.byName("boot_b"), boot(fp("6.15.19"), k, s));
        return s;
    }

    static String slotsetLine(Engine.Plan p) {
        for (Engine.Check c : p.checks) if (c.id.equals("slotset")) return c.level + " " + c.text;
        return null;
    }

    /**
     * The kernel of slot t against the running one (Kernel): the same release, compiler, config and exported symbols
     * with their CRCs run the vendor's modules the same way, so another build stamp alone is accepted (the beta5
     * refusal: a factory kernel whose banner differed only after the visible part); every other difference refuses.
     */
    static void kernelCases() {
        t("z9x: slot set: kernel: the reader gives release, compiler, stamp, config and the symbol table of a 5.15 Image", () -> {
            Scenario s = z9x("z9xskread", "6.15.19", null, BANNER);
            byte[] img = kernelImage(kern(), s);
            Kernel k = Kernel.parse(img);
            eq(k.release, "5.15.167-android14-11-g6af14f615a75-dirty", "release");
            eq(k.compiler, "(build-user@build-host) (Android (10087095, +pgo, +bolt, +lto, -mlgo, based on r487747c) clang version 17.0.2, LLD 17.0.2)", "compiler");
            eq(k.stamp, "#1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025", "stamp");
            eq(k.config, Bin.hex(Bin.sha256(CONFIG.getBytes(StandardCharsets.US_ASCII))), "config sha256 of the text");
            eq(k.symbols, SYMS, "symbols");
            eq(k.why, "", "nothing missing");
            Kernel.Table t = Kernel.table(img);
            eq(t.start, TABLE_AT, "table start");
            eq(t.gpl, SYMS - STD_SYMS, "gpl symbols");
            java.security.MessageDigest md = Bin.sha256();
            for (int j = 0; j < SYMS; j++)
                md.update(String.format(java.util.Locale.ROOT, "%s %s  %08x\n", j < STD_SYMS ? "std" : "gpl",
                        j < STD_SYMS ? String.format(java.util.Locale.ROOT, "k_%04d", j) : String.format(java.util.Locale.ROOT, "a_%04d", j - STD_SYMS),
                        crcOf(j)).getBytes(StandardCharsets.US_ASCII));
            eq(k.abi, Bin.hex(md.digest()), "abi = sha256 of the lines 'std|gpl name namespace crc' (kabi.py prints the same)");
            eq(Kernel.parse(kernelImage(kern().banner(BANNER.replace(" #1 SMP", " #2 SMP")), s)).stamp, "#2 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025", "build number in the stamp");
        });
        t("z9x: slot set: kernel: bytes that look like an entry right before or after the table are not part of it", () -> {
            Scenario s = z9x("z9xskstray", "6.15.19", null, BANNER);
            byte[] good = kernelImage(kern(), s);
            String abi = Kernel.parse(good).abi;
            int names = TABLE_AT + 16 * SYMS, crcAt = TABLE_AT + 12 * SYMS;
            byte[] before = good.clone();
            Bin.put32le(before, TABLE_AT - 12 + 4, names - (TABLE_AT - 12 + 4));
            Bin.put32le(before, TABLE_AT - 12 + 8, names + 2 - (TABLE_AT - 12 + 8));
            Kernel.Table t = Kernel.table(before);
            eq(t.start, TABLE_AT, "start after the stray entry");
            eq(t.count, SYMS, "count");
            eq(t.digest, abi, "same table");
            byte[] after = good.clone();
            Bin.put32le(after, crcAt + 4, names - (crcAt + 4));          // the second CRC reads as a name offset
            t = Kernel.table(after);
            eq(t.count, SYMS, "count with a stray entry after the table");
            check(t.digest != null && !t.digest.equals(abi), "the changed CRC is in the table");
        });
        t("z9x: slot set: kernel: no table, CRCs apart from the names, three sorted lists, too few symbols: no module interface", () -> {
            Scenario s = z9x("z9xsknotab", "6.15.19", null, BANNER);
            Kernel k = Kernel.parse(kernelImage(kern().noTable(), s));
            check(k.abi == null && k.why.startsWith("no table of exported symbols"), "no table: " + k.why);
            k = Kernel.parse(kernelImage(kern().gap(8), s));
            check(k.abi == null && k.why.contains("do not sit between the table and the names"), "gap: " + k.why);
            byte[] three = kernelImage(kern(), s);
            int at = TABLE_AT + 16 * SYMS + 7 * 900;                        // the name of entry 900: a_0400 -> A_0400
            eq((char) three[at], 'a', "fixture name");
            three[at] = 'A';
            k = Kernel.parse(three);
            check(k.abi == null && k.why.contains("not two sorted lists"), "three lists: " + k.why);
            k = Kernel.parse(kernelImage(kern().syms(Kernel.MIN_SYMBOLS - 1).std(400), s));
            check(k.abi == null && k.why.startsWith("no table of exported symbols"), "too few: " + k.why);
            k = Kernel.parse(kernelImage(kern().config(null), s));
            check(k.config == null && k.abi != null && k.why.equals("no embedded config"), "no config: " + k.why);
        });
        t("z9x: slot set: kernel: the user's pair (the factory kernel says CST, the running 6.15.58 HKT, all else equal): accepted, nothing of the set written", () -> {
            Scenario s = z9x("z9xskuser", "6.15.19", null, USER_BANNER_A);
            set(s, "_a", "6.15.58", null, USER_BANNER_B);
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            eq(p.t, "_b", "target");
            eq(p.otherStock, "6.15.19", "slot b's build");
            String line = slotsetLine(p);
            check(line.startsWith(Engine.OK + " ") && line.contains("kernel 5.15.167-android14-11-g6af14f615a75-dirty #1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025")
                    && line.contains("(slot b: " + FACTORY_STAMP + ")") && line.contains("the same config, the same " + SYMS + " exported symbols and CRCs"), "line " + line);
            eq(p.kernels.get("boot_b").banner, USER_BANNER_A, "slot b's banner (the factory one)");
            eq(p.kernels.get("boot_a").banner, USER_BANNER_B, "the running banner");
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
            Map<String, String> after = s.snapshot();
            for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata", "optee", "owl", "satf"})
                for (String sl : new String[] {"_a", "_b"}) eq(after.get(n + sl), before.get(n + sl), n + sl + " untouched");
        });
        String stamped = BANNER.replace(" HKT 2025", " CST 2025");
        t("z9x: slot set: kernel: only the zone name may differ: another second, day, year or build number refuses", () -> {
            eq(Kernel.zoneless("#1 SMP PREEMPT Wed Aug 20 13:52:29 CST 2025"), Kernel.zoneless("#1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025"), "zone");
            refusedSet(z9xKernel("z9xsksec", kern().banner(BANNER.replace("13:52:29 HKT", "13:52:30 HKT"))), "it was built as #1 SMP PREEMPT Wed Aug 20 13:52:30 HKT 2025");
            refusedSet(z9xKernel("z9xskday", kern().banner(BANNER.replace("Wed Aug 20 13:52:29 HKT", "Tue Oct 21 06:40:12 CST"))), "it was built as #1 SMP PREEMPT Tue Oct 21");
            refusedSet(z9xKernel("z9xskyear", kern().banner(BANNER.replace("HKT 2025", "CST 2026"))), "it was built as");
            refusedSet(z9xKernel("z9xskbuild", kern().banner(BANNER.replace("#1 SMP", "#2 SMP"))), "it was built as #2 SMP");
            refusedSet(z9xKernel("z9xskpre", kern().banner(BANNER.replace("SMP PREEMPT Wed", "SMP Wed"))), "it was built as");
            refusedSet(z9xKernel("z9xsknozone", kern().banner(BANNER.replace(" HKT 2025", " 2025"))), "it was built as");
        });
        t("z9x: slot set: kernel: the zone name differs and one CRC differs (another module interface): refused, nothing written", () -> {
            refusedSet(z9xKernel("z9xskcrc", kern().banner(stamped).bump(777)), "its exported symbols and their CRCs differ");
            refusedSet(z9xKernel("z9xskcrc0", kern().bump(0)), "the vendor's modules would not load");
        });
        t("z9x: slot set: kernel: a symbol less, a symbol moved between the GPL and the plain list: refused", () -> {
            refusedSet(z9xKernel("z9xskless", kern().syms(SYMS - 1)), "its exported symbols and their CRCs differ (" + (SYMS - 1) + " symbols");
            refusedSet(z9xKernel("z9xskgpl", kern().std(STD_SYMS - 1)), "its exported symbols and their CRCs differ");
        });
        t("z9x: slot set: kernel: another config, a config in one kernel only: refused", () -> {
            refusedSet(z9xKernel("z9xskcfg", kern().banner(stamped).config(CONFIG + "CONFIG_MODULE_SIG_FORCE=y\n")), "it was built with another config");
            refusedSet(z9xKernel("z9xsknocfg", kern().config(null)), "it has no readable config, the running kernel has one (no embedded config)");
            Scenario s = z9xKernel("z9xsknocfga", kern());
            s.put(s.d.byName("boot_a"), boot(fp("6.15.58"), kern().config(null), s));
            refusedSet(s, "it has a config, the running kernel has none");
        });
        t("z9x: slot set: kernel: another compiler, another release: refused", () -> {
            refusedSet(z9xKernel("z9xskcc", kern().banner(BANNER.replace("clang version 17.0.2", "clang version 17.0.3"))), "it was built with (build-user@build-host)");
            refusedSet(z9xKernel("z9xskhost", kern().banner(BANNER.replace("build-user@build-host", "user@factory"))), "it was built with (user@factory)");
            refusedSet(z9xKernel("z9xskrel", kern().banner(BANNER.replace("-dirty ", " "))), "it is release 5.15.167-android14-11-g6af14f615a75, the running kernel is 5.15.167-android14-11-g6af14f615a75-dirty");
            refusedSet(z9xKernel("z9xskreal", kern().banner(USER_BANNER_A)), "it was built with");   // the full compiler line vs the fixture's short one
        });
        t("z9x: slot set: kernel: a module table in one kernel only: refused; in neither: the banner decides, the line says so", () -> {
            refusedSet(z9xKernel("z9xsknotabb", kern().noTable()), "its module table cannot be read, the running kernel's can (no table of exported symbols");
            Scenario s = z9xKernel("z9xsknotaba", kern());
            s.put(s.d.byName("boot_a"), boot(fp("6.15.58"), kern().noTable(), s));
            refusedSet(s, "the running kernel's module table cannot be read, its own can");
            Scenario n = z9xKernel("z9xsknotab2", kern().noTable().banner(stamped));
            n.put(n.d.byName("boot_a"), boot(fp("6.15.58"), kern().noTable(), n));
            Engine.Plan p = plan(n);
            check(p.ok(), "check " + p.checks);
            check(slotsetLine(p).contains("the same config, no module table in either kernel (no table of exported symbols"), slotsetLine(p));
        });
        t("z9x: slot set: kernel: the report has a KERNEL line per compared boot (release, stamp, config, table, banner)", () -> {
            Scenario s = z9xKernel("z9xskrep", kern().banner(stamped).bump(5));
            eq(RootMain.run(s.d, "check", null, QUIET), 0, "check rc (the set is copied)");
            String rep = new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8);
            Kernel run = Kernel.parse(kernelImage(kern(), s)), other = Kernel.parse(kernelImage(kern().banner(stamped).bump(5), s));
            check(rep.contains(run.reportLine("boot_a") + "\n"), "boot_a line " + rep);
            check(rep.contains(other.reportLine("boot_b") + "\n"), "boot_b line");
            check(other.reportLine("boot_b").startsWith("KERNEL\tboot_b\trelease=5.15.167-android14-11-g6af14f615a75-dirty stamp=" + FACTORY_STAMP
                    + " config=" + run.config + " abi=" + other.abi + " symbols=" + SYMS + "\tbanner=" + stamped), other.reportLine("boot_b"));
            check(!s.d.prop("sys.lumen.dsu.msg").startsWith("KERNEL"), "the screen message is no KERNEL line");
        });
        t("z9x: slot set: after an official update from a stick (6.15.62 runs in a, slot b keeps the 6.15.58 OTA set): accepted", () -> {
            Scenario s = Z9xTests.z9xAt("z9xssusb", "6.15.62");
            set(s, "_a", "6.15.62", null, BANNER);
            set(s, "_b", "6.15.58", null, BANNER);
            Engine.Plan p = plan(s);
            check(p.ok(), "check " + p.checks);
            eq(p.t, "_b", "target");
            eq(p.otherStock, "6.15.58", "slot b's build");
            check(slotsetLine(p).contains("holds stock 6.15.58, the running stock is 6.15.62"), slotsetLine(p));
        });
    }

    /**
     * Real partitions cut down by TrimPart (never committed: DIR/parts.txt, one line per partition: by-name name, file,
     * real size, real whole sha256, real mark sha256, the build): the engine reads each through a by-name node that
     * is 0 bytes long to Java (as on Android), the ext4 mark must name the build and the real whole sha256 must name
     * it in KnownParts (the hash reference). The first set is the unit of the beta4 refusal (2026-11-13).
     */
    static void realParts(File dir) {
        List<Revisions.Row> keep = Revisions.rows;
        Revisions.rows = Revisions.TABLE;
        try {
            t("z9x: slot set: the real partitions of the beta4 refusal and of two more units (trimmed): ext4 marks and known sha256 name their builds", () -> {
                List<String> lines = Files.readAllLines(new File(dir, "parts.txt").toPath(), StandardCharsets.UTF_8);
                File root = DsuTests.dir("realparts");
                File bn = new File(root, "dev/block/by-name");
                check(bn.mkdirs() || bn.isDirectory(), "by-name dir");
                int n = 0;
                for (String l : lines) {
                    if (l.isEmpty() || l.startsWith("#")) continue;
                    String[] f = l.trim().split("\\s+");
                    String name = f[0], part = name.substring(0, name.length() - 2), slot = name.substring(name.length() - 2);
                    long bytes = Long.parseLong(f[2]);
                    File img = new File(dir, f[1]);
                    eq(img.length(), bytes, name + " fixture keeps the real size");
                    File link = new File(bn, name);
                    Files.deleteIfExists(link.toPath());
                    Files.createSymbolicLink(link.toPath(), img.toPath());
                    FakeDevice d = new FakeDevice(root);
                    SlotPart sp = SlotPart.of(d, Profile.Z9X, "G0082", part, slot);
                    eq(sp.version, f[5], name + " named by " + sp.via);
                    eq(sp.via, "mark " + f[4], name + " by its real mark");
                    check(sp.format.startsWith("ext4 (4096-byte blocks"), name + " format " + sp.format);
                    KnownParts.Row r = KnownParts.find("z9x", "G0082", part, bytes, f[3], new java.util.HashMap<>());
                    check(r != null && r.version.equals(f[5]), name + ": the real whole sha256 names the same build " + r);
                    n++;
                }
                check(n >= 6, "at least the six partitions of the refused unit, got " + n);
            });
        } finally {
            Revisions.rows = keep;
        }
    }

    /** the facts of the official Z9X kernels (6.15.19, 6.15.58, 6.15.62 OTAs, the 6.15.58 and 6.15.62 units), read by kabi.py */
    static final String REAL_RELEASE = "5.15.167-android14-11-g6af14f615a75-dirty", REAL_STAMP = "#1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025",
            REAL_CONFIG = "f85b4516915dc924bd8ec9fcabb4f7dc808b5cc2efd6dc6744cf1c9ae31c75ea",
            REAL_ABI = "c7ebe1f0e7ad060057784c44ae621b7601827aeaa5ab05f6b756f9eabdc421ac";

    /** the boot image b with every "from" in its kernel replaced by "to" (the same length) */
    static byte[] patched(byte[] b, String from, String to) {
        byte[] out = b.clone(), f = from.getBytes(StandardCharsets.US_ASCII), t = to.getBytes(StandardCharsets.US_ASCII);
        int n = 0;
        for (int at = Kernel.indexOf(out, f, 0); at >= 0; at = Kernel.indexOf(out, f, at + 1)) { System.arraycopy(t, 0, out, at, t.length); n++; }
        check(n > 0, "nothing to patch: " + from);
        return out;
    }

    /**
     * Real boot images (never committed, on builder-llm in ~/z9xfac/kernels: boot_6.15.19.img, boot_6.15.58.img,
     * boot_6.15.62.img from the official OTAs, unit58_boot_a.img of a test unit; any *.img more is read and
     * reported): the reader gives the facts kabi.py read, the slot-set rule accepts every pair of official kernels and
     * a real kernel whose stamp alone was changed, and refuses it when one CRC changes.
     */
    static void realKernels(File dir) {
        List<Revisions.Row> keep = Revisions.rows;
        Revisions.rows = rows();
        try {
            t("z9x: slot set: real kernels: the official boot images and a test unit give one release, config and module interface", () -> {
                File[] fs = dir.listFiles((x, n) -> n.endsWith(".img"));
                Arrays.sort(fs);
                int official = 0;
                for (File f : fs) {
                    Kernel k;
                    try (Blk b = new Blk.Raf(f.getPath(), false, 0)) { k = Kernel.of(b); }
                    System.out.println("  " + k.reportLine(f.getName()));
                    if (f.getName().startsWith("boot_6.15.") || f.getName().startsWith("unit58_")) {
                        eq(k.release, REAL_RELEASE, f.getName() + " release");
                        eq(k.stamp, REAL_STAMP, f.getName() + " stamp");
                        eq(k.config, REAL_CONFIG, f.getName() + " config");
                        eq(k.abi, REAL_ABI, f.getName() + " module interface");
                        eq(k.symbols, 14526, f.getName() + " symbols");
                        official++;
                    }
                }
                eq(official, 4, "the three OTA boot images and the maintainer's boot_a");
                byte[] b58 = Files.readAllBytes(new File(dir, "boot_6.15.58.img").toPath());
                Kernel.Table t = Kernel.table(Arrays.copyOfRange(b58, 2048, 2048 + 31209480));
                eq(t.gpl, 8348, "gpl symbols");
                eq(t.start, 0x1998ec0, "table offset in the kernel (kabi.py)");
            });
            t("z9x: slot set: real kernels: 6.15.58 runs, the 6.15.62 set in the other slot (and the reverse, after an update from a stick): accepted", () -> {
                byte[] b58 = Files.readAllBytes(new File(dir, "boot_6.15.58.img").toPath()), b62 = Files.readAllBytes(new File(dir, "boot_6.15.62.img").toPath());
                Scenario s = Z9xTests.z9xAt("z9xssrk58", "6.15.58");
                set(s, "_a", "6.15.58", null, BANNER);
                set(s, "_b", "6.15.62", null, BANNER);
                s.put(s.d.byName("boot_a"), b58);
                s.put(s.d.byName("boot_b"), b62);
                Engine.Plan p = plan(s);
                check(p.ok(), "check " + p.checks);
                eq(p.t, "_b", "target");
                eq(p.otherStock, "6.15.62", "slot b's build");
                eq(p.kernels.get("boot_b").abi, REAL_ABI, "slot b's kernel read");
                Scenario r = Z9xTests.z9xAt("z9xssrk62", "6.15.62");
                set(r, "_a", "6.15.62", null, BANNER);
                set(r, "_b", "6.15.58", null, BANNER);
                r.put(r.d.byName("boot_a"), b62);
                r.put(r.d.byName("boot_b"), b58);
                p = plan(r);
                check(p.ok(), "check " + p.checks);
                eq(p.t, "_b", "target");
                eq(p.otherStock, "6.15.58", "slot b's build");
            });
            t("z9x: slot set: real kernels: 6.15.58 runs, the real 6.15.19 kernel saying CST (the factory kernel) in the other slot: accepted, another second or one CRC: refused", () -> {
                byte[] b58 = Files.readAllBytes(new File(dir, "boot_6.15.58.img").toPath()), b19 = Files.readAllBytes(new File(dir, "boot_6.15.19.img").toPath());
                byte[] fac = patched(b19, "Wed Aug 20 13:52:29 HKT 2025", "Wed Aug 20 13:52:29 CST 2025");
                Scenario s = Z9xTests.z9xAt("z9xssrkfac", "6.15.58");
                set(s, "_a", "6.15.58", null, BANNER);
                set(s, "_b", "6.15.19", null, BANNER);
                s.put(s.d.byName("boot_a"), b58);
                s.put(s.d.byName("boot_b"), fac);
                Engine.Plan p = plan(s);
                check(p.ok(), "check " + p.checks);
                eq(p.kernels.get("boot_b").stamp, FACTORY_STAMP, "slot b's stamp");
                check(slotsetLine(p).contains("(slot b: " + FACTORY_STAMP + "), the same config, the same 14526 exported symbols and CRCs"), slotsetLine(p));
                eq(p.kernels.get("boot_b").banner, USER_BANNER_A, "the real kernel now says what the user's boot_a says");
                eq(p.kernels.get("boot_a").banner, USER_BANNER_B, "the real 6.15.58 kernel says what the user's boot_b says");
                byte[] bad = fac.clone();
                bad[2048 + 0x19c37a8 + 4 * 100] ^= 1;                    // the CRC of symbol 100 (kcrctab, kabi.py)
                s.put(s.d.byName("boot_b"), bad);
                refusedSet(s, "its exported symbols and their CRCs differ");
                s.put(s.d.byName("boot_b"), patched(b19, "Wed Aug 20 13:52:29 HKT 2025", "Wed Aug 20 13:52:28 CST 2025"));
                refusedSet(s, "it was built as #1 SMP PREEMPT Wed Aug 20 13:52:28 CST 2025");
            });
        } finally {
            Revisions.rows = keep;
        }
    }

    /**
     * The user's state of 2026-11-13 on the real Z9X head after one stock full OTA: stock 6.15.58 runs from slot b,
     * system_b-cow / vendor_b-cow left in super (cleared by the install), slot a holds the factory 6.15.19 set.
     */
    static void realHead(byte[] z9x) {
        Revisions.rows = rows();
        try {
            t("z9x: slot set: real head after 1 OTA, stock 6.15.58 in b, slot a the 6.15.19 set: check, dry, install to a; boot chain of a untouched", () -> {
                Scenario s = Z9xTests.z9xAt("z9xssreal", "6.15.58");
                CowClearTests.runOnB(s);
                CowClearTests.useHead(s, CowClearTests.afterOtas(z9x, 1), 1);
                set(s, "_b", "6.15.58", null, BANNER);
                set(s, "_a", "6.15.19", null, BANNER);
                String id = checkOk(s);
                Engine.Plan p = plan(s);
                eq(p.t, "_a", "target");
                eq(p.otherStock, "6.15.19", "slot a's build");
                eq(p.lp.cleared.toString(), "[system_b-cow, vendor_b-cow]", "COW leftovers cleared as before");
                eq(p.copy.toString(), "[xgimiconfig]", "copy");
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
                Map<String, String> after = s.snapshot();
                List<String> mayChange = Arrays.asList("xgimiconfig_a", "vbmeta_a", "vbmeta_b", "misc");
                for (String k : before.keySet())
                    if (!before.get(k).equals(after.get(k))) check(mayChange.contains(k), k + " changed");
                check(!before.get("xgimiconfig_a").equals(after.get("xgimiconfig_a")) && !before.get("vbmeta_a").equals(after.get("vbmeta_a")), "xgimiconfig_a and vbmeta_a written");
                eq(after.get("xgimiconfig_a"), before.get("xgimiconfig_b"), "xgimiconfig_a = the running one");
                for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata", "optee", "owl", "satf"})
                    for (String sl : new String[] {"_a", "_b"}) eq(after.get(n + sl), before.get(n + sl), n + sl + " untouched");
                eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
            });
            t("z9x: slot set: real head, the beta4 refusal (stock 6.15.58 runs from b, slot a the 6.15.19 set, block devices): accepted, nothing of the set written", () -> {
                Scenario s = Z9xTests.z9xAt("z9xssuser", "6.15.58");
                CowClearTests.runOnB(s);
                CowClearTests.useHead(s, CowClearTests.afterOtas(z9x, 1), 1);
                set(s, "_b", "6.15.58", null, BANNER);
                set(s, "_a", "6.15.19", null, BANNER);
                eq(RootMain.run(s.d, "check", null, QUIET), 0, "check rc");
                reportComplete(s);
                String id = checkOk(s);
                Engine.Plan p = plan(s);
                eq(p.t, "_a", "target");
                eq(p.otherStock, "6.15.19", "slot a's build");
                for (String n : SET) {
                    eq(p.parts.get(n + "_b").version, "6.15.58", n + "_b");
                    eq(p.parts.get(n + "_a").version, "6.15.19", n + "_a");
                    check(p.parts.get(n + "_a").via.startsWith("mark "), n + "_a named by its mark");
                }
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
                Map<String, String> after = s.snapshot();
                for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata", "optee", "owl", "satf"})
                    for (String sl : new String[] {"_a", "_b"}) eq(after.get(n + sl), before.get(n + sl), n + sl + " untouched");
            });
            t("z9x: slot set: real head, the user's layout of the beta5 refusal (6.15.58 from b says HKT, the factory kernel in a CST): accepted, nothing of the set written", () -> {
                Scenario s = Z9xTests.z9xAt("z9xssrealtz", "6.15.58");
                CowClearTests.runOnB(s);
                CowClearTests.useHead(s, CowClearTests.afterOtas(z9x, 1), 1);
                set(s, "_b", "6.15.58", null, USER_BANNER_B);
                set(s, "_a", "6.15.19", null, USER_BANNER_A);
                String id = checkOk(s);
                Engine.Plan p = plan(s);
                eq(p.t, "_a", "target");
                check(slotsetLine(p).contains("(slot a: " + FACTORY_STAMP + ")"), slotsetLine(p));
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
                Map<String, String> after = s.snapshot();
                for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata", "optee", "owl", "satf"})
                    for (String sl : new String[] {"_a", "_b"}) eq(after.get(n + sl), before.get(n + sl), n + sl + " untouched");
            });
            t("z9x: slot set: real head after 1 OTA, slot a an unknown build: refused, nothing written", () -> {
                Scenario s = Z9xTests.z9xAt("z9xssrealunk", "6.15.58");
                CowClearTests.runOnB(s);
                CowClearTests.useHead(s, CowClearTests.afterOtas(z9x, 1), 1);
                set(s, "_b", "6.15.58", null, BANNER);
                set(s, "_a", "6.15.19", null, BANNER);
                s.put(s.d.byName("dtbo_a"), dtbo(Revisions.Z9X_FP + "05050505" + Revisions.Z9X_FP_END, s));
                refusedSet(s, "dtbo_a is no stock build");
            });
            t("z9x: slot set: real head after 1 OTA, slot a mixed (dtbo of 6.15.58 in the 6.15.19 set): refused, nothing written", () -> {
                Scenario s = Z9xTests.z9xAt("z9xssrealmix", "6.15.58");
                CowClearTests.runOnB(s);
                CowClearTests.useHead(s, CowClearTests.afterOtas(z9x, 1), 1);
                set(s, "_b", "6.15.58", null, BANNER);
                set(s, "_a", "6.15.19", parts("dtbo", "6.15.58", "tvconfig", "6.15.58"), BANNER);
                refusedSet(s, "mixes stock builds");
            });
        } finally {
            Revisions.rows = Revisions.TABLE;
        }
    }
}
