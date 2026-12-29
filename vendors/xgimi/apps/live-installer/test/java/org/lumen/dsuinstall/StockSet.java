// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.dir;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.z9xAt;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.lumen.areas.Bin;
import org.lumen.areas.Mkfs;
import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;

/**
 * The static partitions of the known stock builds of the Z9X, shaped like the real images: boot with a v2 header, a plain kernel with the
 * real 6.15.x banner and an AVB footer with the build fingerprint, dtbo with its footer, MBoot with its
 * androidboot.bootloader string, tvconfig, tvservice and bootdata as ext4 of mke2fs with the files whose sha256 names the build. The
 * builds are the real ones; only the sha256 of the three ext4 files are those of the made-up files.
 */
final class StockSet {
    private StockSet() {}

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

    static String fp(String v) { return StockBuilds.FP + BUILDS.get(v)[0] + StockBuilds.FP_END; }

    static byte[] mappingOf(String v) { return ("[dtbo]\nindex_of_" + v + " = 1\n").getBytes(StandardCharsets.US_ASCII); }

    static byte[] directfbOf(String v) { return ("directfb built for " + v + "\n").getBytes(StandardCharsets.US_ASCII); }

    /** the real builds with the three ext4 marks of each one replaced by the sha256 of the fixtures' files */
    static List<StockBuilds.Build> builds() {
        List<StockBuilds.Build> out = new ArrayList<>();
        for (StockBuilds.Build b : StockBuilds.TABLE) {
            Map<String, String> m = new LinkedHashMap<>(b.marks);
            String map = Bin.hex(Bin.sha256(mappingOf(b.version)));
            m.put("tvconfig", map);
            m.put("bootdata", map);
            m.put("tvservice", Bin.hex(Bin.sha256(directfbOf(b.version))));
            out.add(new StockBuilds.Build(b.profile, b.model, b.version, b.chain, m));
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
        img[0x1000] = 0;   // the code that every symbol of the table points at: a letter there would make names of the addresses
        int n = k.syms, crcAt = TABLE_AT + 12 * n, str = crcAt + 4 * n + k.gap;
        for (int j = 0; j < n; j++) {
            String name = j < k.std ? String.format(Locale.ROOT, "k_%04d", j) : String.format(Locale.ROOT, "a_%04d", j - k.std);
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
        String key = rel + ":" + new String(content, StandardCharsets.ISO_8859_1);   // no code of the installer in it
        byte[] img = EXT4_CACHE.get(key);
        if (img != null) return img;
        File dir = dir();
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
        assertWithMessage("PART lines " + lines.keySet()).that(lines.size()).isEqualTo(names.size() * 2);
        for (String n : names)
            for (String sl : new String[] {"_a", "_b"}) {
                String l = lines.get(n + sl);
                assertWithMessage("PART line of " + n + sl).that(l).isNotNull();
                byte[] img = s.read(n + sl);
                assertWithMessage(n + sl + " size").that(l.contains("\tbytes=" + img.length + " ")).isTrue();
                assertWithMessage(n + sl + " sha256").that(l.contains(" sha256=" + Bin.hex(Bin.sha256(img)) + " ")).isTrue();
                assertWithMessage(n + sl + " first 4 KiB").that(l.endsWith("\thead=" + Bin.hex(Arrays.copyOf(img, Math.min(4096, img.length))))).isTrue();
                assertWithMessage(n + sl + " format, build, how").that(l.contains(" format=") && l.contains(" version=") && l.contains(" via=")).isTrue();
            }
        assertWithMessage("the screen message is no PART line").that(s.d.prop("sys.lumen.dsu.msg").startsWith("PART")).isFalse();
    }

    /** a Z9X that runs 6.15.58 from slot a, and slot b holds this build */
    static Scenario beside(String slotB) throws Exception { return beside(slotB, null, BANNER); }

    /** the same with some partitions of another build ({@link #parts}) and the banner of the kernel in slot b */
    static Scenario beside(String slotB, Map<String, String> other, String bannerB) throws Exception {
        Scenario s = z9xAt("6.15.58");
        set(s, "_a", "6.15.58", null, BANNER);
        set(s, "_b", slotB, other, bannerB);
        return s;
    }

    /** the same with this kernel in the older set of slot b */
    static Scenario kernelBeside(Kern k) throws Exception {
        Scenario s = beside("6.15.19");
        s.put(s.d.byName("boot_b"), boot(fp("6.15.19"), k, s));
        return s;
    }

    /** the line of the check that keeps the other build, with its level */
    static String slotsetLine(Plan p) {
        Check c = line(p, "slotset");
        return c == null ? null : c.level + " " + c.text;
    }

    /**
     * Not taken by the slot-set rule (2026-11-15: no refusal any more): the check names the reason in its slots
     * line, slot b keeps nothing of its own, the whole differing set is copied from the running slot after the user's
     * consent; a wrong plan id writes nothing.
     */
    static void refusedSet(Scenario s, String why) throws Exception {
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        Plan p = plan(s);
        assertWithMessage("check " + failing(p)).that(p.ok() && p.id != null).isTrue();
        assertWithMessage("nothing kept as slot b's own: " + p.otherStock + " " + p.kept).that(p.otherStock == null && p.kept.isEmpty()).isTrue();
        assertThat(line(p, "slots").text).contains("copied from the running slot");
        assertThat(line(p, "slots").text).contains(why);
        assertThat(slotsetLine(p)).isNull();
        for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata"})
            assertWithMessage(n + " copied when it differs: " + p.copy).that(p.copy.contains(n) == !p.same.contains(n)).isTrue();
        assertWithMessage("a wrong plan id").that(run(s, "install", "0".repeat(64))).isEqualTo(1);
        assertWithMessage("nothing written").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super unchanged").that(Arrays.equals(s.superBytes(), sup)).isTrue();
    }
}
