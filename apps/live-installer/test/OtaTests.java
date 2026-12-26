// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.lumen.dsuinstall.DsuTests.check;
import static org.lumen.dsuinstall.DsuTests.dir;
import static org.lumen.dsuinstall.DsuTests.eq;
import static org.lumen.dsuinstall.DsuTests.failing;
import static org.lumen.dsuinstall.DsuTests.hb;
import static org.lumen.dsuinstall.DsuTests.plan;
import static org.lumen.dsuinstall.DsuTests.refused;
import static org.lumen.dsuinstall.DsuTests.t;

import org.lumen.snapshot.UpdateState;

/**
 * The stock update in /metadata/ota and the {@code -cow} entries of the stock table ({@link Snapshots}): an update
 * still being finished (wait on stock) against the leftovers of a finished one (cleared, CowClearTests), on the fake HB
 * and Z9X of {@link Scenario}. Every case name starts with "ota:" (the mutants of tools/devices/test/dsu_ota_mutate.py
 * run -Donly=ota:).
 */
final class OtaTests {
    private OtaTests() {}

    static final String[] DM_SUFFIXES = {"-base", "-src", "-cow-img", "-user-cow", "-user-cow-init"};

    static byte[] b(int... v) {
        byte[] r = new byte[v.length];
        for (int i = 0; i < v.length; i++) r[i] = (byte) v[i];
        return r;
    }

    static Engine.Check line(Engine.Plan p, String id) {
        for (Engine.Check c : p.checks) if (c.id.equals(id)) return c;
        return null;
    }

    static int fails(Engine.Plan p) {
        int n = 0;
        for (Engine.Check c : p.checks) if (c.level == Engine.FAIL) n++;
        return n;
    }

    static void state(Scenario s, byte[] content) throws Exception { s.put("/metadata/ota/state", content); }

    /** the boot HAL's Virtual A/B message in the fake misc (misc+32 KiB): version, magic, merge status m, source slot */
    static void vab(Scenario s, int version, long magic, int m, int source) throws Exception {
        java.io.File mf = s.d.f(s.d.byName("misc"));
        byte[] misc = java.nio.file.Files.readAllBytes(mf.toPath());
        int o = 32 * 1024;   // literal, as on the stock dumps: the fixture must not move with Misc.VAB_OFFSET
        misc[o] = (byte) version;
        Bin.put32le(misc, o + 1, magic);
        misc[o + 5] = (byte) m;
        misc[o + 6] = (byte) source;
        java.nio.file.Files.write(mf.toPath(), misc);
    }

    /** merge status m written from the other slot than the running one, as libsnapshot leaves it after the reboot into an update */
    static void mergeStatus(Scenario s, int m) throws Exception { vab(s, Misc.VAB_VERSION, Misc.VAB_MAGIC, m, "_b".equals(s.d.prop("ro.boot.slot_suffix")) ? 0 : 1); }

