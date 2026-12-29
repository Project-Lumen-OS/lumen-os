// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.z9xAt;
import static org.lumen.dsuinstall.Updates.*;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SuperHead;

/**
 * An install into slot b that never started: the boot loader went back to the stock in slot a, and slot b keeps a table that names the whole
 * free space. The second try has to fit into the same space (a Z9X of a user had 415 of 4404 MiB left before).
 */
@ExtendWith(FreshFolder.class)
final class RetryTest {
    /** the Z9X spec of the Live image with Google services: system + blobs + add-on, as on a 1.1.0 beta */
    static LpPlan.Spec z9xGoogle(long system) {
        LpPlan.Spec sp = z9xSpec("_a", "_b");
        sp.fresh.put(Profile.SYSTEM, system);
        sp.fresh.put(Google.PART, 431L << 20);
        sp.drop.remove(Google.PART);
        return sp;
    }

    /** head with the plan's new table in its target slot's two copies, as the install's table step leaves it */
    static byte[] withTable(byte[] head, LpPlan p) {
        byte[] h = head.clone();
        for (long off : new long[] { p.primaryOffset, p.backupOffset }) {
            Arrays.fill(h, (int) off, (int) off + p.metadataMaxSize, (byte) 0);
            System.arraycopy(p.blob, 0, h, (int) off, p.blob.length);
        }
        return h;
    }

    /** real Z9X G0082 factory head: the first plan needs no old space; after it the retry plans the same table in slot b's old space */
    @Test
    void aSecondTryUsesTheSpaceOfTheFirst() throws Exception {
        LpPlan.Spec sp = z9xGoogle(1090953216L);
        LpPlan p1 = LpPlan.of(z9xHead(1), sp);
        assertWithMessage("first plan reused " + p1.reusedOld).that(p1.reusedOld).isEmpty();
        byte[] h = withTable(z9xHead(1), p1);
        Lp.Geometry g = Lp.geometry(h);
        long freeOld = new LpSpace(LpSpace.taken(h, (slot, p) -> false), Lp.readSlot(h, 0, false).bdevs.get(0), 2048).freeBytes();
        assertWithMessage("the old rule left " + (freeOld >> 20) + " MiB").that(freeOld < (500L << 20)).isTrue();
        LpPlan p2 = LpPlan.of(h, sp);
        assertWithMessage("reused").that(p2.reusedOld.toString()).isEqualTo("[system_b@1, lumen_blobs_b@1, lumen_gapps_addon_b@1]");
        assertWithMessage("the retry writes the table of the first plan").that(p2.newTableSha256).isEqualTo(p1.newTableSha256);
        for (int sl : new int[] { 0, 2 })
            for (int c = 0; c < 2; c++)
                for (Lp.Partition q : Lp.readSlot(h, sl, c == 1).parts)
                    for (Lp.Extent e : q.extents)
                        for (Sectors pl : p2.placed.values())
                            assertWithMessage(pl + " over " + q.name + "@" + sl).that(pl.start() >= e.targetData + e.numSectors || pl.end() <= e.targetData).isTrue();
        assertWithMessage("vendor shared").that(p2.table.find("vendor_b").extents.get(0).targetData).isEqualTo(Lp.readSlot(h, 0, false).find("vendor_a").extents.get(0).targetData);
    }

    /** a layout that fits without the old table's space never touches it (the plan of a working install stays the same) */
    @Test
    void theOldSpaceIsTakenOnlyWhenNeeded() throws Exception {
        // slot b's old table names 200 MiB of free space right behind stock, only there; 1891 MiB are free
        Lp.Metadata m = Lp.readSlot(z9xHead(1), 1, false);
        long at = 2513L << 11, n = 200L << 11;
        for (Lp.Partition q : m.parts) if (q.name.equals("system_b")) q.extents.add(new Lp.Extent(n, 0, at, 0));
        LpPlan old = new LpPlan();
        old.blob = Lp.serialize(m); old.primaryOffset = Lp.slotOffsets(Lp.geometry(z9xHead(1)), 1)[0];
        old.backupOffset = Lp.slotOffsets(Lp.geometry(z9xHead(1)), 1)[1]; old.metadataMaxSize = Lp.geometry(z9xHead(1)).maxSize;
        byte[] h = withTable(z9xHead(1), old);
        LpPlan p = LpPlan.of(h, z9xGoogle(1002541056L));
        assertWithMessage("reused " + p.reusedOld).that(p.reusedOld).isEmpty();
        for (Sectors pl : p.placed.values()) assertWithMessage(pl + " in the old space").that(pl.start() >= at + n).isTrue();
    }

