// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;

/** What is left after an install that stops: the stock starts as before, or nothing is taken back that the new slot needs. */
@ExtendWith(FreshFolder.class)
final class FailureTest {
    /** the boot HAL refuses the switch: the wipe request and the table of slot b are taken back, and the stock slot was not touched */
    @Test
    void aRefusedSwitchIsTakenBack() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        byte[] misc0 = s.read("misc");
        Map<String, String> before = s.snapshot();
        s.d.failSetActive = true;
        assertThat(run(s, "install", id)).isEqualTo(1);
        assertThat(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
        assertThat(Arrays.copyOf(s.read("misc"), 2048)).isEqualTo(Arrays.copyOf(misc0, 2048));
        assertThat(s.slots().slots[0].toString()).isEqualTo("priority 15, tries 2, successful 1");
        assertWithMessage("tries of slot b").that(s.slots().slots[1].tries).isEqualTo(0);
        assertThat(Arrays.equals(Arrays.copyOf(s.superBytes(), s.head.length), s.head)).isTrue();
        assertWithMessage("the trial removed").that(s.d.gsiCalls).doesNotContain("wipe");
        for (String k : before.keySet()) if (k.endsWith("_a")) assertWithMessage(k).that(s.snapshot().get(k)).isEqualTo(before.get(k));
        for (String e : s.d.events) assertThat(e).isNotEqualTo("write-open /dev/block/by-name/vbmeta_a");
    }

    /** a stock vbmeta that already has flags 3 is not written again; the record of the stock is made all the same */
    @Test
    void anOpenStockVbmetaIsNotWrittenAgain() throws Exception {
        Scenario s = hb();
        Path pa = s.d.f(s.d.byName("vbmeta_a")).toPath();
        Files.write(pa, Avb.withFlags(Files.readAllBytes(pa), 3));
        String id = checkOk(s);
        Plan p = plan(s);
        assertWithMessage("vbmeta_a planned although it has flags 3").that(p.vbmetaStockNew).isNull();
        assertWithMessage("record " + p.stockRecord).that(p.stockRecord != null && p.stockRecord.startsWith("stock_slot=_a\nstock_system=")).isTrue();
        byte[] va0 = Files.readAllBytes(pa);
        assertWithMessage("" + s.d.log).that(run(s, "install", id)).isEqualTo(0);
        assertWithMessage("vbmeta_a changed").that(Arrays.equals(Files.readAllBytes(pa), va0)).isTrue();
        assertWithMessage("vbmeta_a written").that(s.d.log.stream().noneMatch(x -> x.startsWith("written: vbmeta_a"))).isTrue();
    }

