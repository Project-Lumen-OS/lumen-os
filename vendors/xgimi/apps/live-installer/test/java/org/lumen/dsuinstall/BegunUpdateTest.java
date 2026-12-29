// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.installAt;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.x50At;
import static org.lumen.dsuinstall.Installs.z9xAt;
import static org.lumen.dsuinstall.Updates.begin;
import static org.lumen.dsuinstall.Updates.cancel;

import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Lp;
import org.lumen.areas.SuperHead;

/**
 * An update of the stock that was begun and never applied: XGIMI loads a new firmware by itself, and the user starts Lumen OS Live meanwhile. It
 * holds all the free space of super from its first second. The install answered that Lumen OS does not fit, on a projector where it fits with room to spare.
 */
@ExtendWith(FreshFolder.class)
final class BegunUpdateTest {
    private static final String OTA = "/metadata/ota/", SNAPSHOTS = OTA + "snapshots/";
    private static final String[] FILES = {SNAPSHOTS + "product_b", SNAPSHOTS + "system_b", SNAPSHOTS + "system_ext_b", SNAPSHOTS + "vendor_b", OTA + "state"};

    /** a projector on which the stock has begun to load an update into slot b */
    private static Scenario begun() throws Exception {
        Scenario s = hb();
        begin(s, "_a", "_b");
        return s;
    }

    private static List<String> ended(Scenario s) { return s.d.events.stream().filter(e -> e.startsWith("end ")).map(e -> e.substring(4)).collect(Collectors.toList()); }

    /** the numbers of a Z9X HB (G0148) on 6.17.12, one second after the full update to 6.17.18 began, and the image that was refused there */
    @Test
    void theUpdateTo61718TakesAllTheSpace() throws Exception {
        Lp.Metadata m = new Lp.Metadata();
        m.major = 10; m.minor = 2; m.headerSize = 256; m.flags = Lp.HEADER_FLAG_VIRTUAL_AB; m.rawHeader = new byte[256];
        long[][] stock = {{2048, 1353616}, {1355776, 2688128}, {4044800, 115960}, {4161536, 6520}};
        for (int i = 0; i < stock.length; i++) {
            m.parts.add(SuperHead.part(Updates.PARTS[i] + "_a", "group_oem_a", stock[i][0], stock[i][1]));
            m.parts.add(SuperHead.part(Updates.PARTS[i] + "_b", "group_oem_b", 0, 0));
        }
        for (String g : new String[] {"default", "group_oem_a", "group_oem_b"}) {
            Lp.Group x = new Lp.Group();
            x.name = g; x.maxSize = g.equals("default") ? 0 : 3460300800L;
            m.groups.add(x);
        }
        Lp.BlockDevice bd = new Lp.BlockDevice();
        bd.firstLogicalSector = 2048; bd.alignment = 1048576; bd.size = 3464495104L; bd.name = "super";
        m.bdevs.add(bd);
        byte[] head = SuperHead.of(m, 3, 65536, 4096);
        Lp.Metadata b = Updates.inPlace(m, "_a", "_b");
        Lp.Group cow = new Lp.Group();
        cow.name = "cow";
        b.groups.add(cow);
        b.parts.add(SuperHead.part("system_b-cow", "cow", 4168056, 1356920));
        b.parts.add(SuperHead.part("vendor_b-cow", "cow", 5524976, 1241616));
        Updates.writeSlot(head, Lp.geometry(head), 1, b, true, true);

        LpPlan.Spec sp = new LpPlan.Spec();
        sp.fresh.put(Profile.SYSTEM, 657518592L + 5287936);   // 1.0.10-beta41 with the hash tree that a trial adds
        sp.fresh.put(Profile.BLOBS, (long) Scenario.HB.blobsSize);
        sp.fresh.put(Google.PART, 395 * Scenario.MIB);
        sp.share.addAll(Scenario.HB.share);
        String why = assertThrows(Lp.LpException.class, () -> LpPlan.of(head, sp)).getMessage();
        assertThat(why).startsWith("no free region of 662806528 bytes in super for system (0 MiB free, ");
        assertThat(CheckText.failKey("super", why)).isEqualTo("chk_super_room");
        sp.staleOld.addAll(Arrays.asList("system_b-cow", "vendor_b-cow"));
        LpPlan p = LpPlan.of(head, sp);
        assertThat(LpPlan.freeFor(head, sp)).isEqualTo(p.freeBytesBefore);
        assertThat(p.freeBytesKept).isEqualTo(0);
        assertThat(p.freeBytesBefore / 1000000).isEqualTo(1329);
        Updates.noCowIn(p.table);
        Updates.overlapsOnlyCow(head, p);
    }

