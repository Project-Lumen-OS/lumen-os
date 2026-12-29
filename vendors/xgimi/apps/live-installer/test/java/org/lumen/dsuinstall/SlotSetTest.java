// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.knowTheStep;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.refused;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.z9x;
import static org.lumen.dsuinstall.Installs.z9xAt;
import static org.lumen.dsuinstall.StockSet.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Ext4;

/**
 * The other slot after an update of the stock: super holds only the new build, but the other slot keeps the static partitions of the older
 * one. A whole other build of the same boot chain starts Lumen OS as it is and is never written. Everything else is copied over.
 */
@ExtendWith(FreshFolder.class)
final class SlotSetTest {
    @BeforeEach
    void theBuildsOfTheMadeUpImages() { StockBuilds.builds = builds(); }

    @AfterEach
    void theShippedBuilds() { StockBuilds.builds = StockBuilds.TABLE; }

    /** the real table names 6.15.19, 6.15.58 and 6.15.62 by their marks, one boot chain */
    @Test
    void theKnownBuilds() throws Exception {
        for (String v : BUILDS.keySet()) {
            assertWithMessage("chain " + v).that(StockBuilds.of("z9x", "G0082", v).chain).isEqualTo(StockBuilds.CHAIN);
            assertWithMessage("boot " + v).that(StockBuilds.versionOf("z9x", "G0082", "boot", fp(v))).isEqualTo(v);
            assertWithMessage("mboot " + v).that(StockBuilds.versionOf("z9x", "G0082", "mboot", BUILDS.get(v)[1])).isEqualTo(v);
        }
        assertWithMessage("unknown build").that(StockBuilds.versionOf("z9x", "G0082", "boot", StockBuilds.FP + "99999999" + StockBuilds.FP_END)).isNull();
        assertWithMessage("an MBoot id is no boot mark").that(StockBuilds.versionOf("z9x", "G0082", "boot", "01.01.251014")).isNull();
        assertWithMessage("a fingerprint is no MBoot mark").that(StockBuilds.versionOf("z9x", "G0082", "mboot", fp("6.15.19"))).isNull();
        assertWithMessage("another model").that(StockBuilds.versionOf("z9x", "G0130", "boot", fp("6.15.58"))).isNull();
        assertWithMessage("the HB has no marks").that(StockBuilds.versionOf("hb", "G0130", "boot", fp("6.15.58"))).isNull();
        assertWithMessage("another version is no known build").that(StockBuilds.of("z9x", "G0082", "6.15.70")).isNull();
        assertWithMessage("only xgimiconfig follows the vendor").that(Scenario.Z9X.vendorPaired.toString()).isEqualTo("[xgimiconfig]");
        assertWithMessage("other models keep the old rule").that(Scenario.HB.marks.isEmpty() && Scenario.X50.marks.isEmpty() && Scenario.X50MAX.marks.isEmpty()).isTrue();
    }

    /** AVB property descriptors and the kernel banner read from real-shaped images */
    @Test
    void theMarksAreReadFromTheImages() throws Exception {
        Scenario s = beside("6.15.19");
        assertWithMessage("boot fingerprint").that(SlotSet.read(s.d, Scenario.Z9X.marks.get(0), "_b")).isEqualTo(fp("6.15.19"));
        assertWithMessage("mboot id").that(SlotSet.read(s.d, Scenario.Z9X.marks.get(2), "_b")).isEqualTo("01.01.251014");
        try (Blk b = s.d.open(s.d.byName("boot_b"), false)) { assertWithMessage("banner after the decoy").that(Kernel.of(b).banner).isEqualTo(BANNER); }
        try (Blk b = s.d.open(s.d.byName("mboot_b"), false)) { assertWithMessage("no boot image").that(Kernel.of(b)).isNull(); }
    }

    /** the same build in both slots: only what differs is copied, and there is nothing to say about another build */
    @Test
    void theSameBuildInBothSlots() throws Exception {
        Scenario s = beside("6.15.58");
        for (String n : SET) s.put(s.d.byName(n + "_b"), s.read(n + "_a"));
        Plan p = plan(s);
        assertThat(failing(p)).isNull();
        assertThat(p.otherStock).isNull();
        assertThat(slotsetLine(p)).isNull();
        assertThat(p.copy).containsExactly("optee", "owl", "satf", "vbmeta_system", "xgimiconfig");
    }

