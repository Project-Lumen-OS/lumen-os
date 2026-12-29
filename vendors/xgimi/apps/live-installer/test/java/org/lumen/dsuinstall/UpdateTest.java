// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.fails;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.refused;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.z9xAt;
import static org.lumen.dsuinstall.Updates.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;
import org.lumen.areas.Lp;
import org.lumen.areas.SuperHead;
import org.lumen.snapshot.UpdateState;

/** An update of the stock that is not finished, against what a finished one leaves behind. */
@ExtendWith(FreshFolder.class)
final class UpdateTest {
    /** state file decoding (libsnapshot SnapshotUpdateStatus, Android 10 words, damaged files) */
    @Test
    void theStateFileOfAnUpdate() throws Exception {
        assertWithMessage("empty = None (proto3 default)").that(UpdateState.decode(new byte[0])).isEqualTo(UpdateState.NONE);
        String[] words = {"none", "initiated", "unverified", "merging", "merge-needs-reboot", "merge-completed", "merge-failed", "cancelled"};
        for (int i = 0; i < words.length; i++) {
            assertWithMessage("proto state " + i).that(UpdateState.decode(b(0x08, i))).isEqualTo(i);
            // libsnapshot parses protobuf first: the word initiated is a valid message (field 13, fixed64) = none
            assertWithMessage("word " + words[i]).that(UpdateState.decode(words[i].getBytes(StandardCharsets.US_ASCII))).isEqualTo(i == 1 ? UpdateState.NONE : i);
            assertWithMessage("word with newline " + words[i]).that(UpdateState.decode((words[i] + "\n").getBytes(StandardCharsets.US_ASCII))).isEqualTo(i);
        }
        // protobuf before the word: merging with an unknown string field "none" is merging
        assertWithMessage("merging with a string none").that(UpdateState.decode(b(0x08, 0x03, 0x12, 0x04, 'n', 'o', 'n', 'e'))).isEqualTo(UpdateState.MERGING);
        // the word only exactly: no other bytes around it
        assertWithMessage("a control byte before none").that(UpdateState.decode(b(0x04, 'n', 'o', 'n', 'e'))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("a space before none").that(UpdateState.decode(b(' ', 'n', 'o', 'n', 'e'))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("two newlines after none").that(UpdateState.decode(b('n', 'o', 'n', 'e', '\n', '\n'))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("a space after merging").that(UpdateState.decode(b('m', 'e', 'r', 'g', 'i', 'n', 'g', ' '))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("merging, then bytes that are no field").that(UpdateState.decode(b(0x08, 0x03, 'n', 'o', 'n', 'e'))).isEqualTo(UpdateState.UNKNOWN);
        // random files: never an exception, always a state number or UNKNOWN
        Random rnd = new Random(1);
        for (int i = 0; i < 200_000; i++) {
            byte[] r = new byte[rnd.nextInt(14)];
            rnd.nextBytes(r);
            if (rnd.nextInt(4) == 0 && r.length > 1) r[0] = 0x08;
            int st = UpdateState.decode(r);
            assertWithMessage("state " + st).that(st >= UpdateState.UNKNOWN && st < 8).isTrue();
        }
        // fingerprint (8, string) and sectors_allocated (2, varint) around the state, a fixed64 and a fixed32 field
        byte[] fp = "xgimi/horse_popular:14".getBytes(StandardCharsets.US_ASCII);
        byte[] rich = new byte[fp.length + 2 + 3 + 2 + 9 + 5];
        int i = 0;
        rich[i++] = 0x42; rich[i++] = (byte) fp.length;
        System.arraycopy(fp, 0, rich, i, fp.length); i += fp.length;
        rich[i++] = 0x10; rich[i++] = (byte) 0x80; rich[i++] = 0x01;   // sectors_allocated 128
        rich[i++] = 0x08; rich[i++] = 0x03;                            // state merging
        rich[i++] = 0x31; i += 8;                                      // field 6, fixed64
        rich[i++] = 0x3d;                                              // field 7, fixed32
        assertWithMessage("state among other fields").that(UpdateState.decode(rich)).isEqualTo(3);
        assertWithMessage("only a fingerprint = None").that(UpdateState.decode(b(0x42, 0x01, 0x61))).isEqualTo(UpdateState.NONE);
        assertWithMessage("cut varint").that(UpdateState.decode(b(0x08))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("state out of range").that(UpdateState.decode(b(0x08, 0x08))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("state as fixed64").that(UpdateState.decode(b(0x09, 1, 2, 3, 4, 5, 6, 7, 8))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("string longer than the file").that(UpdateState.decode(b(0x42, 0x09, 0x61))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("field 0").that(UpdateState.decode(b(0x00, 0x00))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("group wire type").that(UpdateState.decode(b(0x13))).isEqualTo(UpdateState.UNKNOWN);
        assertWithMessage("garbage").that(UpdateState.decode(b(0xff))).isEqualTo(UpdateState.UNKNOWN);
    }

    /** no update (no state file, empty file, word none, None with other fields): ota ok, no leftovers, plans */
    @Test
    void noUpdate() throws Exception {
        Scenario s = hb();
        Plan p = plan(s);
        assertWithMessage("no state file").that(failing(p)).isNull();
        assertWithMessage("ota line").that(line(p, "ota").level).isEqualTo(Check.OK);
        assertThat(line(p, "ota").text).contains("update state none");
        assertWithMessage("leftover line").that(line(p, "leftover").level).isEqualTo(Check.OK);
        for (byte[] c : new byte[][] {new byte[0], "none".getBytes(StandardCharsets.US_ASCII), b(0x42, 0x01, 0x61), b(0x08, 0x07)}) {
            state(s, c);
            p = plan(s);
            assertWithMessage("state " + c.length + " bytes").that(failing(p)).isNull();
            assertWithMessage("ota line, state " + c.length + " bytes").that(line(p, "ota").level).isEqualTo(Check.OK);
        }
    }

    /** every pending update state refuses as ota, even without the boot indicator */
    @Test
    void anUpdateThatIsNotFinishedIsRefused() throws Exception {
        Scenario s = hb();
        String[] names = {"", "", "unverified", "merging", "merge-needs-reboot", "", "merge-failed"};
        for (int st : new int[] {2, 3, 4, 6}) {
            state(s, b(0x08, st));
            refused(s, "ota", names[st]);
        }
    }

    /**
     * merge-completed (a merge finished in recovery, libsnapshot's next update acknowledges it) is not pending; with the boot indicator still there
     * it is
     */
    @Test
    void aFinishedMergeIsNoUpdate() throws Exception {
        Scenario s = hb();
        state(s, b(0x08, 0x05));
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        assertWithMessage("ota line").that(line(p, "ota").level).isEqualTo(Check.OK);
        assertThat(line(p, "ota").text).contains("update state merge-completed");
        s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
        refused(s, "ota", "merge-completed");
    }

    /** the boot HAL's Virtual A/B message of the HB G0130 / X50 G0111 stock misc (misc+32 KiB): merge status none, shown in the misc line */
    @Test
    void theMessageOfTheBootHalIsShown() throws Exception {
        Misc.Vab v = Misc.decodeVab(Scenario.STOCK_VAB);
        assertWithMessage("decoded").that(v.version + " " + Long.toHexString(v.magic) + " " + v.mergeStatus + " " + v.sourceSlot).isEqualTo("2 56740ab0 0 0");
        assertWithMessage("the dump bytes").that(Bin.hex(Arrays.copyOf(Scenario.STOCK_VAB, 7))).isEqualTo("02b00a74560000");
        Scenario s = hb();
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        assertThat(line(p, "misc").text).endsWith("; boot HAL merge status none (0), source slot a");
        // the BCAB bitfield's merge_status (bits 6..8 at 0x800, never written by libboot_control) is not the HAL's word
        File mf = s.d.f(s.d.byName("misc"));
        byte[] misc = Files.readAllBytes(mf.toPath());
        int bits = (misc[2048 + 9] & 0xff) | (misc[2048 + 10] & 0xff) << 8 | 3 << 6;
        misc[2048 + 9] = (byte) bits;
        misc[2048 + 10] = (byte) (bits >> 8);
        Bin.put32le(misc, 2048 + 28, Bin.crc32(misc, 2048, 28));
        Files.write(mf.toPath(), misc);
        assertWithMessage("BCAB merge bits").that(failing(plan(s))).isNull();
    }

    /** the boot HAL says snapshotted (from the other slot) or merging (misc+32 KiB): refuses as ota with nothing in /metadata/ota */
    @Test
    void theBootHalSaysThatAnUpdateIsInUse() throws Exception {
        Scenario s = hb();
        mergeStatus(s, 2);
        refused(s, "ota", "boot HAL merge status snapshotted (2)");
        for (int src : new int[] {0, 1}) {
            vab(s, 2, Misc.VAB_MAGIC, 3, src);
            refused(s, "ota", "boot HAL merge status merging (3)");
        }
    }

    /** snapshotted written from the running slot is none, as libboot_control reports it (the slot reverted, the snapshot is dropped at boot) */
    @Test
    void aSnapshotOfTheRunningSlotIsNoUpdate() throws Exception {
        Scenario s = hb();
        vab(s, 2, Misc.VAB_MAGIC, 2, 0);
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        assertThat(line(p, "misc").text).endsWith("; boot HAL merge status none (0), snapshotted (2) from the running source slot a");
        String[] names = {"none", "unknown", "snapshotted", "merging", "cancelled"};
        for (int m : new int[] {0, 1, 4}) {
            vab(s, 2, Misc.VAB_MAGIC, m, 1);
            p = plan(s);
            assertWithMessage("merge status " + m + ": " + p.checks).that(failing(p)).isNull();
            assertThat(line(p, "misc").text).endsWith("; boot HAL merge status " + names[m] + " (" + m + "), source slot b");
        }
    }

    /** no Virtual A/B message of the boot HAL at misc+32 KiB (zeros, other version or magic, no MergeStatus): refused as misc, nothing planned */
    @Test
    void withoutTheMessageNobodyKnows() throws Exception {
        Scenario s = hb();
        Object[][] bad = {{0, 0L, 0, "version 0, magic 0x00000000"}, {1, Misc.VAB_MAGIC, 0, "version 1, magic 0x56740ab0"},
                {2, Misc.VAB_MAGIC ^ 1, 0, "version 2, magic 0x56740ab1"}, {2, 0x56740AB0L << 8 & 0xffffffffL, 0, "magic 0x740ab000"},
                {2, Misc.VAB_MAGIC, 5, "merge status 5 is no MergeStatus"}, {2, Misc.VAB_MAGIC, 0xff, "merge status 255 is no MergeStatus"}};
        for (Object[] b : bad) {
            vab(s, (Integer) b[0], (Long) b[1], (Integer) b[2], 0);
            refused(s, "misc", "cannot read the boot HAL's merge status in misc: ");
            refused(s, "misc", (String) b[3]);
            assertWithMessage("planned " + Arrays.toString(b)).that(plan(s).lp).isNull();
        }
    }

    /** stale -cow while the boot HAL says merging: refused as ota, nothing planned */
    @Test
    void copiesOfAnUpdateThatMerges() throws Exception {
        Scenario s = hb();
        s.addCow("system_a-cow");
        s.put("/metadata/ota/state", new byte[0]);
        mergeStatus(s, 3);
        refused(s, "ota", "boot HAL merge status merging (3)");
        assertWithMessage("planned").that(plan(s).lp).isNull();
    }

    /**
     * the boot indicator seen by only one of exists() and the listing of /metadata/ota (a getattr denial, a file that came after the listing) refuses
     */
    @Test
    void theBootMarkIsSeenEitherWay() throws Exception {
        Scenario s = hb();
        s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
        s.d.statDenied.add("/metadata/ota/snapshot-boot");
        refused(s, "ota", "/metadata/ota/snapshot-boot there");
        s.d.statDenied.clear();
        s.d.unlisted.add("/metadata/ota/snapshot-boot");
        refused(s, "ota", "/metadata/ota/snapshot-boot there");
    }

    /** a state file the listing of /metadata/ota names while exists() denies it is still read: merging refuses */
    @Test
    void theStateFileIsReadEitherWay() throws Exception {
        Scenario s = hb();
        state(s, b(0x08, 0x03));
        s.d.statDenied.add("/metadata/ota/state");
        refused(s, "ota", "update state merging");
    }

    /** /metadata/ota there but not readable: refused as ota, never read as nothing pending */
    @Test
    void aFolderThatCannotBeReadIsNotEmpty() throws Exception {
        Scenario s = hb();
        s.d.unreadable.add("/metadata/ota");
        refused(s, "ota", "cannot read what an XGIMI update left: /metadata/ota cannot be read");
        assertWithMessage("planned").that(plan(s).lp).isNull();
    }

    /** the boot indicator alone refuses as ota */
    @Test
    void theBootMarkAloneIsEnough() throws Exception {
        Scenario s = hb();
        s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
        refused(s, "ota", "/metadata/ota/snapshot-boot");
    }

    /** an update being prepared for the other slot (initiated) warns and plans */
    @Test
    void aPreparedUpdateIsOnlyAWarning() throws Exception {
        Scenario s = hb();
        state(s, b(0x08, UpdateState.INITIATED));
        Plan p = plan(s);
        assertWithMessage("plan").that(failing(p)).isNull();
        assertWithMessage("ota line").that(line(p, "ota").level).isEqualTo(Check.WARN);
        assertThat(line(p, "ota").text).contains("initiated");
        assertWithMessage("what the install ends").that(p.ending).containsExactly("/metadata/ota/state");
    }

    /** a state file that cannot be decoded warns and plans (judged by the boot indicator and the snapshots) */
    @Test
    void aStateThatNobodyKnowsIsOnlyAWarning() throws Exception {
        Scenario s = hb();
        state(s, b(0xff));
        Plan p = plan(s);
        assertWithMessage("plan").that(failing(p)).isNull();
        assertWithMessage("ota line").that(line(p, "ota").level).isEqualTo(Check.WARN);
        assertThat(line(p, "ota").text).contains("unknown");
    }

    /** stale -cow leftovers of a finished update (state none) do not refuse: one info line with names and size, planned */
    @Test
    void leftoversOfAFinishedUpdateAreCleared() throws Exception {
        Scenario s = hb();
        s.addCow("system_a-cow", "vendor_a-cow");
        state(s, new byte[0]);
        Plan p = plan(s);
        assertWithMessage("no refusal: " + p.checks).that(fails(p)).isEqualTo(0);
        assertWithMessage("ota line").that(line(p, "ota").level).isEqualTo(Check.OK);
        assertWithMessage("leftover line").that(line(p, "leftover").level).isEqualTo(Check.INFO);
        assertThat(line(p, "leftover").text).contains("system_a-cow, vendor_a-cow (2 MiB of super)");
        assertWithMessage("not planned: " + p.checks).that(line(p, "super") != null && line(p, "super").level == Check.OK).isTrue();
    }

    /** -cow with an undecodable state file and nothing else still counts as leftovers */
    @Test
    void leftoversWithAnUnknownStateAreRefused() throws Exception {
        Scenario s = hb();
        s.addCow("system_a-cow");
        state(s, b(0xff));
        refused(s, "leftover", "system_a-cow");
    }

    /** -cow with the snapshot status file of its partition refuses as ota (the update still uses it) */
    @Test
    void aSnapshotFileSaysThatTheCopyIsInUse() throws Exception {
        Scenario s = hb();
        s.addCow("system_a-cow", "vendor_a-cow");
        s.put("/metadata/ota/snapshots/vendor_a", b(0x08, 0x01));
        refused(s, "ota", "/metadata/ota/snapshots/vendor_a");
        assertWithMessage("one refusal").that(fails(plan(s))).isEqualTo(1);
    }

    /** each device that Android stacks over a partition of an update */
    @Test
    void aSnapshotDeviceSaysThatTheCopyIsInUse() throws Exception {
        for (String suf : new String[] {"-base", "-src", "-cow-img", "-user-cow", "-user-cow-init"}) {
            Scenario s = hb();
            s.addCow("system_a-cow");
            s.put("/dev/block/mapper/system_a" + suf, new byte[512]);
            refused(s, "ota", "/dev/block/mapper/system_a" + suf);
        }
    }

    /** -cow while the boot indicator is there refuses once, as ota */
    @Test
    void oneRefusalForOneCause() throws Exception {
        Scenario s = hb();
        s.addCow("system_a-cow");
        s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
        Plan p = plan(s);
        assertThat(failing(p)).startsWith("ota:");
        assertWithMessage("one refusal: " + p.checks).that(fails(p)).isEqualTo(1);
        assertWithMessage("went on: " + p.checks).that(line(p, "leftover") == null && line(p, "super") == null).isTrue();
    }

    /** the Z9X G0082 on 6.15.58 with stale -cow (the 2026-11 user report): planned, a wrong id writes nothing, the right one installs */
    @Test
    void theInstallOverLeftovers() throws Exception {
        Scenario s = z9xAt("6.15.58");
        s.addCow("system_a-cow", "vendor_a-cow", "product_a-cow", "system_ext_a-cow");
        Map<String, String> before = s.snapshot();
        assertWithMessage("check rc").that(run(s, "check", null)).isEqualTo(0);
        assertWithMessage("install rc with a wrong id").that(run(s, "install", "0".repeat(64))).isEqualTo(1);
        assertWithMessage("written").that(s.snapshot()).isEqualTo(before);
        String id = s.d.prop("sys.lumen.dsu.plan");
        s.d.props.put(Engine.FW_CONSENT, id);   // the user allowed the copy of the XGIMI files
        assertWithMessage("install rc " + s.d.log).that(run(s, "install", id)).isEqualTo(0);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("done");
    }

    /** real Z9X layout after a full 6.15.58 OTA: stale -cow cover all free super, so waiting or skipping them cannot help */
    @Test
    void leftoversTakeTheWholeSpace() throws Exception {
        Lp.Metadata m = new Lp.Metadata();
        m.major = 10; m.minor = 2; m.headerSize = 256; m.flags = Lp.HEADER_FLAG_VIRTUAL_AB; m.rawHeader = new byte[256];
        long sec = 2048, end = 4617928704L / 512;
        // stock now runs from b, at the place of the factory slot a (in-place snapshot), with the 6.15.58 sizes, and
        // the 6.15.58 full OTA's estimate_cow per partition (payload manifest, field 19); libsnapshot puts COW into
        // the free space of super first (PartitionCowCreator: min(cow size, free)) and the rest into /data
        String[][] parts = {{"system", "947191808", "886689513"}, {"vendor", "1519370240", "1427584221"},
                {"product", "131313664", "131528310"}, {"system_ext", "33218560", "34652972"}};
        List<long[]> live = new ArrayList<>();
        for (String[] x : parts) {
            long n = Long.parseLong(x[1]) / 512;
            m.parts.add(SuperHead.part(x[0] + "_a", "group_oem_a", 0, 0));
            m.parts.add(SuperHead.part(x[0] + "_b", "group_oem_b", sec, n));
            live.add(new long[] {sec, n});
            sec += (n + 2047) / 2048 * 2048;
        }
        long free = (end - sec) * 512, cowTotal = 0;
        for (String[] x : parts) {
            long want = Math.min(Long.parseLong(x[2]) / 4096 * 4096, (end - sec) * 512) / 512;
            if (want <= 0) continue;
            Lp.Partition c = SuperHead.part(x[0] + "_b-cow", "cow", sec, want);
            c.attributes = 0;
            m.parts.add(c);
            sec += (want + 7) / 8 * 8;
            cowTotal += want * 512;
        }
        for (String[] g : new String[][] {{"default", "0"}, {"group_oem_a", "4613734400"}, {"group_oem_b", "4613734400"}, {"cow", "0"}}) {
            Lp.Group gr = new Lp.Group(); gr.name = g[0]; gr.maxSize = Long.parseLong(g[1]); m.groups.add(gr);
        }
        Lp.BlockDevice bd = new Lp.BlockDevice();
        bd.firstLogicalSector = 2048; bd.alignment = 1048576; bd.size = 4617928704L; bd.name = "super";
        m.bdevs.add(bd);
        byte[] head = SuperHead.of(m, 3, 65536, 4096);
        Lp.Geometry g = Lp.geometry(head);
        long left = new LpSpace(LpSpace.taken(head, (slot, p) -> false), bd, 2048).freeBytes();
        assertWithMessage("free super before the OTA: " + (free >> 20) + " MiB").that(free > 1800L << 20 && free < 2000L << 20).isTrue();
        assertWithMessage("COW in super " + (cowTotal >> 20) + " MiB of " + (free >> 20) + " MiB free").that(cowTotal >= free - (1L << 20)).isTrue();
        assertWithMessage("free next to the leftovers: " + (left >> 20) + " MiB").that(left < (16L << 20)).isTrue();
        // a plan that cannot fit says in its refusal how much is free, the largest piece and what takes the rest,
        // per range with the metadata slots naming it (a refused unit's report is then readable on its own)
        LpPlan.Spec big = new LpPlan.Spec();
        big.sourceSuffix = "_b"; big.targetSuffix = "_a";
        big.fresh.put(Profile.SYSTEM, 3000L << 20);
        big.fresh.put(Profile.BLOBS, (long) Scenario.Z9X.blobsSize);
        big.share.addAll(Scenario.Z9X.share);
        big.drop.addAll(Scenario.Z9X.drop);
        for (Lp.Partition c : m.parts) if (c.name.endsWith("-cow")) big.staleCow.add(c.name);
        String why = null;
        try { LpPlan.of(head, big); } catch (Lp.LpException x) { why = x.getMessage(); }
        assertWithMessage("refusal: " + why).that(why != null && why.startsWith("no free region of " + (3000L << 20) + " bytes in super for system (")
                && why.matches("(?s).* MiB free, largest piece \\d+ MiB of 4404 MiB; taken \\(MiB from the start, metadata slots\\):.*")
                && why.contains(" vendor_b@0,1,2 ") && why.contains(" system_b@0,1,2 1-904") && why.contains("_b-cow@")).isTrue();
        assertWithMessage("on screen: no room").that("chk_super_room".equals(CheckText.failKey("super", "no plan for slot a: " + why))).isTrue();
    }
}
