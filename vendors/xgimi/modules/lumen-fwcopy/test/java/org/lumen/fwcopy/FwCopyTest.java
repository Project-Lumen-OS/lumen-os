// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.fwcopy;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.fwcopy.Projector.BIG;
import static org.lumen.fwcopy.Projector.HEAD;
import static org.lumen.fwcopy.Projector.MODEL;
import static org.lumen.fwcopy.Projector.SMALL;
import static org.lumen.fwcopy.Projector.STAGE_BYTES;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The firmware of the running half goes into the other one. Whatever happens on the way, the running half stays as it is and the projector starts from it,
 * and a copy that was cut is seen and done again.
 */
final class FwCopyTest {
    private static final String[] ALL = {"boot", "dtbo", "mboot", "optee", "xgimiconfig", "rom_emmc_boot"};

    /** The first 4 KiB as zeros: a copy that is cut from now on is seen from the partition alone. */
    private static void fence(List<String> to, String part) { to.addAll(List.of("open " + part, "write " + part + " 0+4096", "sync " + part)); }

    private static void body(List<String> to, String part, String... writes) {
        to.add("open " + part);
        for (String w : writes) to.add("write " + part + " " + w);
        to.addAll(List.of("sync " + part, "write " + part + " 0+4096", "sync " + part));
    }

    // ------------------------------------------------------------------ the copy
    /** First the boot record, then every fence, then one partition after the other, each with its beginning last, and the first stage at the very end. */
    @ParameterizedTest
    @CsvSource({"_a, _b, 1, mmcblk0boot1", "_b, _a, 0, mmcblk0boot0"})
    void everythingIsDoneInItsOrder(String running, String other, int half, String area) throws IOException {
        Projector p = new Projector(MODEL, running, ALL);
        p.parts.get("rom_emmc_boot" + other)[Projector.AREA - 1] = 7;
        Map<String, String> before = p.hashes();
        FwPlan plan = p.plan();
        FwResult r = p.copy.run(plan, Mode.REAL, true);

        List<String> done = new ArrayList<>(List.of("unbootable " + half));
        String[] small = {"dtbo" + other, "mboot" + other, "optee" + other, "xgimiconfig" + other};
        fence(done, "boot" + other);
        for (String s : small) fence(done, s);
        body(done, "boot" + other, "4096+1048576", "1052672+4096");
        for (String s : small) body(done, s, "4096+4096");
        String stage = "rom_emmc_boot" + other;
        done.add("unlock " + area);
        fence(done, stage);
        done.addAll(List.of("write " + stage + " 4096+" + (STAGE_BYTES - HEAD), "sync " + stage, "write " + stage + " 0+4096", "sync " + stage, "lock " + area));
        assertThat(p.events).isEqualTo(done);

        assertThat(r.toString()).isEqualTo("verified: boot, dtbo, mboot, optee, xgimiconfig, rom_emmc_boot");
        assertThat(r.written && r.real && !r.resumed).isTrue();
        assertThat(p.states).containsExactly("started=", "fenced=", "copying=boot", "copying=boot,dtbo", "copying=boot,dtbo,mboot", "copying=boot,dtbo,mboot,optee",
            "copying=boot,dtbo,mboot,optee,xgimiconfig", "copying=boot,dtbo,mboot,optee,xgimiconfig,rom_emmc_boot", "verified=boot,dtbo,mboot,optee,xgimiconfig,rom_emmc_boot").inOrder();
        p.halvesAreTheSame();
        p.runningHalfIs(before);
        assertThat(p.hashes().get("vbmeta" + other)).isEqualTo(before.get("vbmeta" + other));
        assertThat(Arrays.copyOf(p.parts.get(stage), STAGE_BYTES)).isEqualTo(p.stage());
        assertThat(p.parts.get(stage)[Projector.AREA - 1]).isEqualTo(7);           // behind the file nothing is written
        assertThat(p.copy.verifyEqual(plan)).isNull();
        assertThat(p.journal).isEqualTo("plan=" + plan.id() + "\nstate=verified\nhalves=" + running + "->" + other + "\ndone=boot,dtbo,mboot,optee,xgimiconfig,rom_emmc_boot\n");
        assertThat(p.plan().toCopy()).isEmpty();
    }