    /** a bigger image than the old one still fits; one that needs more than super has is refused with the old table counted */
    @Test
    void aBiggerImageOnTheSecondTry() throws Exception {
        LpPlan p1 = LpPlan.of(z9xHead(1), z9xGoogle(1002541056L));
        byte[] h = withTable(z9xHead(1), p1);
        LpPlan p2 = LpPlan.of(h, z9xGoogle(1300L << 20));
        assertWithMessage("reused " + p2.reusedOld).that(p2.reusedOld.contains("system_b@1")).isTrue();
        String why = "";
        try { LpPlan.of(h, z9xGoogle(1900L << 20)); } catch (Lp.LpException x) { why = x.getMessage(); }
        assertWithMessage("refusal: " + why).that(why.contains("no free region") && why.endsWith("slot 1's old table counted as free")).isTrue();
    }

    /** what the running or the spare table names stays taken, the old table's COW partitions stay taken without proof */
    @Test
    void whatOtherTablesNameStaysTaken() throws Exception {
        LpPlan p1 = LpPlan.of(z9xHead(1), z9xGoogle(1090953216L));
        Lp.Metadata m = Lp.parse(p1.blob, 0, p1.blob.length);
        Sectors sy = p1.placed.get("system_b");
        // the same table with its system_b as a COW partition of an update into slot b: not free without staleOld
        for (Lp.Partition q : m.parts) if (q.name.equals("system_b")) { q.name = "system_b-cow"; q.group = "cow"; }
        Lp.Group cow = new Lp.Group(); cow.name = "cow"; m.groups.add(cow);
        LpPlan withCow = new LpPlan();
        withCow.blob = Lp.serialize(m); withCow.primaryOffset = p1.primaryOffset; withCow.backupOffset = p1.backupOffset;
        withCow.metadataMaxSize = p1.metadataMaxSize;
        byte[] h = withTable(z9xHead(1), withCow);
        String why = "";
        try { LpPlan.of(h, z9xGoogle(1090953216L)); } catch (Lp.LpException x) { why = x.getMessage(); }
        assertWithMessage("old COW counted free: " + why).that(why.contains("no free region") && why.contains("system_b-cow@1 " + (sy.start() * 512 >> 20))).isTrue();
        // the spare table (metadata slot 2) naming the old space keeps it taken
        byte[] h2 = withTable(z9xHead(1), p1);
        long[] off2 = Lp.slotOffsets(Lp.geometry(h2), 2);
        for (long o : off2) {
            Arrays.fill(h2, (int) o, (int) o + p1.metadataMaxSize, (byte) 0);
            System.arraycopy(p1.blob, 0, h2, (int) o, p1.blob.length);
        }
        why = "";
        try { LpPlan.of(h2, z9xGoogle(1090953216L)); } catch (Lp.LpException x) { why = x.getMessage(); }
        assertWithMessage("spare table ignored: " + why).that(why.contains("no free region") && why.contains("system_b@1,2")).isTrue();
    }

    /** the fake Z9X on the real factory head: install, slot b never starts, the retry from Live installs again; stock and spare table untouched */
    @Test
    void theSecondTryInstalls() throws Exception {
        Scenario s = z9xAt("6.15.62");
        useHead(s, z9xHead(64));
        String id = checkOk(s);
        assertWithMessage("first install rc " + s.d.log).that(run(s, "install", id)).isEqualTo(0);
        byte[] after;
        try (Blk bk = new Blk.Raf(s.d.f(s.d.byName("super")).getPath(), false, 0)) { after = bk.read(0, s.head.length); }
        Lp.Metadata t1 = Lp.readSlot(after, 1, false);
        assertWithMessage("no system_b in slot 1").that(t1.find("system_b") != null && !t1.find("system_b").extents.isEmpty()).isTrue();
        // the fake image is small: the spare table names the free tail behind the old install, so the retry fits
        // only in slot b's old space, as the real 1.1 image with Google services does on the real factory layout
        long tail = 0;
        for (Lp.Partition q : t1.parts) for (Lp.Extent e : q.extents) tail = Math.max(tail, e.targetData + e.numSectors);
        tail = (tail + 2047) / 2048 * 2048;
        Lp.Geometry g = Lp.geometry(after);
        Lp.Metadata spare = Lp.readSlot(after, 2, false);
        spare.parts.add(SuperHead.part("lumen_test_fill", "default", tail, spare.bdevs.get(0).size / 512 - tail));
        writeSlot(after, g, 2, spare, true, true);
        Scenario r = z9xAt("6.15.62");
        useHead(r, after);
        Plan p = install(r);
        assertThat(p.lp.reusedOld).contains("system_b@1");
        assertThat(line(p, "super").text).contains("in the space of slot b's old system_b@1");
    }
}
