// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.dir;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.fails;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.refused;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.z9xAt;
import static org.lumen.dsuinstall.Updates.*;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SuperHead;
import org.lumen.snapshot.UpdateState;

/**
 * The copies that a finished update of the stock leaves in super. They are cleared the way Android does it when the next update starts,
 * and every doubt keeps them and refuses the install.
 */
@ExtendWith(FreshFolder.class)
final class CowClearTest {
    /** the HB fake with stale system_a-cow + vendor_a-cow of a finished update (state None, nothing else left) */
    static Scenario stale() throws Exception {
        Scenario s = hb();
        s.addCow("system_a-cow", "vendor_a-cow");
        s.put("/metadata/ota/state", new byte[0]);
        return s;
    }

    /** what is in super beside the partitions of the stock, and what a finished update may have left of it */
    @Test
    void whatIsALeftover() throws Exception {
        String system = "system_a-cow", vendor = "vendor_a-cow";
        String[][] cleared = {{}, {system}, {system, vendor}, {"product_a-cow"}};
        // of the other slot, and of partitions that the running table does not have
        String[][] kept = {{"system_b-cow"}, {"odm_a-cow"}, {system, "odm_a-cow"}};
        for (String[] copies : cleared) {
            Scenario s = hb();
            if (copies.length > 0) s.addCow(copies);
            s.put("/metadata/ota/state", new byte[0]);
            Plan p = plan(s);
            assertWithMessage(Arrays.toString(copies)).that(failing(p)).isNull();
            assertThat(p.lp.cleared).containsExactlyElementsIn(copies);
        }
        for (String[] copies : kept) {
            Scenario s = hb();
            s.addCow(copies);
            s.put("/metadata/ota/state", new byte[0]);
            keepsRefusal(s, copies[copies.length - 1]);
        }
        for (int inUse : new int[] {Misc.MERGE_SNAPSHOTTED, Misc.MERGE_MERGING}) {
            Scenario s = stale();
            Updates.mergeStatus(s, inUse);
            refused(s, "ota", Misc.mergeName(inUse));
        }
    }

    /** refused as leftover with nothing written: the check names the reason, an install with any id changes nothing */
    static void keepsRefusal(Scenario s, String why) throws Exception {
        refused(s, "leftover", why);
        Plan p = plan(s);
        assertWithMessage("planned: " + p.checks).that(p.id == null && p.lp == null).isTrue();
        assertWithMessage("one refusal: " + p.checks).that(fails(p)).isEqualTo(1);
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        assertWithMessage("install rc").that(run(s, "install", "0".repeat(64))).isEqualTo(1);
        assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super written").that(Arrays.equals(s.superBytes(), sup)).isTrue();
        assertWithMessage("unmapped: " + s.d.events).that(s.d.events.stream().noneMatch(e -> e.startsWith("dmRemove"))).isTrue();
    }

    // ------------------------------------------------------------------------------------ the fake HB, every rule
    /** stale -cow of a finished update (state none): planned without them, info line, stock table kept */
    @Test
    void theNewTableIsMadeWithoutThem() throws Exception {
        Scenario s = stale();
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        Check c = line(p, "leftover");
        assertWithMessage("leftover line").that(c.level).isEqualTo(Check.INFO);
        assertWithMessage(c.text).that(c.text.contains("system_a-cow, vendor_a-cow (2 MiB of super)") && c.text.contains("the stock table stays as it is")).isTrue();
        assertWithMessage("cleared").that(p.lp.cleared.toString()).isEqualTo("[system_a-cow, vendor_a-cow]");
        noCowIn(p.lp.table);
        assertWithMessage("source table").that(p.lp.sourceTableSha256).isEqualTo(Lp.readSlot(s.head, 0, false).sha256);
        assertWithMessage("no plan id").that(p.id).isNotNull();
        assertThat(line(p, "super").text).contains("without the space of system_a-cow, vendor_a-cow");
    }

    /** an empty cow group with no COW partition is carried as before; without leftovers the plan id has no cleared line */
    @Test
    void withoutLeftoversNothingIsCleared() throws Exception {
        Scenario s = hb();
        Plan p = plan(s);
        assertWithMessage("plan").that(failing(p)).isNull();
        assertWithMessage("cleared " + p.lp.cleared).that(p.lp.cleared.isEmpty() && p.lp.freeBytesKept == p.lp.freeBytesBefore).isTrue();
    }