    /** the boot HAL says yes and has changed nothing */
    @Test
    void aSwitchThatDidNotHappenIsTakenBack() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        s.d.noopSetActive = true;
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        byte[] misc = s.read("misc");
        assertWithMessage("wipe request left").that(Misc.isWipeRequest(Arrays.copyOf(misc, 2048))).isFalse();
        Misc.Bcab bc = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
        assertWithMessage("stock not first: " + bc.describe()).that(bc.slots[0].priority > bc.slots[1].priority).isTrue();
    }

    /** a boot HAL that takes only the priority away: with tries left the slot could still start */
    @Test
    void aSlotThatStaysBootableStopsTheInstall() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        s.d.zeroPriorityOnly = true;
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
        for (String k : before.keySet()) if (!k.equals("misc")) assertWithMessage(k).that(s.snapshot().get(k)).isEqualTo(before.get(k));
        assertWithMessage("super").that(Arrays.equals(sup, s.superBytes())).isTrue();
    }

    /** slot b may be active and cannot be closed again: it keeps its table and the wipe request, for half of them would start nothing */
    @Test
    void withoutAWayBackNothingIsTakenBack() throws Exception {
        for (String mode : new String[] {"bad switch", "HAL says no but switched"}) {
            Scenario s = hb();
            String id = checkOk(s);
            Plan p = plan(s);
            if (mode.startsWith("bad")) s.d.badActivate = true; else s.d.lieSetActive = true;
            s.d.noWayBack = true;
            assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
            assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed");
            byte[] misc = s.read("misc");
            assertWithMessage("wipe request taken back while slot b may be active").that(Misc.isWipeRequest(Arrays.copyOf(misc, 2048))).isTrue();
            byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
            assertWithMessage("slot b table taken back while slot b may be active").that(Lp.readSlot(head, 1, false).sha256).isEqualTo(p.lp.newTableSha256);
            assertWithMessage("slot b backup table").that(Lp.readSlot(head, 1, true).sha256).isEqualTo(p.lp.newTableSha256);
            assertWithMessage("slot a table").that(Lp.readSlot(head, 0, false).sha256).isEqualTo(Lp.readSlot(s.head, 0, false).sha256);
        }
    }

    /** a wrong switch, and a way back that answers yes and changes nothing: what is read counts */
    @Test
    void aWayBackIsJudgedByWhatIsRead() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        Plan p = plan(s);
        s.d.badActivate = true;
        s.d.noopWayBack = true;
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed");
        byte[] misc = s.read("misc");
        assertWithMessage("wipe request taken back while slot b is active").that(Misc.isWipeRequest(Arrays.copyOf(misc, 2048))).isTrue();
        byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
        assertWithMessage("slot b table taken back while slot b is active").that(Lp.readSlot(head, 1, false).sha256).isEqualTo(p.lp.newTableSha256);
    }

    /** an error after the switch was seen: slot b is what starts, so it keeps all it has */
    @Test
    void nothingIsTakenBackAfterTheSwitch() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        Plan p = plan(s);
        s.d.throwOnGsiWipe = true;
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed");
        byte[] misc = s.read("misc");
        assertWithMessage("wipe request taken back after the switch").that(Misc.isWipeRequest(Arrays.copyOf(misc, 2048))).isTrue();
        Misc.Bcab bc = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
        assertWithMessage("slot b not active: " + bc.describe()).that(bc.slots[1].priority > bc.slots[0].priority && bc.slots[1].tries > 0).isTrue();
        byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
        assertWithMessage("slot b table taken back after the switch").that(Lp.readSlot(head, 1, false).sha256).isEqualTo(p.lp.newTableSha256);
        assertWithMessage("slot b backup table").that(Lp.readSlot(head, 1, true).sha256).isEqualTo(p.lp.newTableSha256);
    }

    /** the boot HAL says no and has switched all the same: back to the stock, and everything is taken back */
    @Test
    void aSwitchThatTheHalDeniesIsTakenBack() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        byte[] misc0 = s.read("misc");
        s.d.lieSetActive = true;
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
        byte[] misc = s.read("misc");
        assertWithMessage("BCB not restored").that(Arrays.equals(Arrays.copyOf(misc, 2048), Arrays.copyOf(misc0, 2048))).isTrue();
        Misc.Bcab bc = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
        assertWithMessage("stock not first: " + bc.describe()).that(bc.slots[0].successful == 1 && bc.slots[0].tries > 0 && bc.slots[0].priority > bc.slots[1].priority).isTrue();
        assertWithMessage("slot b unbootable").that(bc.slots[1].tries).isEqualTo(0);
        assertWithMessage("LP metadata not restored").that(Arrays.equals(Arrays.copyOf(s.superBytes(), s.head.length), s.head)).isTrue();
    }

    @Test
    void aSlotThatCannotBeClosedStopsTheInstall() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        s.d.failUnbootable = true;
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super").that(Arrays.equals(sup, s.superBytes())).isTrue();
    }

    @Test
    void aDamagedTrialIsNeverWritten() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        try (Blk w = s.d.open(s.d.mapper("system_gsi"), true)) { w.write(12345, new byte[] {1, 2, 3}, 0, 3); }
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("no hash tree message: " + s.d.log).that(s.d.log.stream().anyMatch(x -> x.contains("hash tree"))).isTrue();
        assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super").that(Arrays.equals(sup, s.superBytes())).isTrue();
    }

    /**
     * Every write of an install goes wrong once, with an error and without one, alone and with all the writes after it. Until the switch the
     * stock starts as before, whatever is left in the other half; after it Lumen OS starts, and only a comfort is missing.
     */
    @Test
    void whicheverWriteFailsSomethingStarts() throws Exception {
        List<String> writes = new ArrayList<>();
        Scenario all = hb();
        all.d.props.put(Engine.STATS_CHOICE, "1");
        String same = checkOk(all);
        all.d.storage = (path, off, data) -> { writes.add(path.substring(path.lastIndexOf('/') + 1) + (all.d.setActiveCalls > 0 ? " after" : "")); return data; };
        assertThat(run(all, "install", same)).isEqualTo(0);
        assertThat(writes).containsAtLeast("optee_b", "vbmeta_b", "super", "misc", "misc after", "vbmeta_a after").inOrder();
        Map<String, String> right = all.snapshot();
        right.remove("misc");
        for (int k = 0; k < writes.size(); k++)
            for (int how = 0; how < 3; how++) {
                Scenario s = hb();
                s.d.props.put(Engine.STATS_CHOICE, "1");
                String id = checkOk(s);
                Map<String, String> before = s.snapshot();
                byte[] misc0 = s.read("misc");
                int bad = k, kind = how;
                int[] n = {0};
                s.d.storage = (path, off, data) -> {
                    int i = n[0]++;
                    if (i < bad || i > bad && kind != 2) return data;
                    if (kind > 0) throw new IOException("I/O error");
                    byte[] other = data.clone();
                    other[other.length / 2] ^= 1;
                    return other;
                };
                String what = writes.get(k) + ", write " + k + (how == 0 ? " changed" : how == 1 ? " failed" : " and all after it failed");
                int rc = run(s, "install", id);
                Map<String, String> after = s.snapshot();
                for (String part : before.keySet())
                    if (part.endsWith("_a") && !part.equals("vbmeta_a")) assertWithMessage(what + ": " + part).that(after.get(part)).isEqualTo(before.get(part));
                byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
                for (boolean backup : new boolean[] {false, true})
                    assertWithMessage(what + ": the stock table").that(Lp.readSlot(head, 0, backup).sha256).isEqualTo(Lp.readSlot(s.head, 0, backup).sha256);
                boolean switched = writes.get(k).endsWith("after");
                // the first write to a partition only marks it as unfinished: other bytes there are written over, and then the install is right
                boolean done = switched || how == 0 && rc == 0;
                assertWithMessage(what + ": " + s.d.log).that(rc).isEqualTo(done ? 0 : 1);
                assertWithMessage(what).that(s.d.prop("sys.lumen.dsu.state")).startsWith(done ? "done" : "failed");
                Misc.Slot a = s.slots().slots[0], b = s.slots().slots[1];
                after.remove("misc");
                if (done && !switched) assertWithMessage(what).that(after).isEqualTo(right);
                if (done) {
                    assertWithMessage(what).that(b.priority > a.priority && b.tries > 0).isTrue();
                    assertWithMessage(what).that(Misc.isWipeRequest(s.read("misc"))).isTrue();
                } else {
                    assertWithMessage(what).that(a.toString()).isEqualTo("priority 15, tries 2, successful 1");
                    assertWithMessage(what).that(b.tries + b.successful).isEqualTo(0);
                    assertWithMessage(what).that(after.get("vbmeta_a")).isEqualTo(before.get("vbmeta_a"));
                    if (how < 2) {
                        assertWithMessage(what + ": the wipe request").that(Arrays.copyOf(s.read("misc"), 2048)).isEqualTo(Arrays.copyOf(misc0, 2048));
                        assertWithMessage(what + ": the table of slot b").that(Arrays.equals(head, s.head)).isTrue();
                    }
                }
            }
    }

    /** The switch is refused and the storage takes the wipe request, but not its end: the next start would erase the stock's data. */
    @Test
    void aStockThatTheNextStartWouldEraseIsNotCalledSafe() throws Exception {
        for (int fails : new int[] {1, 99}) {
            Scenario s = hb();
            String id = checkOk(s);
            s.d.failSetActive = true;
            int[] n = {0};
            s.d.storage = (path, off, data) -> {
                if (path.endsWith("/misc") && off == 0 && n[0]++ > 0 && n[0] <= 1 + fails) throw new IOException("I/O error");
                return data;
            };
            assertThat(run(s, "install", id)).isEqualTo(1);
            boolean left = Misc.isWipeRequest(Arrays.copyOf(s.read("misc"), 2048));
            assertWithMessage(fails + " writes that fail").that(left).isEqualTo(fails > 1);
            assertWithMessage(fails + " writes that fail").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo(left ? "failed" : "failed_stock_safe");
        }
    }

    /** back to the stock counts only when the stock can be tried and slot b cannot, by what is read */
    @Test
    void whatCountsAsTheWayBack() throws Exception {
        for (int stockTries : new int[] {2, 0}) {
            Scenario s = hb();
            Engine e = new Engine(s.d, null);
            Plan p = e.check();
            s.d.noopSetActive = true;
            s.d.edit(st -> { st.slots[0].tries = stockTries; st.raw = Misc.encode(st); return st; });
            assertWithMessage("tries " + stockTries).that(new Install(e.d, e.l, p, true, true).backToStock()).isEqualTo(stockTries > 0);
        }
        Scenario s = hb();
        Engine e = new Engine(s.d, null);
        Plan p = e.check();
        s.d.noopSetActive = s.d.lieUnbootable = true;
        s.put(s.d.byName("misc"), new byte[1 << 20]);
        assertWithMessage("a boot record that cannot be read").that(new Install(e.d, e.l, p, true, true).backToStock()).isFalse();
        p.ti = p.si;
        assertWithMessage("the stock slot itself").that(new Install(e.d, e.l, p, true, true).backToStock()).isFalse();
    }

    /** the trial cannot be removed: Lumen OS is installed all the same, for the wipe of the next start removes the trial too */
    @Test
    void aTrialThatStaysIsNoFailure() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        s.d.refuseGsiWipe = true;
        assertThat(run(s, "install", id)).isEqualTo(0);
        assertThat(s.d.gsiCalls).containsAtLeast("wipe", "disable").inOrder();
        assertThat(Installs.report(s)).contains("gsi_tool wipe failed (1), disable: 0 (the data wipe removes the DSU anyway)");
        assertThat(Misc.isWipeRequest(s.read("misc"))).isTrue();
    }
}
