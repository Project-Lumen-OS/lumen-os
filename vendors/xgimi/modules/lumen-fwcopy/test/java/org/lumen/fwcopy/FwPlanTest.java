// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.fwcopy;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.fwcopy.Projector.HEAD;
import static org.lumen.fwcopy.Projector.KEEPS_MBOOT;
import static org.lumen.fwcopy.Projector.MODEL;
import static org.lumen.fwcopy.Projector.SMALL;
import static org.lumen.fwcopy.Projector.STAGE;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What the installer finds out before it asks the user: which firmware differs between the halves, and whether it may be copied. Nothing is written. */
final class FwPlanTest {
    /** Why this projector is refused, null: it is not. */
    private static String refused(Projector p) throws IOException {
        FwPlan plan = p.plan();
        assertThat(p.touchedNothing()).isTrue();
        if (plan.refusal != null) {
            Map<String, String> before = p.hashes();
            FwResult r = p.copy.run(plan, Mode.REAL, true);
            assertThat(r.toString()).isEqualTo("stopped at plan: " + plan.refusal + " (nothing was written)");
            assertThat(p.hashes()).isEqualTo(before);
            assertThat(p.touchedNothing()).isTrue();
        }
        return plan.refusal;
    }

    @ParameterizedTest
    @ValueSource(strings = {"_a", "_b"})
    void theSameFirmwareNeedsNoCopy(String running) throws IOException {
        Projector p = new Projector(MODEL, running);
        FwPlan plan = p.plan();
        assertThat(plan.toCopy()).isEmpty();
        assertThat(plan.refusal).isNull();
        FwResult r = p.copy.run(plan, Mode.REAL, false);                           // so nobody is asked
        assertThat(r.verified).isTrue();
        assertThat(r.written).isFalse();
        assertThat(r.toString()).isEqualTo("verified: nothing to copy");
        assertThat(p.lines).containsExactly("the XGIMI files are the same in both halves: nothing to copy");
        assertThat(p.touchedNothing()).isTrue();
    }

    @Test
    void aReportSaysEachPartitionOfBothHalves() throws IOException {
        Projector p = new Projector(MODEL, "_a", "xgimiconfig", "boot", "rom_emmc_boot", "vbmeta");
        p.zeroHead("boot_b");
        FwPlan plan = p.plan();
        assertThat(plan.copyNames()).containsExactly("boot", "xgimiconfig", "rom_emmc_boot").inOrder();
        assertThat(plan.fenced()).containsExactly("boot");
        Map<String, String> h = p.hashes();
        String file = Projector.sha(p.stage()), other = Projector.sha(Arrays.copyOf(p.parts.get("rom_emmc_boot_b"), Projector.STAGE_BYTES));
        assertThat(plan.report()).containsExactly(
                "FW\tboot\tunfinished\t1056768\tboot_a=" + h.get("boot_a") + "\tboot_b=" + h.get("boot_b"),
                "FW\tdtbo\tsame\t8192\tdtbo_a=" + h.get("dtbo_a") + "\tdtbo_b=" + h.get("dtbo_a"),
                "FW\tmboot\tsame\t8192\tmboot_a=" + h.get("mboot_a") + "\tmboot_b=" + h.get("mboot_a"),
                "FW\toptee\tsame\t8192\toptee_a=" + h.get("optee_a") + "\toptee_b=" + h.get("optee_a"),
                "FW\txgimiconfig\tcopy\t8192\txgimiconfig_a=" + h.get("xgimiconfig_a") + "\txgimiconfig_b=" + h.get("xgimiconfig_b"),
                "FW\trom_emmc_boot\tcopy\t12588\t/vendor/bin/rom_emmc_boot.bin=" + file + "\trom_emmc_boot_b=" + other + "\trom_emmc_boot_a=" + h.get("rom_emmc_boot_a")).inOrder();
        assertThat(plan.part("optee").bytes).isEqualTo(SMALL);
        assertThat(plan.part("vbmeta")).isNull();
    }