    /** an update was begun since (initiated): Android ends it and clears them, and so does the install */
    @Test
    void aBegunUpdateClearsThem() throws Exception {
        Scenario s = stale();
        s.put("/metadata/ota/state", Updates.b(0x08, UpdateState.INITIATED));
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        assertThat(p.lp.cleared).containsExactly("system_a-cow", "vendor_a-cow");
        assertThat(p.ending).containsExactly("/metadata/ota/state");
        s.put("/metadata/ota/snapshots/odm_a", new byte[1]);
        keepsRefusal(s, "has a snapshot of odm_a, which is not of slot b");
    }

    /** state cancelled or undecodable keeps the refusal */
    @Test
    void anotherStateKeepsThem() throws Exception {
        Scenario s = stale();
        s.put("/metadata/ota/state", Updates.b(0x08, 7));
        keepsRefusal(s, "update state is cancelled, not none");
        s.put("/metadata/ota/state", Updates.b(0xff));
        keepsRefusal(s, "update state is unknown");
    }

    /** merge-completed clears like none (libsnapshot's next update acknowledges it); with the boot indicator it stays pending */
    @Test
    void aFinishedMergeClearsThem() throws Exception {
        Scenario s = stale();
        s.put("/metadata/ota/state", Updates.b(0x08, 0x05));
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        assertWithMessage("leftover line").that(line(p, "leftover").level).isEqualTo(Check.INFO);
        assertWithMessage("cleared").that(p.lp.cleared.toString()).isEqualTo("[system_a-cow, vendor_a-cow]");
        s.put("/metadata/ota/snapshot-boot", "_b".getBytes(StandardCharsets.US_ASCII));
        refused(s, "ota", "merge-completed");
        assertWithMessage("planned with the boot indicator").that(plan(s).lp).isNull();
    }

    // the paths written out (not Snapshots.UPDATE_FILES): RemoveAllUpdateState's files besides snapshot-boot (that one
    // is pending, UpdateTest), the QPR1 names stock 6.15.58 / 6.15.62 update_engine carries and the QPR2 one
    /** a file that the stock removes when it has cleaned up */
    @Test
    void aMarkerFileKeepsThem() throws Exception {
        for (String f : new String[] {"/metadata/ota/rollback-indicator", "/metadata/ota/allow-forward-merge",
                "/metadata/ota/old-partition-metadata", "/metadata/ota/snapshot-boot-without-slot-switch"}) {
            Scenario s = stale();
            s.put(f, new byte[0]);
            keepsRefusal(s, f + " is still there");
        }
    }

    /**
     * a marker file seen by only one of exists() and the listing of /metadata/ota (a getattr denial, a file that came after the listing) keeps the
     * refusal
     */
    @Test
    void aMarkerFileIsSeenEitherWay() throws Exception {
        for (int k = 0; k < 2; k++) {
            Scenario s = stale();
            String f = "/metadata/ota/rollback-indicator";
            s.put(f, new byte[0]);
            (k == 0 ? s.d.statDenied : s.d.unlisted).add(f);
            keepsRefusal(s, f + " is still there");
        }
    }

    /** snapshots/ or a COW device's holders that cannot be read, or /metadata/ota missing: refusal, never read as empty */
    @Test
    void whatCannotBeReadKeepsThem() throws Exception {
        Scenario s = stale();
        s.d.unreadable.add("/metadata/ota/snapshots");
        keepsRefusal(s, "/metadata/ota/snapshots/ cannot be read");
        Scenario s2 = stale();
        StockFiles.wipeTree(s2.d.f("/metadata/ota"));
        keepsRefusal(s2, "/metadata/ota is missing, although an update ran");
    }