    static List<String> families() {
        List<String> all = new ArrayList<>();
        for (FwModel m : FwModel.ALL) all.add(m.family);
        return all;
    }

    /** With the real rows, after an update of the stock that has written the running half alone. */
    @ParameterizedTest
    @MethodSource("families")
    void afterAnUpdateOfTheStockBothHalvesAreTheSame(String family) throws IOException {
        FwModel m = null;
        for (FwModel x : FwModel.ALL) if (x.family.equals(family)) m = x;
        PostWrite real = m.postWrites.get(0);                                      // but for its writer, which is not in this tree
        PostWrite stage = new PostWrite(real.name, real.file, real.writer, FwModel.list(Projector.sha(Projector.WRITER)), real.nodeA, real.nodeB, real.deviceWritten.toArray(new long[0][]));
        Projector p = new Projector(new FwModel(m.family, m.stockList, m.pairs, m.keepEqual, "", m.installOnly, m.lastCopy, stage), "_b", m.pairs.toArray(new String[0]));
        Map<String, String> before = p.hashes();
        FwPlan plan = p.plan();
        assertThat(plan.copyNames()).isEqualTo(FwSet.of(m, null).copy());
        assertThat(p.copy.run(plan, Mode.REAL, true).verified).isTrue();
        p.halvesAreTheSame();
        p.runningHalfIs(before);
        assertThat(p.hashes().get("vbmeta_a")).isEqualTo(before.get("vbmeta_a"));
        assertThat(p.copy.verifyEqual(plan)).isNull();
    }