    static void all() throws Exception {
        t("ota: state file decoding (libsnapshot SnapshotUpdateStatus, Android 10 words, damaged files)", () -> {
            eq(UpdateState.decode(new byte[0]), UpdateState.NONE, "empty = None (proto3 default)");
            String[] words = {"none", "initiated", "unverified", "merging", "merge-needs-reboot", "merge-completed", "merge-failed", "cancelled"};
            for (int i = 0; i < words.length; i++) {
                eq(UpdateState.decode(b(0x08, i)), i, "proto state " + i);
                // libsnapshot parses protobuf first: the word initiated is a valid message (field 13, fixed64) = none
                eq(UpdateState.decode(words[i].getBytes(StandardCharsets.US_ASCII)), i == 1 ? UpdateState.NONE : i, "word " + words[i]);
                eq(UpdateState.decode((words[i] + "\n").getBytes(StandardCharsets.US_ASCII)), i, "word with newline " + words[i]);
            }
            // protobuf before the word (the review's L2 vector): merging with an unknown string field "none" is merging
            eq(UpdateState.decode(b(0x08, 0x03, 0x12, 0x04, 'n', 'o', 'n', 'e')), UpdateState.MERGING, "merging with a string none");
            // the word only exactly: no other bytes around it
            eq(UpdateState.decode(b(0x04, 'n', 'o', 'n', 'e')), UpdateState.UNKNOWN, "a control byte before none");
            eq(UpdateState.decode(b(' ', 'n', 'o', 'n', 'e')), UpdateState.UNKNOWN, "a space before none");
            eq(UpdateState.decode(b('n', 'o', 'n', 'e', '\n', '\n')), UpdateState.UNKNOWN, "two newlines after none");
            eq(UpdateState.decode(b('m', 'e', 'r', 'g', 'i', 'n', 'g', ' ')), UpdateState.UNKNOWN, "a space after merging");
            eq(UpdateState.decode(b(0x08, 0x03, 'n', 'o', 'n', 'e')), UpdateState.UNKNOWN, "merging, then bytes that are no field");
            // random files (the review's fuzz, smaller): never an exception, always a state number or UNKNOWN
            java.util.Random rnd = new java.util.Random(1);
            for (int i = 0; i < 200_000; i++) {
                byte[] r = new byte[rnd.nextInt(14)];
                rnd.nextBytes(r);
                if (rnd.nextInt(4) == 0 && r.length > 1) r[0] = 0x08;
                int st = UpdateState.decode(r);
                check(st >= UpdateState.UNKNOWN && st < 8, "state " + st);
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
            eq(UpdateState.decode(rich), 3, "state among other fields");
            eq(UpdateState.decode(b(0x42, 0x01, 0x61)), UpdateState.NONE, "only a fingerprint = None");
            eq(UpdateState.decode(b(0x08)), UpdateState.UNKNOWN, "cut varint");
            eq(UpdateState.decode(b(0x08, 0x08)), UpdateState.UNKNOWN, "state out of range");
            eq(UpdateState.decode(b(0x09, 1, 2, 3, 4, 5, 6, 7, 8)), UpdateState.UNKNOWN, "state as fixed64");
            eq(UpdateState.decode(b(0x42, 0x09, 0x61)), UpdateState.UNKNOWN, "string longer than the file");
            eq(UpdateState.decode(b(0x00, 0x00)), UpdateState.UNKNOWN, "field 0");
            eq(UpdateState.decode(b(0x13)), UpdateState.UNKNOWN, "group wire type");
            eq(UpdateState.decode(b(0xff)), UpdateState.UNKNOWN, "garbage");
        });

        t("ota: no update (no state file, empty file, word none, None with other fields): ota ok, no leftovers, plans", () -> {
            Scenario s = hb("otanone");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "no state file");
            eq(line(p, "ota").level, Engine.OK, "ota line");
            check(line(p, "ota").text.contains("update state none"), line(p, "ota").text);
            eq(line(p, "leftover").level, Engine.OK, "leftover line");
            for (byte[] c : new byte[][] {new byte[0], "none".getBytes(StandardCharsets.US_ASCII), b(0x42, 0x01, 0x61), b(0x08, 0x07)}) {
                state(s, c);
                p = plan(s);
                eq(failing(p), null, "state " + c.length + " bytes");
                eq(line(p, "ota").level, Engine.OK, "ota line, state " + c.length + " bytes");
            }
        });

        t("ota: every pending update state refuses as ota, even without the boot indicator", () -> {
            Scenario s = hb("otapending");
            String[] names = {"", "", "unverified", "merging", "merge-needs-reboot", "", "merge-failed"};
            for (int st : new int[] {2, 3, 4, 6}) {
                state(s, b(0x08, st));
                refused(s, "ota", names[st]);
            }
        });

        t("ota: merge-completed (a merge finished in recovery, libsnapshot's next update acknowledges it) is not pending; with the boot indicator still there it is", () -> {
            Scenario s = hb("otamc");
            state(s, b(0x08, 0x05));
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            eq(line(p, "ota").level, Engine.OK, "ota line");
            check(line(p, "ota").text.contains("update state merge-completed"), line(p, "ota").text);
            s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
            refused(s, "ota", "merge-completed");
        });

        t("ota: the boot HAL's Virtual A/B message of the HB G0130 / X50 G0111 stock misc (misc+32 KiB): merge status none, shown in the misc line", () -> {
            Misc.Vab v = Misc.decodeVab(Scenario.STOCK_VAB);
            eq(v.version + " " + Long.toHexString(v.magic) + " " + v.mergeStatus + " " + v.sourceSlot, "2 56740ab0 0 0", "decoded");
            eq(Bin.hex(java.util.Arrays.copyOf(Scenario.STOCK_VAB, 7)), "02b00a74560000", "the dump bytes");
            Scenario s = hb("otavab");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            check(line(p, "misc").text.endsWith("; boot HAL merge status none (0), source slot a"), line(p, "misc").text);
            // the BCAB bitfield's merge_status (bits 6..8 at 0x800, never written by libboot_control) is not the HAL's word
            java.io.File mf = s.d.f(s.d.byName("misc"));
            byte[] misc = java.nio.file.Files.readAllBytes(mf.toPath());
            int bits = (misc[2048 + 9] & 0xff) | (misc[2048 + 10] & 0xff) << 8 | 3 << 6;
            misc[2048 + 9] = (byte) bits;
            misc[2048 + 10] = (byte) (bits >> 8);
            Bin.put32le(misc, 2048 + 28, Bin.crc32(misc, 2048, 28));
            java.nio.file.Files.write(mf.toPath(), misc);
            eq(failing(plan(s)), null, "BCAB merge bits");
        });

        t("ota: the boot HAL says snapshotted (from the other slot) or merging (misc+32 KiB): refuses as ota with nothing in /metadata/ota", () -> {
            Scenario s = hb("otahal");
            mergeStatus(s, 2);
            refused(s, "ota", "boot HAL merge status snapshotted (2)");
            for (int src : new int[] {0, 1}) {
                vab(s, 2, Misc.VAB_MAGIC, 3, src);
                refused(s, "ota", "boot HAL merge status merging (3)");
            }
        });

        t("ota: snapshotted written from the running slot is none, as libboot_control reports it (the slot reverted, the snapshot is dropped at boot)", () -> {
            Scenario s = hb("otahalsrc");
            vab(s, 2, Misc.VAB_MAGIC, 2, 0);
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            check(line(p, "misc").text.endsWith("; boot HAL merge status none (0), snapshotted (2) from the running source slot a"), line(p, "misc").text);
            String[] names = {"none", "unknown", "snapshotted", "merging", "cancelled"};
            for (int m : new int[] {0, 1, 4}) {
                vab(s, 2, Misc.VAB_MAGIC, m, 1);
                p = plan(s);
                eq(failing(p), null, "merge status " + m + ": " + p.checks);
                check(line(p, "misc").text.endsWith("; boot HAL merge status " + names[m] + " (" + m + "), source slot b"), line(p, "misc").text);
            }
        });

        t("ota: Misc.Vab.status is libboot_control's GetMiscVirtualAbMergeStatus on either running slot", () -> {
            for (int cur = 0; cur < 2; cur++)
                for (int src = 0; src < 2; src++)
                    for (int m = 0; m <= 4; m++) {
                        byte[] r = Scenario.STOCK_VAB.clone();
                        r[5] = (byte) m;
                        r[6] = (byte) src;
                        Misc.Vab v = Misc.decodeVab(r);
                        eq(v.status(cur), m == Misc.MERGE_SNAPSHOTTED && src == cur ? Misc.MERGE_NONE : m, "status " + m + " from " + src + " on " + cur);
                        eq(Misc.mergeInUse(v.status(cur)), m == 3 || m == 2 && src != cur, "in use " + m + " from " + src + " on " + cur);
                    }
        });

        t("ota: no Virtual A/B message of the boot HAL at misc+32 KiB (zeros, other version or magic, no MergeStatus): refused as misc, nothing planned", () -> {
            Scenario s = hb("otahalbad");
            Object[][] bad = {{0, 0L, 0, "version 0, magic 0x00000000"}, {1, Misc.VAB_MAGIC, 0, "version 1, magic 0x56740ab0"},
                    {2, Misc.VAB_MAGIC ^ 1, 0, "version 2, magic 0x56740ab1"}, {2, 0x56740AB0L << 8 & 0xffffffffL, 0, "magic 0x740ab000"},
                    {2, Misc.VAB_MAGIC, 5, "merge status 5 is no MergeStatus"}, {2, Misc.VAB_MAGIC, 0xff, "merge status 255 is no MergeStatus"}};
            for (Object[] b : bad) {
                vab(s, (Integer) b[0], (Long) b[1], (Integer) b[2], 0);
                refused(s, "misc", "cannot read the boot HAL's merge status in misc: ");
                refused(s, "misc", (String) b[3]);
                check(plan(s).lp == null, "planned " + java.util.Arrays.toString(b));
            }
        });

        t("ota: stale -cow while the boot HAL says merging: refused as ota, nothing planned", () -> {
            Scenario s = hb("otahalcow");
            s.addCow("system_a-cow");
            s.put("/metadata/ota/state", new byte[0]);
            mergeStatus(s, 3);
            refused(s, "ota", "boot HAL merge status merging (3)");
            check(plan(s).lp == null, "planned");
        });

        t("ota: the boot indicator seen by only one of exists() and the listing of /metadata/ota (a getattr denial, a file that came after the listing) refuses", () -> {
            Scenario s = hb("otabootone");
            s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
            s.d.statDenied.add("/metadata/ota/snapshot-boot");
            refused(s, "ota", "/metadata/ota/snapshot-boot there");
            s.d.statDenied.clear();
            s.d.unlisted.add("/metadata/ota/snapshot-boot");
            refused(s, "ota", "/metadata/ota/snapshot-boot there");
        });

        t("ota: a state file the listing of /metadata/ota names while exists() denies it is still read: merging refuses", () -> {
            Scenario s = hb("otastateone");
            state(s, b(0x08, 0x03));
            s.d.statDenied.add("/metadata/ota/state");
            refused(s, "ota", "update state merging");
        });

        t("ota: /metadata/ota there but not readable: refused as ota, never read as nothing pending", () -> {
            Scenario s = hb("otaunread");
            s.d.unreadable.add("/metadata/ota");
            refused(s, "ota", "cannot read what an XGIMI update left: /metadata/ota cannot be read");
            check(plan(s).lp == null, "planned");
        });

        t("ota: the boot indicator alone refuses as ota", () -> {
            Scenario s = hb("otaboot");
            s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
            refused(s, "ota", "/metadata/ota/snapshot-boot");
        });

        t("ota: an update being prepared for the other slot (initiated) warns and plans", () -> {
            Scenario s = hb("otainit");
            state(s, b(0x08, UpdateState.INITIATED));
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan");
            eq(line(p, "ota").level, Engine.WARN, "ota line");
            check(line(p, "ota").text.contains("initiated"), line(p, "ota").text);
            eq(p.ending.toString(), "[/metadata/ota/state]", "what the install ends");
        });

        t("ota: a state file that cannot be decoded warns and plans (judged by the boot indicator and the snapshots)", () -> {
            Scenario s = hb("otabad");
            state(s, b(0xff));
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan");
            eq(line(p, "ota").level, Engine.WARN, "ota line");
            check(line(p, "ota").text.contains("unknown"), line(p, "ota").text);
        });

        t("ota: stale -cow leftovers of a finished update (state none) do not refuse: one info line with names and size, planned", () -> {
            Scenario s = hb("otastale");
            s.addCow("system_a-cow", "vendor_a-cow");
            state(s, new byte[0]);
            Engine.Plan p = plan(s);
            eq(fails(p), 0, "no refusal: " + p.checks);
            eq(line(p, "ota").level, Engine.OK, "ota line");
            eq(line(p, "leftover").level, Engine.INFO, "leftover line");
            check(line(p, "leftover").text.contains("system_a-cow, vendor_a-cow (2 MiB of super)"), line(p, "leftover").text);
            check(line(p, "super") != null && line(p, "super").level == Engine.OK, "not planned: " + p.checks);
        });

        t("ota: -cow with an undecodable state file and nothing else still counts as leftovers", () -> {
            Scenario s = hb("otastalebad");
            s.addCow("system_a-cow");
            state(s, b(0xff));
            refused(s, "leftover", "system_a-cow");
        });

        t("ota: -cow with the snapshot status file of its partition refuses as ota (the update still uses it)", () -> {
            Scenario s = hb("otasnap");
            s.addCow("system_a-cow", "vendor_a-cow");
            s.put("/metadata/ota/snapshots/vendor_a", b(0x08, 0x01));
            refused(s, "ota", "/metadata/ota/snapshots/vendor_a");
            eq(fails(plan(s)), 1, "one refusal");
        });

        for (String suf : DM_SUFFIXES)
            t("ota: -cow with a snapshot device " + suf + " stacked for its partition refuses as ota", () -> {
                Scenario s = hb("otadm");
                s.addCow("system_a-cow");
                s.put("/dev/block/mapper/system_a" + suf, new byte[512]);
                refused(s, "ota", "/dev/block/mapper/system_a" + suf);
            });

        t("ota: -cow while the boot indicator is there refuses once, as ota", () -> {
            Scenario s = hb("otacowboot");
            s.addCow("system_a-cow");
            s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
            Engine.Plan p = plan(s);
            check(failing(p).startsWith("ota:"), failing(p));
            eq(fails(p), 1, "one refusal: " + p.checks);
            check(line(p, "leftover") == null && line(p, "super") == null, "went on: " + p.checks);
        });

        t("ota: the Z9X G0082 on 6.15.58 with stale -cow (the 2026-11 user report): planned, a wrong id writes nothing, the right one installs", () -> {
            Scenario s = Z9xTests.z9xAt("otaz9x", "6.15.58");
            s.addCow("system_a-cow", "vendor_a-cow", "product_a-cow", "system_ext_a-cow");
            java.util.Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "check", null, DsuTests.QUIET), 0, "check rc");
            eq(RootMain.run(s.d, "install", "0".repeat(64), DsuTests.QUIET), 1, "install rc with a wrong id");
            eq(s.snapshot(), before, "written");
            String id = s.d.prop("sys.lumen.dsu.plan");
            s.d.props.put(Engine.FW_CONSENT, id);   // the user allowed the copy of the XGIMI files
            eq(RootMain.run(s.d, "install", id, DsuTests.QUIET), 0, "install rc " + s.d.log);
            eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
        });

        t("ota: real Z9X layout after a full 6.15.58 OTA: stale -cow cover all free super, so waiting or skipping them cannot help", () -> {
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
                m.parts.add(Scenario.part(x[0] + "_a", "group_oem_a", 0, 0));
                m.parts.add(Scenario.part(x[0] + "_b", "group_oem_b", sec, n));
                live.add(new long[] {sec, n});
                sec += (n + 2047) / 2048 * 2048;
            }
            long free = (end - sec) * 512, cowTotal = 0;
            for (String[] x : parts) {
                long want = Math.min(Long.parseLong(x[2]) / 4096 * 4096, (end - sec) * 512) / 512;
                if (want <= 0) continue;
                Lp.Partition c = Scenario.part(x[0] + "_b-cow", "cow", sec, want);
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
            byte[] head = Scenario.buildHead(m, 3, 65536, 4096);
            Lp.Geometry g = Lp.geometry(head);
            long left = Lp.freeBytes(Lp.busy(head, g), bd, 2048);
            check(free > 1800L << 20 && free < 2000L << 20, "free super before the OTA: " + (free >> 20) + " MiB");
            check(cowTotal >= free - (1L << 20), "COW in super " + (cowTotal >> 20) + " MiB of " + (free >> 20) + " MiB free");
            check(left < (16L << 20), "free next to the leftovers: " + (left >> 20) + " MiB");
            // a plan that cannot fit says in its refusal how much is free, the largest piece and what takes the rest,
            // per range with the metadata slots naming it (a refused unit's report is then readable on its own)
            Lp.Spec big = new Lp.Spec();
            big.sourceSuffix = "_b"; big.targetSuffix = "_a";
            big.fresh.put(Profile.SYSTEM, 3000L << 20);
            big.fresh.put(Profile.BLOBS, (long) Profile.Z9X.blobsSize);
            big.share.addAll(Profile.Z9X.share);
            big.drop.addAll(Profile.Z9X.drop);
            for (Lp.Partition c : m.parts) if (c.name.endsWith("-cow")) big.staleCow.add(c.name);
            String why = null;
            try { Lp.planInactive(head, big); } catch (Lp.LpException x) { why = x.getMessage(); }
            check(why != null && why.startsWith("no free region of " + (3000L << 20) + " bytes in super for system (")
                    && why.matches("(?s).* MiB free, largest piece \\d+ MiB of 4404 MiB; taken \\(MiB from the start, metadata slots\\):.*")
                    && why.contains(" vendor_b@0,1,2 ") && why.contains(" system_b@0,1,2 1-904") && why.contains("_b-cow@"), "refusal: " + why);
            check("chk_super_room".equals(CheckText.failKey("super", "no plan for slot a: " + why)), "on screen: no room");
            System.out.println("     Z9X after a full OTA: " + (free >> 20) + " MiB free before, " + (cowTotal >> 20) + " MiB stale -cow, "
                    + (left >> 20) + " MiB left (Lumen OS needs about 1000 MiB without Google services)");
        });
    }
}