    /** AndroidDevice.list: a folder it cannot read throws, a missing one is empty */
    @Test
    void aFolderThatCannotBeReadIsAnError() throws Exception {
        File w = dir();
        AndroidDevice ad = new AndroidDevice(new File(w, "work").getPath());
        File ok = new File(w, "ota"), closed = new File(w, "closed");
        new File(ok, "snapshots").mkdirs();
        closed.mkdirs();
        assertWithMessage("readable").that(ad.list(ok.getPath()).toString()).isEqualTo("[snapshots]");
        assertWithMessage("missing").that(ad.list(new File(w, "missing").getPath()).toString()).isEqualTo("[]");
        assertWithMessage("chmod").that(closed.setReadable(false, false)).isTrue();
        boolean threw = false;
        try { ad.list(closed.getPath()); } catch (IOException e) { threw = e.getMessage().endsWith("cannot be read"); }
        closed.setReadable(true, false);
        assertWithMessage("an unreadable folder read as empty").that(threw || "root".equals(System.getProperty("user.name"))).isTrue();
    }

    /** a snapshot status file of any partition keeps the refusal */
    @Test
    void aSnapshotFileKeepsThem() throws Exception {
        Scenario s = stale();
        s.put("/metadata/ota/snapshots/odm_a", Updates.b(0x08, 0x01));
        keepsRefusal(s, "snapshot status files are still there: odm_a");
    }

    /** a state file that cannot be read (a folder in its place) keeps the refusal */
    @Test
    void aStateThatCannotBeReadKeepsThem() throws Exception {
        Scenario s = stale();
        s.d.f("/metadata/ota/state").delete();
        assertWithMessage("mkdir").that(s.d.f("/metadata/ota/state").mkdirs()).isTrue();
        keepsRefusal(s, "the update state is unknown (unreadable: ");
    }