    @Test
    void theUserSeesHowFarItIs() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot", "optee", "rom_emmc_boot");
        p.installs();
        long total = BIG + SMALL + STAGE_BYTES;
        assertThat(p.progress).containsExactly("1052672/" + total, BIG + "/" + total, BIG + SMALL + "/" + total).inOrder();
        assertThat(p.lines.get(0)).isEqualTo("the XGIMI files to copy: boot, optee, rom_emmc_boot (2 MiB) from half a to half b, each source read twice with the same sha256");
        String boot = Projector.sha(p.parts.get("boot_a")), file = Projector.sha(p.stage());
        assertThat(p.lines).containsAtLeast("copied and read back: boot_a -> boot_b (" + boot + ")", "written and read back: /vendor/bin/rom_emmc_boot.bin -> rom_emmc_boot_b (" + file + ")").inOrder();
    }

    /** What is said to be so many MiB is not less, and not one more than it is. */
    @Test
    void aWholeMiBIsOne() throws IOException {
        Projector p = new Projector(MODEL, "_a");
        for (String half : new String[] {"boot_a", "boot_b"}) p.parts.put(half, Arrays.copyOf(p.parts.get(half), 1 << 20));
        p.flip("boot_b", 1);
        p.copy.run(p.plan(), Mode.DRY, true);
        assertThat(p.lines.get(1)).contains("copy: boot (1 MiB) from");
        for (String half : new String[] {"boot_a", "boot_b"}) p.parts.put(half, Arrays.copyOf(p.parts.get(half), (1 << 20) + HEAD));
        p.starts().copy.run(p.plan(), Mode.DRY, true);
        assertThat(p.lines.get(1)).contains("copy: boot (2 MiB) from");
    }

    /** The smallest there can be: a partition and a first stage of one block, and an area that the first stage fills. */
    @Test
    void oneBlockIsCopiedToo() throws IOException {
        PostWrite w = new PostWrite(Projector.STAGE.name, Projector.STAGE.file, Projector.STAGE.writer, Projector.STAGE.writerSha, "mmcblk0boot0", "mmcblk0boot1", new long[] {0x100, 0x200});
        Projector p = new Projector(new FwModel("small", MODEL.stockList, MODEL.pairs, FwModel.list(""), "", FwModel.list(""), FwModel.list(""), w), "_a", "dtbo", "rom_emmc_boot");
        for (String half : new String[] {"dtbo_a", "dtbo_b"}) p.parts.put(half, Arrays.copyOf(p.parts.get(half), HEAD));
        byte[] file = Arrays.copyOf(p.parts.get("optee_a"), HEAD);
        p.files.put(w.file, file);
        p.parts.put("rom_emmc_boot_a", file.clone());
        p.parts.put("rom_emmc_boot_b", Arrays.copyOf(p.parts.get("rom_emmc_boot_b"), HEAD));
        assertThat(p.installs().copied).containsExactly("dtbo", "rom_emmc_boot").inOrder();
        assertThat(p.parts.get("rom_emmc_boot_b")).isEqualTo(file);
        assertThat(p.events.subList(p.events.indexOf("unlock mmcblk0boot1"), p.events.size())).containsExactly("unlock mmcblk0boot1", "open rom_emmc_boot_b", "write rom_emmc_boot_b 0+4096",
            "sync rom_emmc_boot_b", "sync rom_emmc_boot_b", "write rom_emmc_boot_b 0+4096", "sync rom_emmc_boot_b", "lock mmcblk0boot1").inOrder();
        p.halvesAreTheSame();
    }

    // ------------------------------------------------------------------ not without the user
    @Test
    void withoutTheUserNothingIsCopied() throws IOException {
        for (Mode mode : Mode.values()) {
            Projector p = new Projector(MODEL, "_a", ALL);
            FwResult r = p.copy.run(p.plan(), mode, false);
            assertThat(r.toString()).isEqualTo("stopped at consent: the copy of the XGIMI files was not allowed (nothing was written)");
            assertThat(p.touchedNothing()).isTrue();
        }
    }

    /** The rehearsal reads all that a real copy reads, and says what it would do. */
    @Test
    void aRehearsalWritesNothing() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot", "rom_emmc_boot");
        Map<String, String> before = p.hashes();
        FwPlan plan = p.plan();
        p.reads.clear();
        FwResult r = p.copy.run(plan, Mode.DRY, true);
        assertThat(r.toString()).isEqualTo("dry run: boot, rom_emmc_boot");
        assertThat(r.verified && !r.written && !r.real).isTrue();
        assertThat(p.hashes()).isEqualTo(before);
        assertThat(p.touchedNothing()).isTrue();
        assertThat(p.reads).containsExactly("boot_a", 1);
        String boot = Projector.sha(p.parts.get("boot_a")), file = Projector.sha(p.stage());
        assertThat(p.lines).containsExactly("WOULD: mark half b unbootable",
                "the XGIMI files to copy: boot, rom_emmc_boot (2 MiB) from half a to half b, each source read twice with the same sha256", "WOULD: zero the first 4 KiB of boot_b",
                "WOULD: copy boot_a -> boot_b (2 MiB), sha256 " + boot + ", read back",
                "WOULD: write /vendor/bin/rom_emmc_boot.bin (12588 bytes, sha256 " + file + ") at 0 of rom_emmc_boot_b (mmcblk0boot1, force_ro 0 only around the write): "
                        + "the first 4 KiB zeroed, the rest, then the first 4 KiB, read back").inOrder();
    }

    // ------------------------------------------------------------------ faults
    /** It stopped for this reason, and the projector still starts from the half that runs. */
    private static void stops(Projector p, FwPlan plan, boolean written, String why) {
        Map<String, String> before = p.hashes();
        FwResult r = p.copy.run(plan, Mode.REAL, true);
        assertThat(r.toString()).isEqualTo("stopped at " + why + (written ? " (the other half was written and stays unbootable)" : " (nothing was written)"));
        assertThat(r.verified).isFalse();
        assertThat(r.written).isEqualTo(written);
        if (p.changes == null) p.runningHalfIs(before);
        assertThat(p.events.stream().anyMatch(e -> e.startsWith("write "))).isEqualTo(written && p.badWrite == null);
        assertThat(p.events.stream().filter(e -> e.startsWith("unbootable")).count()).isEqualTo(1);
        assertThat(p.journal).contains("\nstate=failed\n");
        assertThat(p.journal).endsWith("\nreason=" + why + "\n");
        assertThat(p.lines.get(p.lines.size() - 1)).isEqualTo("STOP at " + why + (written ? "; half b stays unbootable" : "; nothing was written"));
    }

    @Test
    void aBootRecordThatCannotBeWrittenStopsBeforeTheFirstByte() throws IOException {
        Projector p = new Projector(MODEL, "_a", ALL);
        p.refusesRecord = true;
        stops(p, p.plan(), false, "unbootable: half b could not be marked unbootable");
    }

    @Test
    void aSourceThatChangesIsNoSource() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot", "optee");
        FwPlan plan = p.plan();
        String then = plan.part("optee").shaS;
        p.flip("optee_a", 77);
        stops(p, plan, false, "source: optee_a read twice gave two different sha256 (" + then + ", " + p.hashes().get("optee_a") + ")");
        Projector q = new Projector(MODEL, "_a", "boot");
        q.changes = "boot_a";
        FwPlan early = q.plan();
        q.flip("boot_a", BIG - 5);
        String during = q.hashes().get("boot_a");
        q.flip("boot_a", BIG - 5);
        stops(q, early, true, "source: boot_a changed while it was copied (" + during + ")");
    }

    @Test
    void aWriteThatLandsWrongIsFound() throws IOException {
        for (String part : new String[] {"optee", "rom_emmc_boot"}) {
            Projector p = new Projector(MODEL, "_a", part);
            p.wrongWrite = part + "_b";
            FwResult r = p.installs();
            assertThat(r.step).isEqualTo("verify");
            assertThat(r.reason).startsWith(part + "_b reads back differently (");
            assertThat(r.written).isTrue();
            assertThat(p.journal).contains("\ndone=\n");
            assertThat(p.readOnly("mmcblk0boot1")).isTrue();
        }
    }

    @Test
    void aBadReadOrWriteStops() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot", "optee");
        FwPlan plan = p.plan();
        p.badRead = "optee_a";
        stops(p, plan, false, "io: read error on optee_a");
        p.starts();
        p.badRead = null;
        p.badWrite = "optee_b";
        FwResult r = p.copy.run(plan, Mode.REAL, true);
        assertThat(r.toString()).isEqualTo("stopped at io: write error on optee_b (the other half was written and stays unbootable)");
        Projector alone = new Projector(MODEL, "_a", "dtbo");
        alone.badWrite = "dtbo_b";
        stops(alone, alone.plan(), true, "io: write error on dtbo_b");
    }

    @Test
    void aPartitionThatChangesItsSizeStops() throws IOException {
        Projector p = new Projector(MODEL, "_a", "dtbo");
        FwPlan plan = p.plan();
        p.parts.put("dtbo_b", new byte[SMALL + HEAD]);
        stops(p, plan, true, "io: dtbo: size changed since the plan");
        Projector q = new Projector(MODEL, "_a", "dtbo");
        plan = q.plan();
        q.parts.put("dtbo_a", Arrays.copyOf(q.parts.get("dtbo_a"), SMALL + HEAD));
        stops(q, plan, false, "io: dtbo_a is 12288 bytes, expected 8192");
    }

    /** What stood in the other half counts for nothing. */
    @Test
    void anotherHalfThatHasChangedSinceIsCopiedOver() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot");
        FwPlan plan = p.plan();
        p.flip("boot_b", 3);
        assertThat(p.copy.run(plan, Mode.REAL, true).verified).isTrue();
        p.halvesAreTheSame();
    }

    // ------------------------------------------------------------------ the first stage
    /** The kernel keeps the area closed. It is open for the write alone, and closed again whatever comes. */
    @Test
    void theAreaOfTheFirstStageIsClosedAgain() throws IOException {
        Map<String, Consumer<Projector>> faults = Map.of("io: force_ro of mmcblk0boot1 stays 1", p -> p.staysLocked = true, "io: write error on rom_emmc_boot_b", p -> p.badWrite = "rom_emmc_boot_b",
                "io: force_ro of mmcblk0boot1 cannot be set back to 1: sysfs", p -> p.cannotLock = true, "io: force_ro of mmcblk0boot1 is not 1 again", p -> p.staysOpen = true);
        for (Map.Entry<String, Consumer<Projector>> f : faults.entrySet()) {
            Projector p = new Projector(MODEL, "_a", "mboot", "rom_emmc_boot");
            f.getValue().accept(p);
            Map<String, String> before = p.hashes();
            FwResult r = p.installs();
            assertThat(r.step + ": " + r.reason).isEqualTo(f.getKey());
            assertThat(p.events.get(p.events.size() - 1)).isEqualTo("lock mmcblk0boot1");
            assertThat(p.events.contains("open rom_emmc_boot_b")).isEqualTo(!p.staysLocked);
            assertThat(p.journal).contains("\nstate=failed\n");
            p.runningHalfIs(before);
        }
        Projector both = new Projector(MODEL, "_a", "rom_emmc_boot");
        both.badWrite = "rom_emmc_boot_b";
        both.cannotLock = true;
        assertThat(both.installs().reason).isEqualTo("write error on rom_emmc_boot_b");
        assertThat(both.lines).contains("force_ro of mmcblk0boot1 cannot be set back to 1: sysfs");
    }

    @Test
    void aFirstStageThatIsAnotherOneSinceThePlanIsNotWritten() throws IOException {
        Projector p = new Projector(MODEL, "_a", "mboot", "rom_emmc_boot");
        FwPlan plan = p.plan();
        p.extCsd = 0x10;
        stops(p, plan, false, "bootarea: EXT_CSD[179] of mmcblk0 is 0x10 (boot area 2), the running half starts from area 1");
        p = new Projector(MODEL, "_a", "mboot", "rom_emmc_boot");
        plan = p.plan();
        String then = Projector.sha(p.stage());
        p.stage()[50] ^= 1;
        stops(p, plan, false, "source: /vendor/bin/rom_emmc_boot.bin read twice gave two different sha256 (" + then + ", " + Projector.sha(p.stage()) + ")");
    }

    // ------------------------------------------------------------------ before the switch
    /** Both halves are read once more, right before the projector is told to start from the other one. */
    @Test
    void aLaterChangeIsFoundBeforeTheSwitch() throws IOException {
        Map<Consumer<Projector>, String> changes = Map.of(p -> p.flip("optee_b", 5000), "optee is not the same in both halves", p -> p.flip("optee_a", 5000), "optee_a of the running half changed since the plan",
                p -> p.badRead = "dtbo_b", "cannot read the halves: read error on dtbo_b", p -> p.flip("rom_emmc_boot_a", Projector.AREA - 1), "rom_emmc_boot_a of the running half changed since the plan",
                p -> p.flip("rom_emmc_boot_b", 0x3000), "rom_emmc_boot_b does not hold /vendor/bin/rom_emmc_boot.bin (0x3000)", p -> p.stage()[9] ^= 1,
                "/vendor/bin/rom_emmc_boot.bin of the running vendor changed since the plan", p -> p.extCsd = 0x10,
                "EXT_CSD[179] of mmcblk0 is 0x10 (boot area 2), the running half starts from area 1", p -> p.flip("rom_emmc_boot_b", 0x1150), "");
        for (Map.Entry<Consumer<Projector>, String> c : changes.entrySet()) {
            Projector p = new Projector(MODEL, "_a", "boot", "rom_emmc_boot");
            FwPlan plan = p.plan();
            assertThat(p.copy.run(plan, Mode.REAL, true).verified).isTrue();
            assertThat(p.copy.verifyEqual(plan)).isNull();
            c.getKey().accept(p);
            assertThat(p.copy.verifyEqual(plan)).isEqualTo(c.getValue().isEmpty() ? null : c.getValue());
        }
    }

    /** A first stage that was the same already needs nobody who can write it. */
    @Test
    void theRegisterIsAskedOnlyForAFirstStageThatWasWritten() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot");
        FwPlan plan = p.plan();
        p.noExtCsd = true;
        assertThat(p.copy.run(plan, Mode.REAL, true).verified).isTrue();
        assertThat(p.copy.verifyEqual(plan)).isNull();
        FwCopy without = new FwCopy(p, p, p, p.lines::add);
        assertThat(without.plan(p.set(), "_a", "_b", Map.of()).part("rom_emmc_boot").blocked).contains("cannot be read (no vendor file here)");
    }

    // ------------------------------------------------------------------ the power goes
    private static final long FENCES = 5 * HEAD, COPIES = BIG + 4 * SMALL;

    @ParameterizedTest
    @ValueSource(longs = {0, 100, HEAD, HEAD + 5, FENCES, FENCES + 5000, FENCES + BIG - HEAD, FENCES + BIG - 1, FENCES + BIG, FENCES + COPIES - 1, FENCES + COPIES, FENCES + COPIES + 100,
        FENCES + COPIES + HEAD, FENCES + COPIES + HEAD + 3000, FENCES + COPIES + STAGE_BYTES, FENCES + COPIES + HEAD + STAGE_BYTES - 1})
    void afterALossOfPowerItIsDoneAgain(long after) throws IOException {
        for (boolean journalLost : new boolean[] {false, true}) {
            Projector p = new Projector(MODEL, "_a", ALL);
            Map<String, String> before = p.hashes();
            p.powerFor = after;
            assertThrows(Projector.PowerCut.class, p::installs);
            p.runningHalfIs(before);
            p.starts();
            if (journalLost) p.journal = null;
            FwPlan plan = p.plan();
            assertThat(plan.refusal).isNull();
            assertThat(plan.toCopy()).isNotEmpty();
            // before the first fence is whole, and between the last partition and the first stage, no part begins with zeros
            boolean fenced = !Set.of(0L, 100L, FENCES + COPIES - 1, FENCES + COPIES, FENCES + COPIES + 100, FENCES + COPIES + HEAD + STAGE_BYTES - 1).contains(after);
            assertThat(plan.fenced().isEmpty()).isEqualTo(!fenced);
            FwResult r = p.copy.run(plan, Mode.REAL, true);
            assertThat(r.verified).isTrue();
            assertThat(r.resumed).isEqualTo(!journalLost);
            assertThat(p.lines.get(0).startsWith("an earlier copy did not finish (plan=")).isEqualTo(!journalLost);
            p.halvesAreTheSame();
            p.runningHalfIs(before);
            assertThat(p.copy.verifyEqual(plan)).isNull();
            assertThat(p.plan().toCopy()).isEmpty();
        }
    }

    @Test
    void whatWasFinishedBeforeIsNotCopiedAgain() throws IOException {
        Projector p = new Projector(MODEL, "_a", ALL);
        p.powerFor = FENCES + BIG + SMALL + 10;
        assertThrows(Projector.PowerCut.class, p::installs);
        assertThat(p.journal).contains("\nstate=copying\n");
        assertThat(p.journal).contains("\ndone=boot,dtbo\n");
        p.starts();
        assertThat(p.plan().copyNames()).containsExactly("mboot", "optee", "xgimiconfig", "rom_emmc_boot").inOrder();
    }

    @Test
    void aCopyThatWasFinishedIsNoneThatWasCut() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot");
        assertThat(p.installs().resumed).isFalse();
        assertThat(p.installs().toString()).isEqualTo("verified: nothing to copy");
        p.flip("dtbo_b", 7);
        FwResult r = p.installs();
        assertThat(r.resumed).isFalse();
        assertThat(r.copied).containsExactly("dtbo");
    }

    // ------------------------------------------------------------------ the journal
    @Test
    void aJournalThatCannotBeReadIsNotNeeded() throws IOException {
        Projector p = new Projector(MODEL, "_a");
        p.badJournal = true;
        FwResult r = p.installs();
        assertThat(r.verified).isTrue();
        assertThat(r.resumed).isFalse();
        assertThat(p.lines).hasSize(2);
        assertThat(p.lines.get(0)).isEqualTo("the journal cannot be read (no journal): planned from the bytes alone");
    }

    @Test
    void aJournalThatCannotBeWrittenStopsBeforeTheFirstByte() throws IOException {
        Projector p = new Projector(MODEL, "_a", "boot");
        p.badJournal = true;
        FwResult r = p.installs();
        assertThat(r.toString()).isEqualTo("stopped at io: no journal (nothing was written)");
        assertThat(p.events).isEmpty();
        assertThat(p.lines.get(p.lines.size() - 1)).isEqualTo("the journal cannot be written: no journal");
    }

    @Test
    void theJournalIsReplacedAsAWhole(@TempDir Path dir) throws IOException {
        File f = dir.resolve("fwcopy.state").toFile();
        Journal j = new Journal.OnFile(f);
        assertThat(j.read()).isNull();
        j.write("plan=x\nstate=started\n");
        j.write("state=verified\n");
        assertThat(j.read()).isEqualTo("state=verified\n");
        assertThat(dir.toFile().list()).asList().containsExactly("fwcopy.state");
        Path folder = Files.createDirectories(dir.resolve("a folder/with something"));
        assertThrows(IOException.class, () -> new Journal.OnFile(folder.getParent().toFile()).write("x"));
    }
}