    /** the older build in slot b keeps its whole boot chain, only the folder that belongs to the running vendor is copied */
    @Test
    void anOlderBuildKeepsItsBootChain() throws Exception {
        Plan p = install(beside("6.15.19"));
        assertThat(p.otherStock).isEqualTo("6.15.19");
        assertThat(p.copy).containsExactly("xgimiconfig");
        assertThat(p.kept).containsExactly("optee", "owl", "satf", "vbmeta_system");
        assertThat(slotsetLine(p)).startsWith(Check.OK + " slot b holds stock 6.15.19, the running stock is 6.15.58");
    }

    /** the first boot stage of the older build stays with its chain, so nobody asks for the step that would write it */
    @Test
    void theFirstStageStaysWithItsChain() throws Exception {
        Scenario s = beside("6.15.19");
        s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(s.random(s.firstStage.length)));
        Plan p = install(s);
        assertThat(p.otherStock).isEqualTo("6.15.19");
        assertThat(p.kept).containsExactly("optee", "owl", "satf", "vbmeta_system", "rom_emmc_boot");
        for (String e : s.d.events) assertThat(e).doesNotContain("rom_emmc_boot");
    }

    /** a chain that is copied takes the first boot stage of the running slot along, as the last one, or the install is refused */
    @Test
    void aCopiedChainTakesTheFirstStageAlong() throws Exception {
        Scenario s = beside("6.15.19");
        s.d.edit(st -> { st.slots[1].tries = 0; st.slots[1].successful = 0; st.raw = Misc.encode(st); return st; });
        s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(s.random(s.firstStage.length)));
        refused(s, "slots", "not one whose code was read");
        knowTheStep();
        Plan p = install(s);
        assertThat(p.otherStock).isNull();
        assertThat(p.copy).containsAtLeast("boot", "mboot", "rom_emmc_boot").inOrder();
        assertThat(p.copy.get(p.copy.size() - 1)).isEqualTo("rom_emmc_boot");
        assertThat(Arrays.copyOf(s.read("rom_emmc_boot_b"), s.firstStage.length)).isEqualTo(s.firstStage);
    }

    @Test
    void aNewerBuildOfTheChain() throws Exception { assertThat(plan(beside("6.15.62")).otherStock).isEqualTo("6.15.62"); }

    /** the boot record says that slot b cannot start: a copy or an update was cut there, whatever its partitions say */
    @Test
    void anUnbootableSlotIsNeverKept() throws Exception {
        Scenario s = beside("6.15.19");
        s.d.edit(st -> { st.slots[1].tries = 0; st.slots[1].successful = 0; st.raw = Misc.encode(st); return st; });
        Plan p = install(s);
        assertThat(p.otherStock).isNull();
        assertThat(p.kept).isEmpty();
        assertThat(slotsetLine(p)).isNull();
        assertThat(p.copy).containsAtLeast("boot", "dtbo", "mboot", "optee", "xgimiconfig");
    }

    /** a slot that has started once is whole without tries left, and one with tries is whole before its first start */
    @Test
    void aSlotThatCanStartIsWhole() throws Exception {
        for (int[] now : new int[][] {{0, 1}, {1, 0}}) {
            Scenario s = beside("6.15.19");
            s.d.edit(st -> { st.slots[1].tries = now[0]; st.slots[1].successful = now[1]; st.raw = Misc.encode(st); return st; });
            assertWithMessage("tries " + now[0]).that(plan(s).otherStock).isEqualTo("6.15.19");
        }
    }

    /** the same build in another packaging (bytes differ, marks equal): copied, never kept (a cut copy reads the same) */
    @Test
    void theSameBuildInOtherBytesIsCopied() throws Exception {
        Scenario s = beside("6.15.58");
        set(s, "_b", "6.15.58", null, BANNER);        // other random bytes around the same marks
        Plan p = plan(s);
        assertWithMessage("check " + p.checks).that(p.ok()).isTrue();
        assertWithMessage("no other build").that(p.otherStock).isNull();
        for (String n : new String[] {"boot", "optee", "xgimiconfig"}) assertWithMessage(n + " copied: " + p.copy).that(p.copy.contains(n)).isTrue();
        assertWithMessage("nothing kept").that(p.kept).isEmpty();
    }

    @Test
    void anUnknownBuildIsCopied() throws Exception {
        Scenario s = beside("6.15.19");
        s.put(s.d.byName("boot_b"), boot(StockBuilds.FP + "07010101" + StockBuilds.FP_END, BANNER, s));
        refusedSet(s, "boot_b is no stock build");
    }

    /** a boot without a fingerprint, an MBoot without its id, an ext4 that cannot be read */
    @Test
    void aPartitionWithoutAMarkIsCopied() throws Exception {
        Scenario s = beside("6.15.19");
        s.put(s.d.byName("boot_b"), withFooter(new byte[4096], PART, "com.android.build.boot.os_version", "14"));
        refusedSet(s, "unfinished: boot");   // a boot without its header reads like a cut copy (its first 4 KiB zero)
        s = beside("6.15.19");
        s.put(s.d.byName("mboot_b"), s.random(PART));
        refusedSet(s, "mboot_b");
        s = beside("6.15.19");
        s.put(s.d.byName("tvservice_b"), s.random(EXT4));
        refusedSet(s, "no ext4");
    }

    /** one partition of 6.15.58 in a set of 6.15.19 */
    @Test
    void aMixOfBuildsIsCopied() throws Exception {
        for (String part : SET) {
            Scenario s = beside("6.15.19", parts(part, "6.15.58"), BANNER);
            refusedSet(s, "mixes stock builds");
        }
    }

    @Test
    void anotherKernelIsCopied() throws Exception {
        Scenario s = beside("6.15.19", null, BANNER.replace("g6af14f615a75", "g0000000000aa"));
        refusedSet(s, "the kernel of boot_b is not the running kernel build: it is release 5.15.167-android14-11-g0000000000aa-dirty, the running kernel is 5.15.167-android14-11-g6af14f615a75-dirty (boot_b 5.15.167-android14-11-g0000000000aa-dirty #1 SMP");
    }

    /** a compressed kernel has no banner that can be read */
    @Test
    void aKernelThatCannotBeReadIsCopied() throws Exception {
        Scenario s = beside("6.15.19", null, BANNER.replace("Linux version ", "Linux versioX "));
        refusedSet(s, "is not the running kernel build");
    }

    @Test
    void anotherBootChainIsCopied() throws Exception {
        List<StockBuilds.Build> other = new ArrayList<>();
        for (StockBuilds.Build b : builds())
            other.add(b.version.equals("6.15.19") ? new StockBuilds.Build(b.profile, b.model, b.version, "another chain", b.marks) : b);
        StockBuilds.builds = other;
        refusedSet(beside("6.15.19"), "does not share the boot chain");
    }

    /** the vendor says 6.15.58, but the partitions beside it are of another build */
    @Test
    void theRunningSlotHasToBeTheRunningBuild() throws Exception {
        Scenario s = beside("6.15.19");
        set(s, "_a", "6.15.62", null, BANNER);       // vendor says 6.15.58, its own set says 6.15.62
        refusedSet(s, "of the running stock is stock 6.15.62");
        s = beside("6.15.19");
        set(s, "_a", "6.15.58", parts("bootdata", "6.15.19"), BANNER);
        refusedSet(s, "bootdata_a of the running stock is stock 6.15.19");
    }

    /** by-name nodes are 0 bytes long to Java (as on Android): the ext4 marks read through the device's size */
    @Test
    void theSizeComesFromTheDevice() throws Exception {
        Scenario s = beside("6.15.19");
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(s.d.file(s.d.byName("tvconfig_b")), "r")) {
            assertWithMessage("the fake hands out a by-name node like Android does").that(r.length()).isEqualTo(0L);
        }
        assertWithMessage("tvconfig_b").that(SlotSet.read(s.d, Scenario.Z9X.marks.get(3), "_b")).isEqualTo(Bin.hex(Bin.sha256(mappingOf("6.15.19"))));
        assertWithMessage("tvservice_a").that(SlotSet.read(s.d, Scenario.Z9X.marks.get(4), "_a")).isEqualTo(Bin.hex(Bin.sha256(directfbOf("6.15.58"))));
        assertWithMessage("bootdata_b").that(SlotSet.read(s.d, Scenario.Z9X.marks.get(5), "_b")).isEqualTo(Bin.hex(Bin.sha256(mappingOf("6.15.19"))));
    }

    /** a partition whose mark cannot be read is named by the sha256 of all of it */
    @Test
    void aKnownPartitionNeedsNoMark() throws Exception {
        Scenario s = beside("6.15.19");
        byte[] odd = squash(s, EXT4);
        s.put(s.d.byName("tvconfig_b"), odd);
        known(() -> {
            Plan p = plan(s);
            assertWithMessage("check " + p.checks).that(p.ok()).isTrue();
            assertWithMessage("build").that(p.otherStock).isEqualTo("6.15.19");
            SlotPart x = p.parts.get("tvconfig_b");
            assertWithMessage("tvconfig_b by its sha256").that(x.version).isEqualTo("6.15.19");
            assertWithMessage("via " + x.via).that(x.via.startsWith("sha256 of the whole partition (test)")).isTrue();
            assertWithMessage("format").that(x.format).isEqualTo("squashfs");
        }, known("G0082", "tvconfig", odd.length, sha(odd, odd.length), "6.15.19"));
    }

    /** the boot loader of an update is shorter than its partition: its first bytes name it */
    @Test
    void anImageShorterThanItsPartition() throws Exception {
        Scenario s = beside("6.15.19");
        byte[] odd = squash(s, EXT4);
        s.put(s.d.byName("tvservice_b"), odd);
        int img = EXT4 / 2 + 4096 * 3 + 512;
        known(() -> {
            Plan p = plan(s);
            assertWithMessage("check " + p.checks).that(p.ok()).isTrue();
            SlotPart x = p.parts.get("tvservice_b");
            assertWithMessage("tvservice_b by the sha256 of its first bytes").that(x.version).isEqualTo("6.15.19");
            assertWithMessage("via " + x.via).that(x.via.startsWith("sha256 of its first " + img + " bytes")).isTrue();
        }, known("G0082", "tvservice", 4096, sha(odd, 4095), "6.15.62"), known("G0082", "tvservice", img, sha(odd, img), "6.15.19"));
    }

    /** the running slot too, when its own mark cannot be read */
    @Test
    void theRunningSlotByItsKnownBytes() throws Exception {
        Scenario s = beside("6.15.19");
        byte[] odd = squash(s, EXT4);
        s.put(s.d.byName("bootdata_a"), odd);
        known(() -> {
            Plan p = plan(s);
            assertWithMessage("check " + p.checks).that(p.ok()).isTrue();
            assertWithMessage("running bootdata").that(p.parts.get("bootdata_a").version).isEqualTo("6.15.58");
        }, known("G0082", "bootdata", odd.length, sha(odd, odd.length), "6.15.58"));
    }

    /** a build that never was an update is known by its bytes and has a date for a name; one partition without a row, and it is unknown */
    @Test
    void aFactoryBuildByItsKnownBytes() throws Exception {
        Scenario s = beside("6.15.19");
        List<KnownParts.Row> rs = new ArrayList<>();
        for (String n : SET) {
            byte[] img = n.equals("boot") ? boot(StockBuilds.FP + "10210640" + StockBuilds.FP_END, BANNER, s)
                    : n.equals("dtbo") ? dtbo(StockBuilds.FP + "10210640" + StockBuilds.FP_END, s)
                    : n.equals("mboot") ? mboot("01.01.251021", s)
                    : n.equals("tvservice") ? ext4(DIRECTFB, directfbOf("2025-10-21")) : ext4(MAPPING, mappingOf("2025-10-21"));
            s.put(s.d.byName(n + "_b"), img);
            rs.add(known("G0082", n, img.length, sha(img, img.length), StockBuilds.FACTORY_251021));
        }
        known(() -> {
            Plan p = plan(s);
            assertWithMessage("check " + p.checks).that(p.ok()).isTrue();
            assertWithMessage("slot b's build by its name").that(p.otherStock).isEqualTo(StockBuilds.FACTORY_251021);
            assertWithMessage("copied (the vendor's config)").that(p.copy.toString()).isEqualTo("[xgimiconfig]");
            for (String n : SET) assertWithMessage(n + "_b by its sha256").that(p.parts.get(n + "_b").via.startsWith("sha256 of the whole partition")).isTrue();
        }, rs.toArray(new KnownParts.Row[0]));
        known(() -> refusedSet(s, "boot_b is no stock build of the G0082 known here (its mark "), rs.subList(1, rs.size()).toArray(new KnownParts.Row[0]));
    }

    /** a row of another model, of another length, of another partition or with another digest does not count */
    @Test
    void aPartitionInNoTable() throws Exception {
        Scenario s = beside("6.15.19");
        byte[] odd = squash(s, EXT4);
        s.put(s.d.byName("tvconfig_b"), odd);
        String sh = sha(odd, odd.length);
        known(() -> refusedSet(s, "tvconfig_b is no stock build of the G0082 known here (its mark cannot be read: no ext4 filesystem, its sha256 "
                + sh.substring(0, 16) + " is in no table of known images)"),
                known("G0130", "tvconfig", odd.length, sh, "6.15.19"), known("G0082", "tvconfig", odd.length + 4096L, sh, "6.15.19"),
                known("G0082", "bootdata", odd.length, sh, "6.15.19"), known("G0082", "tvconfig", odd.length, sha(odd, odd.length - 1), "6.15.19"));
        Scenario r = beside("6.15.19");
        r.put(r.d.byName("tvservice_a"), squash(r, EXT4));
        known(() -> refusedSet(r, "what tvservice_a of the running stock is cannot be told: its mark cannot be read: no ext4 filesystem"));
    }

    /** the report has a PART line per compared partition and slot (size, sha256, first 4 KiB, format, build) */
    @Test
    void theReportNamesEveryPartition() throws Exception {
        Scenario s = beside("6.15.19");
        assertWithMessage("check rc").that(run(s, "check", null)).isEqualTo(0);
        reportComplete(s);
        Map<String, String> l = partLines(s);
        assertWithMessage("boot_a " + l.get("boot_a").substring(0, 300)).that(l.get("boot_a").contains(" format=android boot image v2 + AVB footer version=6.15.58 via=mark " + fp("6.15.58"))).isTrue();
        assertWithMessage("dtbo_b").that(l.get("dtbo_b").contains(" format=dtbo table + AVB footer version=6.15.19 via=mark ")).isTrue();
        assertWithMessage("mboot_b").that(l.get("mboot_b").contains(" format=raw (starts ") && l.get("mboot_b").contains(" version=6.15.19 via=mark 01.01.251014")).isTrue();
        assertWithMessage("tvconfig_b " + l.get("tvconfig_b").substring(0, 300)).that(l.get("tvconfig_b").contains(" format=ext4 (4096-byte blocks, 512 blocks, incompat 0x")).isTrue();
        assertWithMessage("tvservice_a").that(l.get("tvservice_a").contains(" version=6.15.58 via=mark ")).isTrue();
        assertWithMessage("xgimiconfig_b has no mark and no known sha256").that(l.get("xgimiconfig_b").contains(" version=? via=its sha256 ")).isTrue();
    }

    /** the partition that nobody knows says why */
    @Test
    void theReportOfACopyNamesTheUnknownOne() throws Exception {
        Scenario s = beside("6.15.19");
        s.put(s.d.byName("tvconfig_b"), squash(s, EXT4));
        assertWithMessage("check rc (the set is copied)").that(run(s, "check", null)).isEqualTo(0);
        reportComplete(s);
        String l = partLines(s).get("tvconfig_b");
        assertWithMessage("tvconfig_b " + l.substring(0, 300)).that(l.contains(" format=squashfs version=? via=its mark cannot be read: no ext4 filesystem, its sha256 ")).isTrue();
    }

    private interface Write { void on(byte[] head); }

    /** the format of a partition of which only the first {@code n} bytes are there, with these written */
    private static String format(int n, Write w) {
        byte[] all = new byte[4096];
        w.on(all);
        return SlotPart.format(Arrays.copyOf(all, n), new byte[0]);
    }

    private static Write text(String magic) { return h -> System.arraycopy(magic.getBytes(StandardCharsets.US_ASCII), 0, h, 0, magic.length()); }

    /** the format in the report, from the first 4 KiB and the footer; a partition that ends inside of a header is never read past its end */
    @Test
    void theFormatOfAPartition() {
        Write ext4 = h -> {
            Bin.put16le(h, 1024 + 0x38, Ext4.MAGIC);
            Bin.put32le(h, 1024 + 0x18, 2);
            Bin.put32le(h, 1024 + 0x04, 40960);
            Bin.put32le(h, 1024 + 0x60, 0x2c2);
        };
        assertThat(format(1124, ext4)).isEqualTo("ext4 (4096-byte blocks, 40960 blocks, incompat 0x2c2)");
        assertThat(format(1124, h -> { ext4.on(h); Bin.put32le(h, 1024 + 0x18, 6); })).startsWith("ext4 (65536-byte blocks, ");
        assertThat(format(1124, h -> { ext4.on(h); Bin.put32le(h, 1024 + 0x18, 7); })).startsWith("ext4 (40960 blocks, ");
        Write boot = h -> { text("ANDROID!").on(h); Bin.put32le(h, 40, 4); };
        Object[][] formats = {{44, boot, "android boot image v4"}, {8, text("VNDRBOOT"), "android vendor boot image"}, {4, (Write) h -> Bin.put32be(h, 0, 0xd7b7ab1eL), "dtbo table"},
                {4, text("AVB0"), "vbmeta"}, {4, (Write) h -> Bin.put32le(h, 0, 0xED26FF3AL), "android sparse image"}, {4, text("hsqs"), "squashfs"},
                {1028, (Write) h -> Bin.put32le(h, 1024, 0xE0F5E1E2L), "erofs"}, {1028, (Write) h -> Bin.put32le(h, 1024, 0xF2F52010L), "f2fs"}};
        for (Object[] x : formats) {
            assertThat(format(4096, (Write) x[1])).isEqualTo(x[2]);
            assertThat(format((Integer) x[0], (Write) x[1])).isEqualTo(x[2]);
            assertThat(format((Integer) x[0] - 1, (Write) x[1])).isNotEqualTo(x[2]);
        }
        assertThat(format(1123, ext4)).startsWith("raw (starts 0000000000000000)");
        assertThat(format(4096, h -> { })).isEqualTo("zeros (first 4096 bytes)");
        assertThat(format(0, h -> { })).isEqualTo("zeros (first 0 bytes)");
        assertThat(format(4096, h -> h[1] = 4)).isEqualTo("raw (starts 0004000000000000)");
        assertThat(format(3, h -> h[1] = 4)).isEqualTo("raw (starts 000400)");
        byte[] foot = Arrays.copyOf("AVBf".getBytes(StandardCharsets.US_ASCII), 64);
        assertThat(SlotPart.format(new byte[4096], foot)).isEqualTo("zeros (first 4096 bytes) + AVB footer");
    }

    /** the digests of a partition and of its first bytes, over more than one piece of the reader */
    @Test
    void theDigestsOfAPartition() throws Exception {
        Scenario s = z9x();
        byte[] x = s.random((5 << 19) + 4099);
        s.put(s.d.byName("mboot_b"), x);
        List<Long> cuts = Arrays.asList(1L, 4096L, (1L << 20) - 1, 1L << 20, (1L << 20) + 1, 2L << 20, x.length - 1L, (long) x.length, x.length + 1L);
        SlotPart p = SlotPart.read(s.d, "mboot", "_b", cuts);
        assertThat(p.sha256).isEqualTo(sha(x, x.length));
        assertThat(p.head).isEqualTo(Arrays.copyOf(x, 4096));
        assertThat(p.prefix.keySet()).containsExactlyElementsIn(cuts.subList(0, 8));
        for (long cut : cuts.subList(0, 8)) assertWithMessage("" + cut).that(p.prefix.get(cut)).isEqualTo(sha(x, (int) cut));
        // shorter than the first 4 KiB, and than a footer
        byte[] tiny = "AVBf".getBytes(StandardCharsets.US_ASCII);
        for (int n : new int[] {63, 64}) {
            s.put(s.d.byName("mboot_b"), Arrays.copyOf(tiny, n));
            assertThat(SlotPart.read(s.d, "mboot", "_b", cuts.subList(0, 1)).format).isEqualTo("raw (starts 4156426600000000)" + (n == 64 ? " + AVB footer" : ""));
        }
    }

    /** the id of the boot loader is found wherever it is, also across two pieces of the reader and at the very end */
    @Test
    void theIdOfTheBootLoader() throws Exception {
        Scenario s = z9x();
        SlotMark m = Scenario.Z9X.marks.get(2);
        byte[] text = (m.key + "01.01.251014").getBytes(StandardCharsets.US_ASCII);
        int size = (2 << 20) + 100;
        for (int at : new int[] {0, 5, (1 << 20) - text.length, (1 << 20) - m.key.length(), (1 << 20) - m.key.length() + 1, (1 << 20) - 1, 1 << 20, size - text.length}) {
            byte[] x = new byte[size];
            Arrays.fill(x, (byte) '=');
            System.arraycopy(text, 0, x, at, text.length);
            s.put(s.d.byName("mboot_b"), x);
            assertWithMessage("at " + at).that(SlotSet.read(s.d, m, "_b")).isEqualTo("01.01.251014");
        }
        // the key is there and nothing behind it, or it is cut at the end
        for (int n : new int[] {m.key.length(), m.key.length() - 1}) {
            byte[] x = new byte[size];
            System.arraycopy(text, 0, x, size - n, n);
            s.put(s.d.byName("mboot_b"), x);
            assertThat(assertThrows(java.io.IOException.class, () -> SlotSet.read(s.d, m, "_b"))).hasMessageThat().isEqualTo("no " + m.key + " in it");
        }
        // as many characters as such an id may have
        byte[] x = new byte[size];
        System.arraycopy((m.key + "a".repeat(70)).getBytes(StandardCharsets.US_ASCII), 0, x, 9, m.key.length() + 70);
        s.put(s.d.byName("mboot_b"), x);
        assertThat(SlotSet.read(s.d, m, "_b")).isEqualTo("a".repeat(64));
        assertThat(SlotSet.cut(null) + SlotSet.cut("b".repeat(120)) + SlotSet.cut("c".repeat(121))).isEqualTo("none" + "b".repeat(120) + "c".repeat(120) + "...");
    }

    private static SlotSet.Verdict judged(Scenario s, Profile pr, String running) { return SlotSet.judge(s.d, pr, "G0082", running, "_a", "_b"); }

    /** the rule on its own: whatever cannot be read or compared is a no, never a yes */
    @Test
    void whatCannotBeComparedIsNoKnownBuild() throws Exception {
        Scenario s = beside("6.15.19");
        assertThat(judged(s, Scenario.Z9X, "6.15.58").version).isEqualTo("6.15.19");
        assertThat(judged(s, Scenario.HB, "6.15.58").refusal).isEqualTo("the running stock 6.15.58 has no known boot chain to compare slot b with");
        assertThat(judged(s, Scenario.Z9X, "").refusal).isEqualTo("the running stock of unknown version has no known boot chain to compare slot b with");
        for (String slot : new String[] {"_a", "_b"})
            for (String n : new String[] {"boot", "tvservice"}) {
                Scenario r = beside("6.15.19");
                Files.delete(r.d.f(r.d.byName(n + slot)).toPath());
                SlotSet.Verdict v = judged(r, Scenario.Z9X, "6.15.58");
                assertThat(v.version).isNull();
                assertThat(v.refusal).isEqualTo("what " + n + slot + (slot.equals("_a") ? " of the running stock" : "") + " is cannot be read: " + n + slot + " is missing");
            }
        // read once for the report, then gone: the kernels cannot be compared
        Map<String, SlotPart> parts = new LinkedHashMap<>();
        for (String n : SET) for (String slot : new String[] {"_a", "_b"}) parts.put(n + slot, SlotPart.of(s.d, Scenario.Z9X, "G0082", n, slot));
        Files.delete(s.d.f(s.d.byName("boot_b")).toPath());
        assertThat(SlotSet.judge(s.d, Scenario.Z9X, "G0082", "6.15.58", "_a", "_b", parts).refusal).startsWith("the kernels of boot_a and boot_b cannot be read: ");
    }

    /** the real table of known images: the six parts of 6.15.19, 6.15.58 and 6.15.62 from the official OTAs and two real units */
    @Test
    void theTableOfKnownPartitions() throws Exception {
        assertWithMessage("rows").that(KnownParts.TABLE.size()).isEqualTo(37);
        for (KnownParts.Row r : KnownParts.TABLE) {
            assertWithMessage("row " + r).that(r.sha256.matches("[0-9a-f]{64}") && r.bytes > 0).isTrue();
            StockBuilds.Build b = StockBuilds.of(r.profile, r.model, r.version);
            assertWithMessage("a known build of the chain " + r).that(b != null && StockBuilds.CHAIN.equals(b.chain)).isTrue();
            assertWithMessage("a part of the set " + r).that(Arrays.asList(SET).contains(r.part)).isTrue();
        }
        for (String v : BUILDS.keySet())
            for (String n : SET) {
                int ota = 0;
                for (KnownParts.Row r : KnownParts.TABLE) if (r.version.equals(v) && r.part.equals(n) && r.source.equals(KnownParts.OTA)) ota++;
                assertWithMessage("the OTA row of " + n + " " + v).that(ota).isEqualTo(1);
            }
        assertWithMessage("the factory build of 2025-10-21 is found by its name").that(StockBuilds.of("z9x", "G0082", StockBuilds.FACTORY_251021).chain).isEqualTo(StockBuilds.CHAIN);
        assertWithMessage("never a running stock").that(Revisions.lookup("z9x", "G0082", StockBuilds.FACTORY_251021).verdict).isEqualTo(RevisionVerdict.REFUSE);
        assertWithMessage("a date alone is no name").that(StockBuilds.of("z9x", "G0082", "2025-10-21")).isNull();
        for (KnownParts.Row a : KnownParts.TABLE)
            for (KnownParts.Row b : KnownParts.TABLE)
                assertWithMessage("one sha256 names one build: " + a + " / " + b).that(a == b || !a.sha256.equals(b.sha256) || a.version.equals(b.version)).isTrue();
        for (String src : new String[] {KnownParts.DUMP_62, KnownParts.UNIT_58, KnownParts.UNIT_A251021}) {
            List<String> got = new ArrayList<>();
            for (KnownParts.Row r : KnownParts.TABLE) if (r.source.equals(src)) got.add(r.part);
            assertWithMessage("the whole set of " + src).that(got.toString()).isEqualTo(Arrays.toString(SET));
        }
        assertWithMessage("the OTA MBoot images are shorter than the partition").that(KnownParts.cuts("z9x", "G0082", "mboot", 10485760).toString()).isEqualTo("[7180288, 7188480]");
        assertWithMessage("tvconfig images fill the partition").that(KnownParts.cuts("z9x", "G0082", "tvconfig", 167772160)).isEmpty();
    }

    @Test
    void randomBytesAreNoBuild() throws Exception {
        Scenario s = z9x();
        s.put(s.d.byName("boot_b"), s.random(Scenario.PART));
        refusedSet(s, "boot");
    }

    /** a Z9X of a user: an update of the stock runs from slot b, and slot a holds the build of the factory. Its leftovers in super go too */
    @Test
    void anInstallIntoTheFirstSlotAfterAnUpdate() throws Exception {
        Scenario s = z9xAt("6.15.58");
        Updates.runOnB(s);
        Updates.useHead(s, Updates.afterOtas(64, 1), 1);
        set(s, "_b", "6.15.58", null, USER_BANNER_B);
        set(s, "_a", "6.15.19", null, USER_BANNER_A);
        Plan p = install(s);
        assertThat(p.t).isEqualTo("_a");
        assertThat(p.otherStock).isEqualTo("6.15.19");
        assertThat(slotsetLine(p)).contains("(slot a: " + FACTORY_STAMP + ")");
        assertThat(p.copy).containsExactly("xgimiconfig");
        assertThat(p.lp.cleared).containsExactly("system_b-cow", "vendor_b-cow");
    }

}