    /** the running table's backup copy that does not parse keeps the refusal, nothing written */
    @Test
    void aDamagedBackupTableKeepsThem() throws Exception {
        Scenario s = stale();
        long off = Lp.slotOffsets(Lp.geometry(s.head), 0)[1];
        s.head[(int) off + 300] ^= 0x01;   // a byte of its partition table: the tables checksum fails
        try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.seek(0); r.write(s.head); }
        boolean bad = false;
        try { Lp.readSlot(s.head, 0, true); } catch (Lp.LpException x) { bad = true; }
        assertWithMessage("the flipped byte left a valid copy").that(bad).isTrue();
        Lp.readSlot(s.head, 0, false);
        keepsRefusal(s, "the backup copy of the running table does not parse");
    }

    /** a COW extent one sector into a running partition is refused, one that only touches it is cleared */
    @Test
    void anOverlapOfOneSectorKeepsThem() throws Exception {
        Scenario s = stale();
        Lp.Metadata m = Lp.readSlot(s.head, 0, false);
        Lp.Extent sx = m.find("system_ext_a").extents.get(0);
        long end = sx.targetData + sx.numSectors;
        m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 0, end - 1, 0));
        setTable(s, m);
        keepsRefusal(s, "vendor_a-cow overlaps system_ext_a in the running table");
        m = Lp.readSlot(s.head, 0, false);
        m.find("vendor_a-cow").extents.remove(1);
        m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 0, end, 0));
        setTable(s, m);
        Plan p = plan(s);
        assertWithMessage("touching: " + p.checks).that(failing(p)).isNull();
        assertWithMessage("cleared").that(p.lp.cleared.toString()).isEqualTo("[system_a-cow, vendor_a-cow]");
    }

    /** COW partitions are found by their -cow name: one alone outside the cow group is a leftover refusal */
    @Test
    void aCopyIsFoundByItsName() throws Exception {
        Scenario s = hb();
        Lp.Metadata m = Lp.readSlot(s.head, 0, false);
        m.parts.add(SuperHead.part("system_a-cow", "default", 100000, 2048));
        setTable(s, m);
        s.put("/metadata/ota/state", new byte[0]);
        keepsRefusal(s, "left system_a-cow (1 MiB of super) in the stock table");
        keepsRefusal(s, "cannot be cleared safely: the cow group is missing");
    }

    /** the two copies of the running table differ: refusal */
    @Test
    void twoDifferentTablesKeepThem() throws Exception {
        Scenario s = stale();
        Lp.Metadata other = Lp.readSlot(s.head, 0, false);
        other.parts.remove(other.find("vendor_a-cow"));
        Lp.Geometry g = Lp.geometry(s.head);
        writeSlot(s.head, g, 0, other, false, true);
        try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.seek(0); r.write(s.head); }
        keepsRefusal(s, "the two copies of the running table differ");
    }

    /** a cow group with a size limit keeps the refusal */
    @Test
    void aLimitOfTheirGroupKeepsThem() throws Exception {
        Scenario s = stale();
        Lp.Metadata m = Lp.readSlot(s.head, 0, false);
        for (Lp.Group g : m.groups) if (g.name.equals("cow")) g.maxSize = 1L << 30;
        setTable(s, m);
        keepsRefusal(s, "the cow group is limited to 1073741824 bytes");
    }

    /** a -cow name outside the cow group, or another name inside it: refusal */
    @Test
    void nameAndGroupHaveToAgree() throws Exception {
        Scenario s = stale();
        Lp.Metadata m = Lp.readSlot(s.head, 0, false);
        m.find("vendor_a-cow").group = "default";
        setTable(s, m);
        keepsRefusal(s, "vendor_a-cow in group default: not a COW partition");
        m.find("vendor_a-cow").group = "cow";
        Lp.Partition x = SuperHead.part("odm_a", "cow", 90000, 2048);
        m.parts.add(x);
        setTable(s, m);
        keepsRefusal(s, "odm_a in group cow: not a COW partition");
    }

    /** a COW partition of the other slot or of no partition of the table: refusal */
    @Test
    void onlyCopiesOfTheRunningSlotAreCleared() throws Exception {
        Scenario s = hb();
        s.addCow("system_b-cow");
        s.put("/metadata/ota/state", new byte[0]);
        keepsRefusal(s, "system_b-cow is not of the running slot _a");
        Scenario s2 = hb();
        s2.addCow("odm_a-cow");
        s2.put("/metadata/ota/state", new byte[0]);
        keepsRefusal(s2, "odm_a-cow belongs to no partition odm_a");
        Scenario s3 = hb();
        Lp.Metadata m = Lp.readSlot(s3.head, 0, false);
        m.parts.add(SuperHead.part("odm_a", "group_oem_a", 0, 0));
        setTable(s3, m);
        s3.addCow("odm_a-cow");
        s3.put("/metadata/ota/state", new byte[0]);
        keepsRefusal(s3, "odm_a-cow belongs to no partition odm_a");
    }

    /** a COW extent over a running partition, or not linear: refusal */
    @Test
    void aCopyOverTheStockOrOnAnotherDevice() throws Exception {
        Scenario s = stale();
        Lp.Metadata m = Lp.readSlot(s.head, 0, false);
        Lp.Extent e = m.find("system_a").extents.get(0);
        m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 0, e.targetData + 8, 0));
        setTable(s, m);
        keepsRefusal(s, "vendor_a-cow overlaps system_a in the running table");
        m = Lp.readSlot(s.head, 0, false);
        m.find("vendor_a-cow").extents.remove(1);
        m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 1, 0, 0));   // LP_TARGET_TYPE_ZERO
        setTable(s, m);
        keepsRefusal(s, "vendor_a-cow has an extent that is not linear on super");
        m = Lp.readSlot(s.head, 0, false);
        m.find("vendor_a-cow").extents.remove(1);
        m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 0, 100000, 1));   // on a second block device
        setTable(s, m);
        keepsRefusal(s, "vendor_a-cow has an extent that is not linear on super");
    }

    /** a COW device held by another device or mounted keeps the refusal */
    @Test
    void aCopyThatIsHeldOrMounted() throws Exception {
        Scenario s = stale();
        s.d.holders.put("vendor_a-cow", new ArrayList<>(Arrays.asList("dm-42")));
        keepsRefusal(s, "/dev/block/mapper/vendor_a-cow is held by dm-42");
        Scenario s2 = stale();
        s2.d.running.put("system_a-cow", "/mnt/scratch");
        keepsRefusal(s2, "/dev/block/mapper/system_a-cow is mounted at /mnt/scratch");
    }

    /** install unmaps exactly the stale COW devices before the first write; the dry run only says WOULD */
    @Test
    void theyAreUnmappedBeforeTheFirstWrite() throws Exception {
        Scenario s = stale();
        String id = checkOk(s);
        Map<String, String> before = s.snapshot();
        byte[] sup0 = s.superBytes();
        assertWithMessage("dry rc").that(run(s, "dry", id)).isEqualTo(0);
        assertWithMessage("dry unmapped: " + s.d.events).that(s.d.events.stream().noneMatch(e -> e.startsWith("dmRemove"))).isTrue();
        assertWithMessage("dry run did not ask dmctl: " + s.d.events).that(s.d.events.contains("dmProbe system_a-cow") && s.d.events.contains("dmProbe vendor_a-cow")).isTrue();
        String dryLog = String.join("\n", s.d.log);
        assertWithMessage("dry log " + dryLog).that(dryLog.contains("WOULD: unmap system_a-cow (/dev/block/mapper/system_a-cow = /dev/block/dm-")
                && dryLog.contains(", holders: none; left by a finished XGIMI update, its space goes to slot b)")).isTrue();
        assertWithMessage("dry wrote").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("dry wrote super").that(Arrays.equals(s.superBytes(), sup0)).isTrue();
        s.d.events.clear();
        assertWithMessage("install rc " + s.d.log).that(run(s, "install", id)).isEqualTo(0);
        List<String> ev = s.d.events;
        int first = -1;
        for (int i = 0; i < ev.size(); i++) if (ev.get(i).startsWith("hal ") || ev.get(i).startsWith("write-open")) { first = i; break; }
        int a = ev.indexOf("dmRemove system_a-cow"), v = ev.indexOf("dmRemove vendor_a-cow");
        assertWithMessage("order: " + ev).that(a >= 0 && v >= 0 && first > Math.max(a, v)).isTrue();
        assertWithMessage("unmapped only the two: " + ev).that(ev.stream().filter(e -> e.startsWith("dmRemove")).count()).isEqualTo(2L);
        assertWithMessage("dm " + s.d.dm.keySet()).that(s.d.dm.containsKey("system_a") && s.d.dm.containsKey("vendor_a") && !s.d.dm.containsKey("system_a-cow")).isTrue();
        byte[] sup1 = s.superBytes();
        Lp.Geometry g = Lp.geometry(s.head);
        for (long off : Lp.slotOffsets(g, 0))
            assertWithMessage("running table copy at " + off).that(Arrays.equals(Arrays.copyOfRange(sup0, (int) off, (int) off + g.maxSize), Arrays.copyOfRange(sup1, (int) off, (int) off + g.maxSize))).isTrue();
        Lp.Metadata nt = Lp.readSlot(sup1, 1, false);
        noCowIn(nt);
        for (Lp.Partition q : Lp.readSlot(sup0, 0, false).parts) {
            if (q.name.endsWith("-cow")) continue;
            for (Lp.Extent e : q.extents)
                assertWithMessage(q.name + " bytes changed").that(Arrays.equals(Arrays.copyOfRange(sup0, (int) (e.targetData * 512), (int) ((e.targetData + e.numSectors) * 512)),
                        Arrays.copyOfRange(sup1, (int) (e.targetData * 512), (int) ((e.targetData + e.numSectors) * 512)))).isTrue();
        }
    }

    /** a COW device the kernel keeps at install: stops before any write, nothing written */
    @Test
    void aCopyThatTheKernelKeepsStopsTheInstall() throws Exception {
        Scenario s = stale();
        String id = checkOk(s);
        s.d.dmOpen.add("vendor_a-cow");
        Map<String, String> before = s.snapshot();
        byte[] sup0 = s.superBytes();
        assertWithMessage("install rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("events " + s.d.events).that(s.d.events.contains("dmRemove refused vendor_a-cow")).isTrue();
        assertWithMessage("wrote: " + s.d.events).that(s.d.events.stream().noneMatch(e -> e.startsWith("hal ") || e.startsWith("write-open") || e.startsWith("dmCreate"))).isTrue();
        assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super").that(Arrays.equals(s.superBytes(), sup0)).isTrue();
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
        String rep = new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8);
        assertThat(rep).contains("FAILED at leftover: /dev/block/mapper/vendor_a-cow is in use and cannot be unmapped");
    }

    /** the same COW names in another metadata copy (the spare slot) stay taken */
    @Test
    void theSameNamesInTheSpareTableStayTaken() throws Exception {
        Scenario s = stale();
        // slot b's old table names system_b-cow at X (old leftovers, counted free there); the spare slot names
        // system_a-cow at X1 and system_b-cow at X2, the first free space: both must stay taken
        Lp.Metadata run = Lp.readSlot(s.head, 0, false);
        long end = 0;
        for (Lp.Partition q : run.parts) for (Lp.Extent e : q.extents) end = Math.max(end, e.targetData + e.numSectors);
        long x1 = (end + 2047) / 2048 * 2048, x2 = x1 + 8192;
        Lp.Metadata tgt = Lp.readSlot(s.head, 1, false);
        tgt.parts.add(SuperHead.part("system_b-cow", "cow", x2, 8192));
        Lp.Group cg = new Lp.Group(); cg.name = "cow"; tgt.groups.add(cg);
        Lp.Metadata spare = Lp.readSlot(s.head, 2, false);
        spare.find("system_a-cow").extents.clear();
        spare.find("system_a-cow").extents.add(new Lp.Extent(8192, 0, x1, 0));
        spare.parts.add(SuperHead.part("system_b-cow", "cow", x2, 8192));
        Lp.Geometry g = Lp.geometry(s.head);
        writeSlot(s.head, g, 1, tgt, true, true);
        writeSlot(s.head, g, 2, spare, true, true);
        try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.seek(0); r.write(s.head); }
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        assertWithMessage("old").that(p.lp.ignoredOld.toString()).isEqualTo("[system_b-cow]");
        for (Sectors pl : p.lp.placed.values())
            assertWithMessage(pl + " over the spare slot's COW names").that(pl.start() >= x2 + 8192 || pl.end() <= x1).isTrue();
    }

    /** the old target table's COW counts only when it is in group cow and not mapped */
    @Test
    void anOldCopyThatIsMappedStaysTaken() throws Exception {
        Scenario s = stale();
        Lp.Metadata m = Lp.readSlot(s.head, 1, false);
        m.parts.add(SuperHead.part("system_b-cow", "cow", 100000, 2048));
        m.parts.add(SuperHead.part("vendor_b-cow", "cow", 102048, 2048));
        m.parts.add(SuperHead.part("product_b-cow", "default", 104096, 2048));
        s.d.dm.put("vendor_b-cow", new ArrayList<>());
        assertWithMessage("old COW").that(Snapshots.staleOld(s.d, m, null).toString()).isEqualTo("[system_b-cow]");
    }


    /** a Z9X after two updates of the stock: nothing of the stock changes, and both copies are unmapped first */
    @Test
    void theInstallAfterTwoUpdates() throws Exception {
        Scenario s = z9xAt("6.15.58");
        useHead(s, afterOtas(64, 2));
        s.put("/metadata/ota/state", new byte[0]);
        Plan p = install(s);
        assertThat(p.lp.cleared).containsExactly("system_a-cow", "vendor_a-cow");
        assertThat(p.lp.ignoredOld).containsExactly("system_b-cow", "vendor_b-cow");
        assertThat(unmapped(s)).containsExactly("dmRemove system_a-cow", "dmRemove vendor_a-cow").inOrder();
    }

    /** the same after one update, with the stock in slot b: Lumen OS goes to slot a */
    @Test
    void theInstallAfterOneUpdate() throws Exception {
        Scenario s = z9xAt("6.15.58");
        runOnB(s);
        useHead(s, afterOtas(64, 1), 1);
        Plan p = install(s);
        assertThat(p.t).isEqualTo("_a");
        assertThat(p.lp.cleared).containsExactly("system_b-cow", "vendor_b-cow");
        assertThat(p.lp.ignoredOld).isEmpty();
        assertThat(p.lp.table.find("system_a").group).isEqualTo("group_oem_a");
        assertThat(unmapped(s)).containsExactly("dmRemove system_b-cow", "dmRemove vendor_b-cow").inOrder();
    }

    private static List<String> unmapped(Scenario s) { return s.d.events.stream().filter(e -> e.startsWith("dmRemove")).collect(Collectors.toList()); }
}
