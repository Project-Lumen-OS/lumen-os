// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A fake Z9X HB (G0130) on stock, slot a, running Lumen OS as a DSU: the HB stock table shape (system/vendor/product/
 * system_ext _a filled, _b empty, VAB flag), the HB misc A/B block bytes, static per-slot partitions where optee,
 * armfw, xgimiconfig, vbmeta and vbmeta_system differ between the slots (as in the HB dump), a stock VNDK APEX and
 * a vendor audio policy for the codec/audio files, and the DSU system image (with an AVB hashtree footer when the
 * repo's avbtool runs). Sizes are small, so that every test writes for real in a fraction of a second.
 */
final class Scenario {
    static final byte[] HB_BCAB = Bin.unhex("61000000" + "42434142" + "01" + "0200" + "00" + "af00" + "3e00" + "0000" + "0000" + "0000000000000000" + "18ae382f");
    static final long MIB = 1 << 20;
    /** a static partition, and the image of the running trial before its hash tree */
    static final int PART = 256 << 10, IMAGE = 2 << 20;
    /** the partitions of the stock table in sectors, one after the other from {@link #FIRST} */
    static final long FIRST = 2048, SYSTEM = 16384, VENDOR = 8192, PRODUCT = 4096, SYSTEM_EXT = 2048, STOCK_END = FIRST + SYSTEM + VENDOR + PRODUCT + SYSTEM_EXT;
    /** what the stock partitions hold. No code of the installer makes it, so all tests may share it */
    private static final byte[] STOCK_BYTES = new byte[(int) (16 * MIB)];
    static { new Random(5).nextBytes(STOCK_BYTES); }

    final File root;
    final FakeDevice d;
    final Random rnd = new Random(7);
    byte[] head;
    Lp.Metadata table;
    File system;
    final Map<String, byte[]> files = new LinkedHashMap<>();
    /** HB: the stock vendor tree and its V6.17.12 audio policy original (stockPolicy61712 puts it in place) */
    File vendorDir;
    byte[] policyStock61712;

    /** the stock vendor of an HB on V6.17.12: its own audio policy original (the allow-list's second from=) */
    void stockPolicy61712() throws IOException {
        Files.write(new File(vendorDir, "etc/audio_policy_configuration.xml").toPath(), policyStock61712);
    }
    static final long SUPER = 64 * MIB;

    /** lumen=true: the source slot runs a public Lumen OS image (lumen_blobs_a + lumen_gapps_addon_a, 0-byte placeholders) */
    final boolean lumen;
    /**
     * "hb" (default), "x50" or "z9x": which projector the fake is (static partitions, allow-list, props, boot HAL).
     * "z9xnob": the Z9X with no _b entries at all in the stock table (the inactive slot has no dynamic partitions).
     */
    final String model;

    /**
     * The X50 misc A/B block of the full dump (2026-11-08, misc.img at 0x800): byte for byte the HB block
     * (a: priority 15, tries 2, successful; b: priority 14, tries 3), CRC included. The BCB (misc[0..2048]) is zero.
     */
    static final byte[] X50_BCAB = Bin.unhex("61000000" + "42434142" + "01020000" + "af003e00" + "000000000000000000000000" + "18ae382f");

    /**
     * The boot HAL's Virtual A/B message at misc+32 KiB of the HB G0130 and X50 G0111 stock dumps (both misc.img
     * sha256 9fa3992bad29ae9d...): version 2, magic 0x56740AB0, merge status none, source slot a, 57 zero bytes.
     */
    static final byte[] STOCK_VAB = Bin.unhex("02" + "b00a7456" + "00" + "00" + "00".repeat(57));

    /** the projectors that the fakes stand for */
    static final Profile HB = Profile.of("G0130"), Z9X = Profile.of("G0082"), X50 = Profile.of("G0111"), X50MAX = Profile.of("G0100");
    /** the set of codec files that the images of the Z9X and of the X50 family carry */
    static final String Z9X_SET = Revisions.lookup(Z9X.id, "G0082", "6.15.58").blobsSet, X50_SET = Revisions.lookup(X50.id, "G0111", "1.2.64").blobsSet;

    Scenario(File root) throws Exception { this(root, false); }

    Scenario(File root, boolean lumen) throws Exception { this(root, lumen, "hb"); }

    Scenario(File root, boolean lumen, String model) throws Exception {
        this.root = root;
        this.lumen = lumen;
        this.model = model;
        this.d = new FakeDevice(root);
        build();
    }

    boolean x50() { return "x50".equals(model); }

    /** a test Z9X (G0082) on stock 6.15.58 after a stick restore, slot a */
    boolean z9x() { return model.startsWith("z9x"); }

    /** the static per-slot partitions of this model: equal in both slots / different (X50: same image, other tail) */
    String[] sameParts() { return new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata"}; }

    String[] diffParts() {
        // the Z9X has no armfw; vbmeta_system differs too, so a test sees that
        // the Z9X install leaves it alone
        return x50() || z9x() ? new String[] {"optee", "owl", "satf", "xgimiconfig", "vbmeta_system"}
                : new String[] {"optee", "armfw", "xgimiconfig", "vbmeta_system"};
    }

    String allowPath() { return x50() ? "/system/etc/lumen/x50_blobs_allow.txt" : "/system/etc/lumen/blobs_allow.txt"; }

    static Lp.Partition part(String name, String group, long start, long sectors) {
        Lp.Partition p = new Lp.Partition();
        p.name = name; p.group = group; p.attributes = Lp.ATTR_READONLY;
        if (sectors > 0) p.extents.add(new Lp.Extent(sectors, 0, start, 0));
        return p;
    }

    /** the head of super of the made-up HB, without the projector around it */
    static byte[] hbHead() throws Exception { return buildHead(table("hb", false, false), 3, 65536, 4096); }

    /** the partitions of the stock in slot a with their bytes, those of slot b empty */
    static Lp.Metadata table(String model, boolean lumen, boolean cow) {
        Lp.Metadata m = new Lp.Metadata();
        m.major = 10; m.minor = 2; m.headerSize = 256; m.flags = Lp.HEADER_FLAG_VIRTUAL_AB;
        m.rawHeader = new byte[256];
        long s = FIRST;
        boolean nob = "z9xnob".equals(model);
        m.parts.add(part("system_a", "group_oem_a", s, SYSTEM)); s += SYSTEM;
        if (!nob) m.parts.add(part("system_b", "group_oem_b", 0, 0));
        m.parts.add(part("vendor_a", "group_oem_a", s, VENDOR)); s += VENDOR;
        if (!nob) m.parts.add(part("vendor_b", "group_oem_b", 0, 0));
        m.parts.add(part("product_a", "group_oem_a", s, PRODUCT)); s += PRODUCT;
        if (!nob) m.parts.add(part("product_b", "group_oem_b", 0, 0));
        m.parts.add(part("system_ext_a", "group_oem_a", s, SYSTEM_EXT)); s += SYSTEM_EXT;
        if (!nob) m.parts.add(part("system_ext_b", "group_oem_b", 0, 0));
        if (cow) m.parts.add(part("system_b-cow", "cow", s + 4096, 2048));
        if (lumen) {
            Lp.Partition bl = part("lumen_blobs_a", "default", s, 8192); bl.attributes = 0; m.parts.add(bl); s += 8192;
            Lp.Partition gp = part("lumen_gapps_addon_a", "default", s, 4096); gp.attributes = 0; m.parts.add(gp); s += 4096;
        }
        String[][] g = {{"default", "0"}, {"group_oem_a", Long.toString(400 * MIB)}, {"group_oem_b", Long.toString(400 * MIB)}};
        for (String[] x : g) { Lp.Group gr = new Lp.Group(); gr.name = x[0]; gr.maxSize = Long.parseLong(x[1]); m.groups.add(gr); }
        if (cow) { Lp.Group gr = new Lp.Group(); gr.name = "cow"; m.groups.add(gr); }
        Lp.BlockDevice b = new Lp.BlockDevice();
        b.firstLogicalSector = 2048; b.alignment = 1048576; b.size = SUPER; b.name = "super";
        m.bdevs.add(b);
        return m;
    }

    /** geometry twice + every metadata copy = md */
    static byte[] buildHead(Lp.Metadata md, int slots, int max, int block) throws Exception {
        byte[] g = new byte[Lp.GEOM_SIZE];
        Bin.put32le(g, 0, Lp.GEOMETRY_MAGIC); Bin.put32le(g, 4, Lp.GEOM_SIZE);
        Bin.put32le(g, 40, max); Bin.put32le(g, 44, slots); Bin.put32le(g, 48, block);
        System.arraycopy(Bin.sha256(g), 0, g, 8, 32);
        Lp.Geometry geo = new Lp.Geometry();
        geo.maxSize = max; geo.slotCount = slots; geo.blockSize = block;
        byte[] head = new byte[(int) Lp.metadataAreaBytes(geo)];
        System.arraycopy(g, 0, head, Lp.RESERVED, g.length);
        System.arraycopy(g, 0, head, Lp.RESERVED + Lp.GEOMETRY_SIZE, g.length);
        byte[] blob = Lp.serialize(md);
        for (int s = 0; s < slots; s++) for (long off : Lp.slotOffsets(geo, s)) System.arraycopy(blob, 0, head, (int) off, blob.length);
        return head;
    }

    void put(String rel, byte[] data) throws IOException {
        File f = d.f(rel);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), data);
    }

    /**
     * What a stock Virtual A/B OTA leaves in the running table: each name (e.g. system_a-cow) a 1 MiB partition of
     * group "cow" after the last extent, with random bytes. Every metadata copy is rewritten and first stage maps them,
     * as the stock first stage maps every partition of its table.
     */
    void addCow(String... names) throws Exception {
        long end = 0;
        for (Lp.Partition q : table.parts) for (Lp.Extent e : q.extents) end = Math.max(end, e.targetData + e.numSectors);
        long s = (end + 2047) / 2048 * 2048;
        List<Lp.Partition> added = new ArrayList<>();
        for (String n : names) { Lp.Partition c = part(n, "cow", s, 2048); c.attributes = 0; added.add(c); s += 2048; }
        table.parts.addAll(added);
        if (table.groups.stream().noneMatch(g -> g.name.equals("cow"))) { Lp.Group gr = new Lp.Group(); gr.name = "cow"; table.groups.add(gr); }
        head = buildHead(table, 3, 65536, 4096);
        try (RandomAccessFile r = new RandomAccessFile(d.f(d.byName("super")), "rw")) {
            r.seek(0);
            r.write(head);
            for (Lp.Partition c : added) { r.seek(c.extents.get(0).targetData * 512); r.write(random((int) MIB)); }
        }
        d.firstStage(Lp.readSlot(head, 0, false));
    }

    static final String STEP = "a stand-in, not the stock post-install step";
    static final String FIRST_STAGE_FILE = "/vendor/bin/rom_emmc_boot.bin";
    /** the running vendor's first stage (FIRST_STAGE_FILE) */
    byte[] firstStage;

    /** an eMMC boot area holding a first stage at 0 (zero after it, as on every dump) */
    static byte[] area(byte[] stage) {
        byte[] a = new byte[Math.max(64 * 1024, stage.length + 4096)];
        System.arraycopy(stage, 0, a, 0, stage.length);
        return a;
    }

    /** a file of the fake (sysfs, debugfs, the vendor) */
    void sys(String path, byte[] b) throws IOException {
        File f = d.f(path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), b);
    }

    /** EXT_CSD as the kernel's debugfs prints it (/sys/kernel/debug/mmc0/mmc0:0001/ext_csd), with [179] = pc */
    void extCsd(int pc) throws IOException {
        byte[] e = new byte[512];
        e[179] = (byte) pc;
        e[192] = 8;
        sys("/sys/kernel/debug/mmc0/mmc0:0001/ext_csd", (Bin.hex(e) + "\n").getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] trial;

    /** the image of the running trial with the footer of avbtool, the other reader and writer of that format: made once, for avbtool takes the longest */
    private static synchronized byte[] trial() throws Exception {
        if (trial != null) return trial;
        byte[] img = new byte[IMAGE];
        new Random(8).nextBytes(img);
        File f = File.createTempFile("trial", ".img");
        try {
            Files.write(f.toPath(), img);
            Process pr = new ProcessBuilder("python3", System.getProperty("avbtool"), "add_hashtree_footer", "--image", f.getPath(),
                    "--partition_name", "system", "--do_not_generate_fec", "--hash_algorithm", "sha256", "--algorithm", "NONE",
                    "--salt", "5eed").redirectErrorStream(true).start();
            String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (pr.waitFor() != 0) throw new IOException("avbtool: " + out);
            return trial = Files.readAllBytes(f.toPath());
        } finally {
            Files.delete(f.toPath());
        }
    }

    byte[] random(int n) {
        byte[] b = new byte[n];
        rnd.nextBytes(b);
        return b;
    }

    /** a minimal AVB0 vbmeta (no descriptors), rollback index r, padded to n */
    static byte[] vbmetaImage(long rollback, int n) {
        byte[] b = new byte[n];
        b[0] = 'A'; b[1] = 'V'; b[2] = 'B'; b[3] = '0';
        Bin.put32be(b, 4, 1);
        Bin.put32be(b, 116, rollback);
        return b;
    }

    void build() throws Exception {
        Lp.Metadata md = table(model, lumen, false);
        head = buildHead(md, 3, 65536, 4096);
        table = md;
        // what init.rc makes on every boot of Android 11 and later (mkdir /metadata/ota, /metadata/ota/snapshots)
        d.f("/metadata/ota/snapshots").mkdirs();
        File sup = d.f(d.byName("super"));
        sup.getParentFile().mkdirs();
        try (RandomAccessFile r = new RandomAccessFile(sup, "rw")) {
            r.setLength(SUPER);
            r.seek(0);
            r.write(head);
            int k = 0;
            for (Lp.Partition p : md.parts)      // stock content: random bytes in every stock extent, others in each
                for (Lp.Extent e : p.extents) {
                    r.seek(e.targetData * 512);
                    r.write(STOCK_BYTES, 4096 * ++k, (int) (e.numSectors * 512));
                }
        }
        d.firstStage(Lp.readSlot(head, 0, false));
        byte[] misc = new byte[(int) MIB];
        System.arraycopy(x50() ? X50_BCAB : HB_BCAB, 0, misc, Misc.BCAB_OFFSET, 32);
        System.arraycopy(STOCK_VAB, 0, misc, 32 * 1024, STOCK_VAB.length);   // literal: the fixture must not move with Misc
        put(d.byName("misc"), misc);
        byte[] same = random(PART);
        for (String n : sameParts()) {
            put(d.byName(n + "_a"), same);
            put(d.byName(n + "_b"), same);
        }
        for (String n : diffParts()) {
            if (x50()) {   // the X50 dump: the same image in both slots, different bytes past its end
                byte[] a = random(PART), b = a.clone();
                byte[] tail = random(PART / 2);
                System.arraycopy(tail, 0, b, PART / 2, tail.length);
                put(d.byName(n + "_a"), a);
                put(d.byName(n + "_b"), b);
            } else {
                put(d.byName(n + "_a"), random(PART));
                put(d.byName(n + "_b"), random(PART));
            }
        }
        if (z9x()) {       // the Z9X: stock XGIMI vbmeta_a (flags 0); vbmeta_b may still hold the Google vbmeta with
                           // flags 3 of an earlier computer install (the stick restore is not known to rewrite slot b)
            put(d.byName("vbmeta_a"), vbmetaImage(0, 65536));
            byte[] vb = Avb.withFlags(vbmetaImage(0, 65536), 3);
            vb[200] = 7;
            put(d.byName("vbmeta_b"), vb);
        } else if (x50()) {       // the X50 dump: vbmeta_a and vbmeta_b hold the same struct (flags 0), other filler after it
            byte[] va = vbmetaImage(0, 65536), vb = vbmetaImage(0, 65536);
            byte[] fa = random(65536 - 8192), fb = random(65536 - 8192);
            System.arraycopy(fa, 0, va, 8192, fa.length);
            System.arraycopy(fb, 0, vb, 8192, fb.length);
            put(d.byName("vbmeta_a"), va);
            put(d.byName("vbmeta_b"), vb);
        } else {
            put(d.byName("vbmeta_a"), vbmetaImage(2, 65536));
            put(d.byName("vbmeta_b"), vbmetaImage(1, 65536));
        }

        // the first boot stage (rom_emmc_boot, vendors/xgimi/modules/lumen-fwcopy PostWrite): the running vendor's rom_emmc_boot.bin in
        // both eMMC boot areas as stock leaves them (one build in both halves), force_ro 1, EXT_CSD[179] = 0x08 (boot area
        // 1 starts slot a, in the kernel's debugfs text as read on the HB trial) and a stand-in post-install step: a first
        // stage that differs is refused unless a test says that the code of this step was read (Installs.knowTheStep)
        // the mt5877 file's length (the HB's is 451840): every model's ranges fit in it. Its own random source, so every
        // other fixture byte stays what it was before the first stage came in (fixtures built from rnd later on)
        firstStage = new byte[638208];
        new Random(11).nextBytes(firstStage);
        firstStage[0] = 1;
        sys(FIRST_STAGE_FILE, firstStage);
        sys("/vendor/bin/postinst_mtk", STEP.getBytes(StandardCharsets.US_ASCII));
        for (String h : new String[] {"_a", "_b"}) put(d.byName("rom_emmc_boot" + h), area(firstStage));
        for (String node : new String[] {"mmcblk0boot0", "mmcblk0boot1"}) sys("/sys/block/" + node + "/force_ro", "1\n".getBytes(StandardCharsets.US_ASCII));
        extCsd(0x08);

        // the DSU system image, in the DSU's backing file (not in super)
        system = d.f(d.mapper("system_gsi"));
        system.getParentFile().mkdirs();
        Files.write(system.toPath(), trial());
        d.stack = new ArrayList<>(Arrays.asList("system-verity", "system_gsi"));

        // stock trees the fake mounts: system with a VNDK APEX, vendor with the audio policy
        File sysDir = new File(root, "stock/system"), venDir = new File(root, "stock/vendor"), apexDir = new File(root, "stock/apex_v33");
        new File(sysDir, "system/apex").mkdirs();
        new File(sysDir, "system/lib").mkdirs();
        new File(venDir, "etc").mkdirs();
        new File(apexDir, "lib").mkdirs();
        byte[] foundation = ("fake MediaTek VNDK libstagefright_foundation " + rnd.nextLong()).getBytes(StandardCharsets.US_ASCII);
        Files.write(new File(apexDir, "lib/libstagefright_foundation.so").toPath(), foundation);
        StringBuilder pol = new StringBuilder();
        for (int i = 1; i <= 30; i++) pol.append("<line ").append(i).append(i == 5 || i == 6 || i == 20 ? " xgimi-enum" : "").append("/>\n");
        byte[] policyStock = pol.toString().getBytes(StandardCharsets.US_ASCII);
        Files.write(new File(venDir, "etc/audio_policy_configuration.xml").toPath(), policyStock);
        byte[] policy = Blobs.deleteLines(policyStock, "5,6d;20d");
        // the HB V6.17.12 original: the same file with 3 more lines after line 25 (XGIMI's Dusun include), its own
        // from= deletes give the same policy (the real pair: the design notes)
        StringBuilder pol2 = new StringBuilder();
        for (int i = 1; i <= 30; i++) {
            pol2.append("<line ").append(i).append(i == 5 || i == 6 || i == 20 ? " xgimi-enum" : "").append("/>\n");
            if (i == 25) pol2.append("\n<!-- dusun include -->\n<dusun/>\n");
        }
        policyStock61712 = pol2.toString().getBytes(StandardCharsets.US_ASCII);
        if (!Arrays.equals(Blobs.deleteLines(policyStock61712, "5,6d;20d;26,28d"), policy)) throw new IOException("6.17.12 fixture");
        vendorDir = venDir;
        byte[] codec = ("fake codec2 soft common " + rnd.nextLong()).getBytes(StandardCharsets.US_ASCII);
        Files.write(new File(sysDir, "system/lib/libcodec2_soft_common.so").toPath(), codec);
        byte[] payload = random(64 * 1024);
        String vndk = x50() || z9x() ? "com.android.vndk.v34" : "com.android.vndk.v33";
        stockApexDir = apexDir;
        vndkName = vndk;
        if (x50() || z9x()) {   // A14 stock with updatable APEXes (ro.apex.updatable=true): the VNDK APEX is an .apex file
            // whose apex_payload.img is ext4 (the real Z9X 6.15.58 file: ext4 at offset 4096): a real ext4 image of the
            // APEX tree made by mke2fs, which the engine reads in-process (Ext4); no fake mount knows it, so a loop
            // mount of it fails here (live Z9X 2026-11-11: the loop mount was what failed in the trial)
            byte[] apex = apexZip(vndk, Mkfs.apexPayload(apexDir), false);
            Files.write(new File(sysDir, "system/apex/com.android.vndk.current.apex").toPath(), apex);
        } else {
            // the stock HB (Android 13, ro.apex.updatable unset): FLATTENED APEXes, the VNDK one in the folder of its
            // module name, named com.android.vndk.v33 by its apex_manifest.pb (G0130 dump work/fs/system/system/apex)
            File flat = new File(sysDir, "system/apex/com.android.vndk.current");
            new File(flat, "lib").mkdirs();
            Files.write(new File(flat, "apex_manifest.pb").toPath(), manifestPb(vndk));
            Files.write(new File(flat, "lib/libstagefright_foundation.so").toPath(), foundation);
            // a decoy flattened APEX folder of another name with a different copy (folders are told by their manifest)
            File other = new File(sysDir, "system/apex/com.android.media.swcodec");
            new File(other, "lib").mkdirs();
            Files.write(new File(other, "apex_manifest.pb").toPath(), manifestPb("com.android.media.swcodec"));
            Files.write(new File(other, "lib/libstagefright_foundation.so").toPath(), "swcodec copy".getBytes(StandardCharsets.US_ASCII));
            // the running DSU system (the GSI): its own VNDK v33 APEX with the GSI copy, in its /system_ext; the stock
            // image links /system/system_ext to /system_ext (absolute), which the running system resolves to ITS
            // /system_ext (live HB beta4: the GSI copy 1c11aeff... instead of the stock one). In the fake the link
            // points at the running tree itself, so anything that lets the OS follow it reads the GSI copy.
            File runExt = new File(root, "running/system_ext");
            File gsi = new File(runExt, "apex/" + vndk);
            new File(gsi, "lib").mkdirs();
            Files.write(new File(gsi, "apex_manifest.pb").toPath(), manifestPb(vndk));
            gsiFoundation = ("GSI VNDK v33 libstagefright_foundation " + rnd.nextLong()).getBytes(StandardCharsets.US_ASCII);
            Files.write(new File(gsi, "lib/libstagefright_foundation.so").toPath(), gsiFoundation);
            Files.createSymbolicLink(new File(sysDir, "system/system_ext").toPath(), runExt.getAbsoluteFile().toPath());
            Files.createSymbolicLink(new File(sysDir, "system/product").toPath(), new File("/product").toPath());
            Files.createSymbolicLink(new File(sysDir, "system/vendor").toPath(), new File("/vendor").toPath());
        }
        d.mountDirs.put("system_a", sysDir.getPath());
        d.mountDirs.put("vendor_a", venDir.getPath());
        d.mountDirs.put("product_a", new File(root, "stock/product").getPath());
        d.mountDirs.put("system_ext_a", new File(root, "stock/system_ext").getPath());
        new File(root, "stock/product").mkdirs();
        new File(root, "stock/system_ext").mkdirs();
        d.payloadDirs.put(Bin.hex(Bin.sha256(payload)), apexDir.getPath());
        String allow;
        byte[] c2store = ("fake MediaTek c2 plugin store " + rnd.nextLong()).getBytes(StandardCharsets.US_ASCII);
        if (z9x()) {
            // the stock system_ext of the Z9X carries the MediaTek Codec2 store (dropped from the new table, read here)
            new File(root, "stock/system_ext/lib").mkdirs();
            Files.write(new File(root, "stock/system_ext/lib/libc2plugin_store.so").toPath(), c2store);
            // the running DSU system (the GSI) has its own copy in its /system_ext, which must never be collected;
            // the stock /system/system_ext link points there in the fake (absolute link resolved by the OS)
            File runExt = new File(root, "running/system_ext");
            new File(runExt, "lib").mkdirs();
            Files.write(new File(runExt, "lib/libc2plugin_store.so").toPath(), "GSI c2 store".getBytes(StandardCharsets.US_ASCII));
            Files.createSymbolicLink(new File(sysDir, "system/system_ext").toPath(), runExt.getAbsoluteFile().toPath());
        }
        if (z9x()) {       // Z9X structure (release/ota/image/blobs_allow.txt, set z9x-v61558-b): system_ext c2, VNDK v34, policy
            files.put("system_ext/lib/libc2plugin_store.so", c2store);
            files.put("lib/libcodec2_soft_common.so", codec);
            files.put("etc/xgimi/libstagefright_foundation.so", foundation);
            files.put("etc/xgimi/audio_policy_configuration.xml", policy);
            allow = "# test allow-list (Z9X structure, made-up files; the set id of the real Z9X list)\nset=" + Scenario.Z9X_SET + "\n"
                    + Bin.hex(Bin.sha256(c2store)) + " system_ext/lib/libc2plugin_store.so /system_ext/lib/libc2plugin_store.so\n"
                    + Bin.hex(Bin.sha256(codec)) + " lib/libcodec2_soft_common.so /system/lib/libcodec2_soft_common.so\n"
                    + Bin.hex(Bin.sha256(foundation)) + " etc/xgimi/libstagefright_foundation.so /apex/com.android.vndk.v34/lib/libstagefright_foundation.so bind=/apex/com.android.vndk.v34/lib/libstagefright_foundation.so\n"
                    + Bin.hex(Bin.sha256(policy)) + " etc/xgimi/audio_policy_configuration.xml /vendor/etc/audio_policy_configuration.xml bind=/vendor/etc/audio_policy_configuration.xml from="
                    + Bin.hex(Bin.sha256(policyStock)) + ":5,6d;20d\n";
        } else if (x50()) {       // X50 structure: VNDK v34, audio policy from=, the eye-protection drawer (label= mode= need=eye)
            byte[] nui = ("fake stock nativeui " + rnd.nextLong()).getBytes(StandardCharsets.US_ASCII);
            new File(sysDir, "system/bin").mkdirs();
            Files.write(new File(sysDir, "system/bin/nativeui").toPath(), nui);
            files.put("etc/xgimi/libstagefright_foundation.so", foundation);
            files.put("etc/xgimi/audio_policy_configuration.xml", policy);
            files.put("lib/libcodec2_soft_common.so", codec);
            files.put("bin/nativeui", nui);
            allow = "# test allow-list (X50 structure, made-up files; the set id of the real X50 list)\nset=" + Scenario.X50_SET + "\n"
                    + Bin.hex(Bin.sha256(codec)) + " lib/libcodec2_soft_common.so /system/lib/libcodec2_soft_common.so\n"
                    + Bin.hex(Bin.sha256(foundation)) + " etc/xgimi/libstagefright_foundation.so /apex/com.android.vndk.v34/lib/libstagefright_foundation.so bind=/apex/com.android.vndk.v34/lib/libstagefright_foundation.so\n"
                    + Bin.hex(Bin.sha256(policy)) + " etc/xgimi/audio_policy_configuration.xml /vendor/etc/audio_policy_configuration.xml bind=/vendor/etc/audio_policy_configuration.xml from="
                    + Bin.hex(Bin.sha256(policyStock)) + ":5,6d;20d\n"
                    + Bin.hex(Bin.sha256(nui)) + " bin/nativeui /system/bin/nativeui label=nativeui_main_exec mode=0755 need=eye\n";
        } else {
            files.put("lib/hb_vndk33/libstagefright_foundation.so", foundation);
            files.put("etc/xgimi/hb_audio_policy_configuration.xml", policy);
            files.put("lib/libcodec2_soft_common.so", codec);
            allow = "# test allow-list (HB structure, made-up files; the set id of the real HB list)\nset=hb-v61624-a\n"
                    + Bin.hex(Bin.sha256(foundation)) + " lib/hb_vndk33/libstagefright_foundation.so /apex/com.android.vndk.v33/lib/libstagefright_foundation.so bind=/apex/com.android.vndk.v33/lib/libstagefright_foundation.so\n"
                    + Bin.hex(Bin.sha256(policy)) + " etc/xgimi/hb_audio_policy_configuration.xml /vendor/etc/audio_policy_configuration.xml bind=/vendor/etc/audio_policy_configuration.xml from="
                    + Bin.hex(Bin.sha256(policyStock)) + ":5,6d;20d from=" + Bin.hex(Bin.sha256(policyStock61712)) + ":5,6d;20d;26,28d\n"
                    + Bin.hex(Bin.sha256(codec)) + " lib/libcodec2_soft_common.so /system/lib/libcodec2_soft_common.so\n";
        }
        put(allowPath(), allow.getBytes(StandardCharsets.US_ASCII));
        if (lumen) {   // a Lumen slot: placeholders in /system, no stock VNDK APEX, the files in lumen_blobs_a
            Blobs.Allow al = Blobs.parse(allow);
            Blobs.Collected c = new Blobs.Collected();
            c.set = al.set;
            for (Blobs.Line l : al.lines) { c.rels.add(l.rel); c.data.add(files.get(l.rel)); c.sources.add("test"); }
            byte[] tar = Blobs.image(c, 4 << 20);   // fits the 4 MiB lumen_blobs_a extent of the fake table
            Lp.Extent e = md.find("lumen_blobs_a").extents.get(0);
            try (RandomAccessFile r = new RandomAccessFile(sup, "rw")) { r.seek(e.targetData * 512); r.write(tar); }
            Files.write(new File(sysDir, "system/lib/libcodec2_soft_common.so").toPath(), new byte[0]);
            deleteStockVndk();
            Files.write(new File(venDir, "etc/audio_policy_configuration.xml").toPath(), "<lumen own policy/>".getBytes(StandardCharsets.US_ASCII));
        }

        Map<String, String> p = d.props;
        if (z9x()) {
            // getprop of a test Z9X on stock 6.15.58 (z9x-firmware-dump/info/props.txt) + the Z9X Lumen image
            p.put("ro.boot.xgimi.modelname", "G0082");
            p.put("ro.serialno", "TESTZ9X0001");
            p.put("ro.vendor.build.version.incremental", "v6.15.58");
            p.put("ro.vendor.build.fingerprint", "MediaTek/mt5877_an64_db/mt5877:14/UQ1A.240105.004.A1/xgimi02091218:user/test-keys");
            p.put("ro.vendor.xgimi.product.name", "Product_dapeng");
            p.put("ro.product.cpu.abilist64", "arm64-v8a");
            p.put("ro.lumen.version", "1.0.9");
            p.put("ro.lumen.image_family", "z9x");
            p.put("ro.lumen.gms", "0");
            p.put("ro.lumen.ota.manifest_url", "https://github.com/kmuradoff/lumen-os/releases/download/z9x/update-public-nogms.json");
            File cf = d.f(Profile.XGIMICONFIG + "/G0082/system.ini");
            cf.getParentFile().mkdirs();
            Files.write(cf.toPath(), "[G0082]\n".getBytes(StandardCharsets.US_ASCII));
            d.halKind = "aidl";
            d.running.put("vendor_a", venDir.getPath());   // the DSU Lumen runs on the stock vendor_a (/vendor): busy
        } else if (x50()) {
            p.put("ro.boot.xgimi.modelname", "G0111");
            p.put("ro.serialno", "TESTX500001");
            p.put("ro.lumen.device", "g0111");
            p.put("ro.lumen.image_family", "x50");
            p.put("ro.product.cpu.abilist64", "arm64-v8a");
            p.put("sys.lumen.eye", "1");    // org.lumen.x50.projector: stock eye-protection switch on
            // getprop of the G0111 dump (full_20261108_1335 info/getprop.txt): stock 1.2.64, product from the model's
            // xgimiconfig/G0111/system.ini; the one firmware build ships a config folder per model (G0111 and G0100 too, and
            // the overseas H0061 / H0062 / H0063 of the TITAN Noir line)
            p.put("ro.vendor.build.version.incremental", "v1.2.64");
            p.put("ro.vendor.xgimi.product.name", "Product_dianapro");
            p.put("ro.lumen.gms", "0");   // the Z9X 1.0.9 base's product prop, kept in every X50 image (no Google inside)
            for (String mc : new String[] {"G0111", "G0100", "G0112", "H0061", "H0062", "H0063"}) {
                File cf = d.f(Profile.XGIMICONFIG + "/" + mc + "/system.ini");
                cf.getParentFile().mkdirs();
                Files.write(cf.toPath(), ("[" + mc + "]\n").getBytes(StandardCharsets.US_ASCII));
            }
            d.halKind = "aidl";
            d.running.put("vendor_a", venDir.getPath());   // DSU Lumen runs on the stock vendor_a (/vendor): busy
        } else {
            // live HB (beta3 trial): DSU Lumen runs on the stock vendor_a as /vendor (through dm-verity: Mounts finds it)
            d.running.put("vendor_a", venDir.getPath());
            p.put("ro.boot.xgimi.modelname", "G0130");
            p.put("ro.serialno", "TESTHB0001");
            p.put("ro.lumen.device", "goat_elegant");
            p.put("ro.vendor.build.version.incremental", "v6.16.24");   // the LIVE row of Revisions
            p.put("ro.vendor.xgimi.product.name", "Product_dapengse");
            // the stock xgimiconfig of 6.17.12 ships a folder per model code (6.16.24: no G0148); the HB fake has all
            for (String mc : new String[] {"G0130", "G0118", "G0148"}) {
                File cf = d.f(Profile.XGIMICONFIG + "/" + mc + "/system.ini");
                cf.getParentFile().mkdirs();
                Files.write(cf.toPath(), ("[" + mc + "]\n").getBytes(StandardCharsets.US_ASCII));
            }
        }
        p.put("ro.gsid.image_running", "1");
        p.put("ro.boot.verifiedbootstate", "orange");
        p.put("ro.boot.slot_suffix", "_a");
        p.put("ro.boot.dynamic_partitions", "true");
        p.put("ro.virtual_ab.enabled", "true");
    }

    /** The GSI's copy in the running DSU system's VNDK APEX (HB fake): must never be collected. */
    byte[] gsiFoundation;

    /** the tree of the stock VNDK APEX (Z9X / X50: what its ext4 payload holds) and its APEX name */
    File stockApexDir;
    String vndkName;

    /** The stock VNDK APEX file of the Z9X / X50 fake (/system/apex/com.android.vndk.current.apex). */
    File stockApexFile() { return new File(root, "stock/system/system/apex/com.android.vndk.current.apex"); }

    /** Replaces the payload of the stock VNDK APEX file (Z9X / X50 fake). */
    void stockApexPayload(byte[] payload) throws IOException { Files.write(stockApexFile().toPath(), apexZip(vndkName, payload, false)); }

    /** Removes the stock VNDK APEX (the .apex file, or the flattened folder of the HB). */
    void deleteStockVndk() throws IOException {
        File f = new File(root, "stock/system/system/apex/com.android.vndk.current.apex");
        if (f.exists()) { Files.delete(f.toPath()); return; }
        File flat = new File(root, "stock/system/system/apex/com.android.vndk.current");
        Files.delete(new File(flat, "lib/libstagefright_foundation.so").toPath());
        Files.delete(new File(flat, "lib").toPath());
        Files.delete(new File(flat, "apex_manifest.pb").toPath());
        Files.delete(flat.toPath());
    }

    static byte[] apexZip(String name, byte[] payload, boolean capex) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            byte[] pb = manifestPb(name);
            z.setLevel(9);
            ZipEntry m = new ZipEntry("apex_manifest.pb");
            z.putNextEntry(m); z.write(pb); z.closeEntry();
            ZipEntry pl = new ZipEntry("apex_payload.img");
            pl.setMethod(ZipEntry.STORED);
            pl.setSize(payload.length); pl.setCompressedSize(payload.length);
            CRC32 c = new CRC32(); c.update(payload); pl.setCrc(c.getValue());
            z.putNextEntry(pl); z.write(payload); z.closeEntry();
        }
        if (!capex) return bo.toByteArray();
        ByteArrayOutputStream co = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(co)) {
            z.putNextEntry(new ZipEntry("apex_manifest.pb")); z.write(manifestPb(name)); z.closeEntry();
            z.putNextEntry(new ZipEntry("original_apex")); z.write(bo.toByteArray()); z.closeEntry();
        }
        return co.toByteArray();
    }

    /** apex_manifest.pb: field 1 name, field 2 version (varint), as apexer writes it */
    static byte[] manifestPb(String name) {
        byte[] n = name.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x10); o.write(0xa0); o.write(0x9c); o.write(0x01);   // version = 20000 first (order must not matter)
        o.write(0x0a); o.write(n.length); o.write(n, 0, n.length);
        return o.toByteArray();
    }

    /** sha256 of every by-name file, of misc and of super in pieces, for "nothing else changed" */
    Map<String, String> snapshot() throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        File[] fs = d.f("/dev/block/by-name").listFiles();
        Arrays.sort(fs);
        for (File f : fs) if (!f.getName().equals("super")) m.put(f.getName(), Bin.hex(Bin.sha256(Files.readAllBytes(f.toPath()))));
        m.put("system_gsi", Bin.hex(Bin.sha256(Files.readAllBytes(system.toPath()))));
        return m;
    }

    /** what a partition holds */
    byte[] read(String part) throws IOException { return Files.readAllBytes(d.f(d.byName(part)).toPath()); }

    /** the A/B block of the boot loader */
    Misc.Bcab slots() throws IOException { return Misc.decode(Arrays.copyOfRange(read("misc"), Misc.BCAB_OFFSET, Misc.BCAB_OFFSET + Misc.BCAB_SIZE)); }

    byte[] superBytes() throws IOException { return Files.readAllBytes(d.f(d.byName("super")).toPath()); }

    static void write(File f, byte[] b) throws IOException {
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); }
    }
}