    /** The user allows this very copy, so its number changes with every byte. */
    @Test
    void theNumberOfAPlanIsThatOfItsBytes() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot");
        String id = p.plan().id();
        assertThat(id).matches("[0-9a-f]{64}");
        assertThat(p.plan().id()).isEqualTo(id);
        for (String part : new String[] {"boot_a", "boot_b", "optee_b", "rom_emmc_boot_a", "rom_emmc_boot_b"}) {
            p.flip(part, 9);
            assertWithMessage(part).that(p.plan().id()).isNotEqualTo(id);
            p.flip(part, 9);
        }
        assertThat(p.plan().id()).isEqualTo(id);
        assertThat(p.plan("boot").id()).isNotEqualTo(id);
        assertThat(p.copy.plan(p.set(), "_b", "_a", Collections.emptyMap()).id()).isNotEqualTo(id);
        String refused = new FwPlan("_a", "_b", p.plan().parts, "a reason").id();
        assertThat(refused).isNotEqualTo(id);
        assertThat(new FwPlan("_a", "_b", p.plan().parts, "another reason").id()).isNotEqualTo(refused);
    }

    /** The check of the installer has read the big partitions already. */
    @Test
    void aPartitionThatWasReadIsNotReadAgain() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot");
        FwPlan plan = p.copy.plan(p.set(), "_a", "_b", p.hashes());
        assertThat(p.reads.get("boot_a")).isEqualTo(1);                            // its first 4 KiB
        assertThat(p.reads.get("boot_b")).isEqualTo(1);
        assertThat(plan.id()).isEqualTo(p.plan().id());
        assertThat(p.reads.get("boot_a")).isEqualTo(3);
        assertThat(p.copy.plan(p.set(), "_a", "_b", Map.of("boot_a", "x", "boot_b", "x")).copyNames()).isEmpty();
    }

    // ------------------------------------------------------------------ refused
    @Test
    void halvesThatDoNotFitAreRefused() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot");
        p.parts.put("dtbo_b", new byte[SMALL + HEAD]);
        assertThat(refused(p)).isEqualTo("dtbo_a and dtbo_b differ in size (8192 and 12288 bytes)");
        for (int odd : new int[] {HEAD + 7, HEAD - 1}) {
            p = new Projector(MODEL, "_a", "boot");
            for (String half : new String[] {"dtbo_a", "dtbo_b"}) p.parts.put(half, Arrays.copyOf(p.parts.get(half), odd));
            assertThat(refused(p)).isEqualTo("dtbo: " + odd + " bytes is no whole number of 4 KiB blocks");
        }
        for (String half : new String[] {"dtbo_a", "dtbo_b"}) p.parts.put(half, new byte[0]);
        assertThat(refused(p)).isEqualTo("dtbo: 0 bytes is no whole number of 4 KiB blocks");
        for (String half : new String[] {"dtbo_a", "dtbo_b"}) p.parts.put(half, Arrays.copyOf(new byte[] {1}, HEAD));
        assertThat(refused(p)).isNull();
    }

    /** No file of XGIMI begins so. It is a half that nobody has finished. */
    @Test
    void anUnfinishedRunningHalfIsNoSource() throws IOException {
        Projector p = new Projector(MODEL, "_a");
        p.zeroHead("boot_a");
        assertThat(refused(p)).isEqualTo("boot_a of the running half starts with 4 KiB of zeros: it is no whole XGIMI file, nothing is copied from it");
        p.parts.get("boot_a")[HEAD - 1] = 1;
        assertThat(refused(p)).isNull();
    }

    /** And only the first reason is said. */
    @Test
    void aMissingHalfIsRefused() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot");
        p.parts.remove("optee_b");
        p.parts.put("dtbo_b", new byte[SMALL + HEAD]);
        assertThat(refused(p)).isEqualTo("optee of the XGIMI set is not in both halves on this projector");
        assertThat(p.plan().part("optee")).isNull();
        Projector q = new Projector(MODEL, "_a");
        q.parts.remove("rom_emmc_boot_b");
        assertThat(refused(q)).isEqualTo("rom_emmc_boot of the XGIMI set is not in both halves on this projector");
        for (String gone : new String[] {"boot_a", "boot_b", "rom_emmc_boot_a", "rom_emmc_boot_b"}) {
            Projector late = new Projector(MODEL, "_a");
            FwSet set = late.set();
            late.parts.remove(gone);
            assertThrows(IOException.class, () -> late.copy.plan(set, "_a", "_b", Collections.emptyMap()));
        }
    }

    @Test
    void aHalfIsNotCopiedOntoItself() {
        Projector p = new Projector(MODEL, "_a");
        for (String[] halves : new String[][] {{"_a", "_a"}, {"_b", "_b"}, {"_c", "_a"}, {"_a", ""}, {"_a", null}}) {
            assertThrows(IllegalArgumentException.class, () -> p.copy.plan(p.set(), halves[0], halves[1], Collections.emptyMap()));
        }
    }

    /** A model may say that a partition is never written: then it has to be the same already. */
    @Test
    void whatAModelNeverWritesHasToBeTheSame() throws IOException {
        Projector p = new Projector(KEEPS_MBOOT, "_a", "optee");
        assertThat(p.set().names(Verdict.KEEP_EQUAL)).containsExactly("mboot");
        assertThat(p.plan().copyNames()).containsExactly("optee");
        assertThat(refused(p)).isNull();
        p.flip("mboot_b", 5);
        assertThat(refused(p)).isEqualTo("mboot differs between the halves and is never written on this projector");
        FwPlan plan = p.plan("mboot");
        assertThat(plan.refusal).startsWith("mboot differs");
        assertThat(plan.copyNames()).containsExactly("optee");
        assertThat(plan.report().get(2)).startsWith("FW\tmboot\tdiffers-kept\t");
        assertThat(plan.report().get(plan.report().size() - 1)).isEqualTo("FW\trefused\t" + plan.refusal);
    }

    // ------------------------------------------------------------------ the other half keeps a build of its own
    @Test
    void aWholeOlderBuildCanStay() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot", "mboot", "rom_emmc_boot", "optee");
        p.files.put(STAGE.writer, new byte[] {1});                                 // nobody asks who would write it
        assertThat(p.plan().refusal).startsWith("rom_emmc_boot: ");
        assertThat(p.plan().setRefusal).isNull();
        FwPlan plan = p.plan("boot", "mboot", "rom_emmc_boot");
        assertThat(plan.refusal).isNull();
        assertThat(plan.copyNames()).containsExactly("optee");
        assertThat(plan.report().get(0)).startsWith("FW\tboot\town-build\t");
        Map<String, String> before = p.hashes();
        assertThat(p.copy.run(plan, Mode.REAL, true).copied).containsExactly("optee");
        for (String kept : new String[] {"boot_b", "mboot_b", "rom_emmc_boot_b"}) assertThat(p.hashes().get(kept)).isEqualTo(before.get(kept));
        assertThat(p.copy.verifyEqual(plan)).isNull();
    }

    @Test
    void anUnfinishedHalfCannotStay() throws IOException {
        for (String part : new String[] {"boot", "rom_emmc_boot"}) {
            Projector p = new Projector(MODEL, "_a", "boot", "rom_emmc_boot");
            p.zeroHead(part + "_b");
            assertThat(p.plan("boot", "rom_emmc_boot").refusal).isEqualTo(part + "_b was left unfinished by an earlier copy: it cannot stay as it is");
            assertThat(p.plan().refusal).isNull();
            assertThat(p.plan().fenced()).containsExactly(part);
        }
    }

    // ------------------------------------------------------------------ the first stage
    /** Everything has to be as on the stock that was read. Otherwise the projector might never start again. */
    @Test
    void aFirstStageThatNobodyKnowsIsRefused() throws IOException {
        String file = "/vendor/bin/rom_emmc_boot.bin", writer = "/vendor/bin/postinst_mtk";
        stage("the stock post-install step " + writer + " (sha256 " + Projector.sha(new byte[] {1}) + ") is not one whose code was read, so how stock writes the first stage here is not known",
                p -> p.files.put(writer, new byte[] {1}));
        stage(writer + " of the running vendor cannot be read (no " + writer + ")", p -> p.files.remove(writer));
        stage(file + " of the running vendor cannot be read (no " + file + ")", p -> p.files.remove(file));
        stage("EXT_CSD[179] of mmcblk0 is 0x10 (boot area 2), the running half starts from area 1", p -> p.extCsd = 0x10);
        stage("EXT_CSD[179] of mmcblk0 is 0x38 (boot area 7), the running half starts from area 1", p -> p.extCsd = 0x38);
        stage("the eMMC boot areas cannot be read (no ext_csd of mmcblk0)", p -> p.noExtCsd = true);
        stage("rom_emmc_boot_b points at mmcblk0boot0, not mmcblk0boot1", p -> p.links.put("rom_emmc_boot_b", "mmcblk0boot0"));
        stage("rom_emmc_boot_a points at mmcblk0rpmb, not mmcblk0boot0", p -> p.links.put("rom_emmc_boot_a", "mmcblk0rpmb"));
        stage("rom_emmc_boot_a differs from " + file + " at 0x3000: the running area is not the file stock wrote", p -> p.flip("rom_emmc_boot_a", 0x3000));
        stage(file + " is a multi-chip package: the stock step writes one part of it", p -> isNow(p, 0, 'M', 'O', 'P', 'F'));
        stage(file + " starts with 4 KiB of zeros", p -> isNow(p, 0, new int[HEAD]));
        stage(file + " is 4095 bytes", p -> cut(p, HEAD - 1));
        stage("the projector's own ranges of the model do not fit " + file, p -> cut(p, HEAD));
        stage("the projector's own ranges of the model do not fit " + file, p -> cut(p, 0x24ff));
        stage("the areas are 20480 and 20480 bytes, " + file + " 20481", p -> p.files.put(file, Arrays.copyOf(p.stage(), Projector.AREA + 1)));
        stage("the areas are 20480 and 20476 bytes, " + file + " 12588", p -> p.parts.put("rom_emmc_boot_b", Arrays.copyOf(p.parts.get("rom_emmc_boot_b"), Projector.AREA - 4)));
        stage(null, p -> cut(p, 0x2500));
        stage(null, p -> p.files.put(file, Arrays.copyOf(p.stage(), Projector.AREA)));
        stage(null, p -> { });
    }

    private static void isNow(Projector p, int at, int... bytes) {
        for (int i = 0; i < bytes.length; i++) p.stage()[at + i] = p.parts.get("rom_emmc_boot_a")[at + i] = (byte) bytes[i];
    }

    private static void cut(Projector p, int length) {
        p.files.put(STAGE.file, Arrays.copyOf(p.stage(), length));
        p.parts.put("rom_emmc_boot_a", Arrays.copyOf(p.stage(), Projector.AREA));
    }

    private static void stage(String why, Consumer<Projector> fault) throws IOException {
        Projector p = new Projector(MODEL, "_a", "mboot", "rom_emmc_boot");
        fault.accept(p);
        assertThat(refused(p)).isEqualTo(why == null ? null : "rom_emmc_boot: " + why);
        assertThat(p.plan().setRefusal).isNull();
        if (why != null) assertThat(p.plan().report().toString()).contains("\tblocked=" + why);
    }

    /** The projector has started from it, and has written its own ranges into it since. */
    @Test
    void theSameFirstStageIsNotWritten() throws IOException {
        Projector p = new Projector(MODEL, "_a", "mboot");
        p.files.remove(STAGE.writer);
        FwPlan plan = p.plan();
        assertThat(plan.refusal).isNull();
        assertThat(plan.copyNames()).containsExactly("mboot");
        assertThat(plan.part("rom_emmc_boot").shaS).isNotEqualTo(plan.part("rom_emmc_boot").shaT);
        p.files.put(STAGE.writer, Projector.WRITER);
        p.flip("rom_emmc_boot_b", 0x1000);
        assertThat(p.plan().copyNames()).containsExactly("mboot", "rom_emmc_boot").inOrder();
        Projector shortest = new Projector(MODEL, "_a", "mboot");
        cut(shortest, HEAD);
        assertThat(shortest.plan().copyNames()).containsExactly("mboot");
    }
}