    /** the install goes into that space, and ends the update first: a status file that stays would keep the recovery from the wipe */
    @Test
    void theInstallReplacesIt() throws Exception {
        Scenario s = begun();
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        assertThat(line(p, "ota").level).isEqualTo(Check.WARN);
        assertThat(line(p, "leftover").level).isEqualTo(Check.INFO);
        assertThat(line(p, "super").text).contains("0 MiB without the space of system_b-cow");
        assertThat(p.ending).containsExactlyElementsIn(FILES).inOrder();
        install(s);
        assertThat(ended(s)).containsExactlyElementsIn(FILES).inOrder();
        List<String> ev = s.d.events;
        assertThat(ev.indexOf("end " + FILES[0])).isGreaterThan(ev.indexOf("hal setUnbootable 1"));
        assertThat(ev.lastIndexOf("end " + OTA + "state")).isLessThan(ev.stream().filter(e -> e.startsWith("write-open")).map(ev::indexOf).min(Integer::compare).get());
        assertThat(s.d.list(SNAPSHOTS)).isEmpty();
        assertThat(s.d.readFile(OTA + "state")).isEmpty();
    }

    /** after its cancel nothing in /metadata tells of it, and its table still holds the space */
    @Test
    void aCancelledOneIsReplacedToo() throws Exception {
        Scenario s = begun();
        cancel(s, "_b");
        Plan p = install(s);
        assertThat(p.lp.ignoredOld).contains("system_b-cow");
        assertThat(p.ending).isEmpty();
        assertThat(ended(s)).isEmpty();
    }

    /** a compressed update keeps the old table beside its state while it is written */
    @Test
    void aCompressedOne() throws Exception {
        Scenario s = x50At("G0111", "1.3.38");
        begin(s, "_a", "_b");
        s.put(OTA + "old-partition-metadata", new byte[8]);
        install(s);
        assertThat(ended(s)).containsAtLeast(SNAPSHOTS + "vendor_b", OTA + "old-partition-metadata", OTA + "state").inOrder();
        assertThat(s.d.exists(OTA + "old-partition-metadata")).isFalse();
    }

    /** the stock runs from slot b with the leftovers of the update that brought it there, and the next one was begun for slot a */
    @Test
    void theOneAfterAFinishedOne() throws Exception {
        Scenario s = z9xAt("6.15.58");
        Updates.runOnB(s);
        Updates.useHead(s, Updates.afterOtas(64, 1), 1);
        begin(s, "_b", "_a");
        Plan p = install(s);
        assertThat(p.t).isEqualTo("_a");
        assertThat(p.lp.cleared).containsExactly("system_b-cow", "vendor_b-cow");
        assertThat(p.lp.ignoredOld).contains("system_a-cow");
        assertThat(ended(s)).contains(SNAPSHOTS + "system_a");
    }

    /** whatever does not look like an update that Android itself would cancel is left alone */
    @Test
    void aDoubtKeepsIt() throws Exception {
        String[][] doubts = {{SNAPSHOTS + "vendor_a", "has a snapshot of vendor_a, which is not of slot b"},
                {"/dev/block/mapper/system_b-base", "/dev/block/mapper/system_b-base of the update that was begun is there"},
                {OTA + "rollback-indicator", "rollback-indicator is still there"}, {OTA + "allow-forward-merge", "allow-forward-merge is still there"}};
        for (String[] x : doubts) {
            Scenario s = begun();
            s.put(x[0], new byte[1]);
            CowClearTest.keepsRefusal(s, x[1]);
            assertThat(ended(s)).isEmpty();
        }
        // cancelled, with something left: no update, but nobody can say what its space is
        Scenario s = begun();
        cancel(s, "_b");
        s.put(SNAPSHOTS + "system_b", new byte[1]);
        Installs.refused(s, "super", "the space of system_b-cow in slot b's old table stays taken: snapshot status files are still there: system_b");
    }

    /** the dry run names what it would end */
    @Test
    void theDryRunEndsNothing() throws Exception {
        Scenario s = begun();
        assertThat(run(s, "dry", checkOk(s))).isEqualTo(0);
        assertThat(ended(s)).isEmpty();
        assertThat(String.join("\n", s.d.log)).contains("WOULD: end the XGIMI update that was begun for slot b (" + SNAPSHOTS + "product_b, ");
        assertThat(s.d.list(SNAPSHOTS)).hasSize(4);
    }

    /** a file that does not go stops the install before anything is written, with the state still saying that there is an update to cancel */
    @Test
    void aFileThatStays() throws Exception {
        Scenario s = begun();
        String id = checkOk(s);
        s.d.keepsUpdateFile = SNAPSHOTS + "system_ext_b";
        Engine.Failure f = installAt(s, id, "check", e -> { });
        assertThat(f.stockSafe).isTrue();
        assertThat(s.d.events.stream().noneMatch(e -> e.startsWith("write-open"))).isTrue();
        assertThat(s.d.readFile(OTA + "state")).isNotEmpty();
        // the next try goes on with what is left
        s.d.keepsUpdateFile = null;
        assertThat(plan(s).ending).containsExactly(SNAPSHOTS + "system_ext_b", SNAPSHOTS + "vendor_b", OTA + "state").inOrder();
        install(s);
    }

    /** the paths that can be ended at all */
    @Test
    void whatCanBeEnded() {
        for (String yes : FILES) assertWithMessage(yes).that(Snapshots.endable(yes)).isTrue();
        for (String no : new String[] {SNAPSHOTS, SNAPSHOTS + "a/b", SNAPSHOTS + "..", OTA, OTA + "snapshot-boot", "/metadata/gsi/dsu/active", "/data/x"})
            assertWithMessage(no).that(Snapshots.endable(no)).isFalse();
    }
}
