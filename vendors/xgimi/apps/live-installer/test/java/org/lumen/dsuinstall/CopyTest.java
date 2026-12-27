// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hbRev;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.installAt;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.otherBuild;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.untouched;
import static org.lumen.dsuinstall.Installs.x50At;
import static org.lumen.dsuinstall.Installs.z9x;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;

/** The copy of the XGIMI files from the running slot: which ones, with whose yes, and that the last word has what is read back. */
@ExtendWith(FreshFolder.class)
final class CopyTest {

    /** a partition of slot b that differs and is of no known build is copied, and the check says why */
    @Test
    void aPartitionThatDiffersIsCopied() throws Exception {
        for (String n : StockSet.SET) {
            Scenario s = z9x();
            otherBuild(s, n + "_b");
            Plan p = plan(s);
            assertWithMessage(n).that(failing(p)).isNull();
            assertThat(p.copy).contains(n);
            assertThat(p.otherStock).isNull();
            assertThat(line(p, "slots").text).contains("copied from the running slot");
        }
    }

    @Test
    void theFilesAreCopiedOnlyWithTheAnswerForThisPlan() throws Exception {
        Scenario s = z9x();
        otherBuild(s, "boot_b");
        String id = checkOk(s);
        assertThat(s.d.prop(Engine.FW_PLAN)).isEqualTo("" + plan(s).copy.size());
        Map<String, String> before = s.snapshot();
        for (String no : new String[] {"", "1".repeat(64), id.substring(1) + "0"}) {
            s.d.props.put(Engine.FW_CONSENT, no);
            assertWithMessage("yes for '" + no + "'").that(run(s, "install", id)).isEqualTo(1);
            assertThat(s.d.prop("sys.lumen.dsu.fail")).isEqualTo("check");
            assertWithMessage("written").that(s.snapshot()).isEqualTo(before);
            untouched(s);
        }
        assertThat(install(s).copy).contains("boot");
    }

    /**
     * an install without the consent that got past the check: the copy step itself stops, nothing of the set, vbmeta_b, super or the boot request written
     */
    @Test
    void theCopyItselfAsksForTheAnswer() throws Exception {
        Scenario s = z9x();
        checkOk(s);
        Map<String, String> before = s.snapshot();
        byte[] sup0 = s.superBytes(), misc0 = s.read("misc");
        Engine e = new Engine(s.d, null);
        Engine.Failure f = assertThrows(Engine.Failure.class, () -> new Install(e.d, e.l, e.check(), false, true).run());
        assertWithMessage("failure " + f.step + ": " + f.getMessage()).that(f.step.equals("slots") && f.stockSafe && f.getMessage().startsWith("the XGIMI files: ")).isTrue();
        assertWithMessage("the reason: " + f.getMessage()).that(f.getMessage().contains("not allowed")).isTrue();
        Map<String, String> after = s.snapshot();
        for (String k : before.keySet()) if (!k.equals("misc")) assertWithMessage(k + " untouched").that(after.get(k)).isEqualTo(before.get(k));
        assertWithMessage("super untouched").that(Arrays.equals(sup0, s.superBytes())).isTrue();
        byte[] misc = s.read("misc");
        assertWithMessage("no boot request").that(Arrays.equals(Arrays.copyOf(misc, 2048), Arrays.copyOf(misc0, 2048))).isTrue();
        Misc.Bcab b = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
        assertWithMessage("stock active, b unbootable: " + b.describe()).that(b.slots[0].successful == 1 && b.slots[0].tries > 0 && b.slots[1].tries == 0 && b.slots[1].successful == 0).isTrue();
        assertWithMessage("opened for write: " + s.d.events).that(s.d.events.stream().noneMatch(ev -> ev.startsWith("write-open"))).isTrue();
    }

    /** the XGIMI set is read again right before the switch: a copy changed after its read-back keeps the stock slot */
    @Test
    void theFilesAreReadAgainBeforeTheSwitch() throws Exception {
        Scenario s = z9x();
        String id = checkOk(s);
        Engine.Failure f = installAt(s, id, "activate", e -> {
            byte[] x = s.read("optee_b");
            x[x.length - 1] ^= 1;
            s.put(s.d.byName("optee_b"), x);
        });
        assertWithMessage("failure " + (f == null ? "none" : f.step + ": " + f.getMessage())).that(f != null && f.step.equals("slots") && f.stockSafe && f.getMessage().startsWith("the XGIMI files before the switch: ")
                && f.getMessage().contains("optee")).isTrue();
        assertWithMessage("the switch was asked for: " + s.d.events).that(s.d.events.stream().noneMatch(ev -> ev.startsWith("hal setActive"))).isTrue();
        Misc.Bcab b = Misc.decode(Arrays.copyOfRange(s.read("misc"), 2048, 2080));
        assertWithMessage("stock active, b unbootable: " + b.describe()).that(b.slots[0].successful == 1 && b.slots[0].tries > 0 && b.slots[1].tries == 0).isTrue();
    }

    /**
     * the copy believes the boot record, not the HAL's yes: slot b bootable again before the copy and a HAL that only answers yes, nothing written
     */
    @Test
    void theCopyBelievesTheBootRecord() throws Exception {
        Scenario s = z9x();
        String id = checkOk(s);
        Map<String, String> before = s.snapshot();
        Engine.Failure f = installAt(s, id, "slots", e -> {
            s.d.edit(st -> { st.slots[1].tries = 3; st.raw = Misc.encode(st); return st; });
            s.d.lieUnbootable = true;
        });
        assertWithMessage("failure " + (f == null ? "none" : f.step + ": " + f.getMessage())).that(f != null && f.step.equals("slots") && f.getMessage().startsWith("the XGIMI files: ") && f.getMessage().contains("unbootable")).isTrue();
        Map<String, String> after = s.snapshot();
        for (String n : new String[] {"optee", "owl", "satf", "xgimiconfig", "vbmeta_system", "vbmeta"})
            for (String sl : new String[] {"_a", "_b"}) assertWithMessage(n + sl + " untouched").that(after.get(n + sl)).isEqualTo(before.get(n + sl));
        assertWithMessage("opened for write: " + s.d.events).that(s.d.events.stream().noneMatch(ev -> ev.startsWith("write-open"))).isTrue();
    }

    /** the plan id names the XGIMI copy plan, so the consent never carries over to another copy */
    @Test
    void thePlanNamesWhatIsCopied() throws Exception {
        Scenario s = z9x();
        Engine e = new Engine(s.d, null);
        Plan p = e.check();
        assertWithMessage("plan").that(failing(p)).isNull();
        assertWithMessage("the id of the check").that(p.planId()).isEqualTo(p.id);
        assertWithMessage("the fake copies " + p.fw.copyNames()).that(p.fw.copyNames()).isNotEmpty();
        p.fw = new XgimiCopy(e.d, e.l).over(null).plan(p.fwSet, p.s, p.t, p.slotSha, p.fw.copyNames());
        assertWithMessage("another copy plan " + p.fw.copyNames() + ", the same plan id").that(p.fw.copyNames().isEmpty() && !p.planId().equals(p.id)).isTrue();
    }

    /** after an update of the stock every partition of the other half is of another build, the boot loader too: the whole set is copied */
    @Test
    void theWholeSetIsCopiedOverAnotherStockBuild() throws Exception {
        for (String[] mv : new String[][] {{"hb", "G0130", "6.17.12"}, {"x50", "G0100", "1.3.38"}, {"x50", "H0063", "1.3.38"}}) {
            Scenario s = mv[0].equals("hb") ? hbRev(mv[1], mv[2]) : x50At(mv[1], mv[2]);
            List<String> set = FwSet.of(FwModel.of(mv[1]), null).copy();
            set.removeAll(FwSet.postNames(FwModel.of(mv[1])));   // both areas hold the same first stage here
            assertThat(set).containsAtLeast("boot", "mboot");
            for (String n : set) otherBuild(s, n + "_b");
            Plan p = install(s);
            assertThat(p.copy).isEqualTo(set);
            assertWithMessage("kept as the other slot's own").that(p.kept).isEmpty();
            for (String e : s.d.events) assertThat(e).doesNotContain("rom_emmc_boot");
        }
    }

    /** slot b can start again when the copy begins: the copy closes it itself, and without a boot HAL that does it nothing is copied */
    @Test
    void theCopyClosesTheSlotItself() throws Exception {
        for (boolean works : new boolean[] {true, false}) {
            Scenario s = z9x();
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            Engine.Failure f = installAt(s, id, "slots", e -> {
                s.d.edit(st -> { st.slots[1].tries = 3; st.raw = Misc.encode(st); return st; });
                s.d.failUnbootable = !works;
            });
            if (works) {
                assertThat(f).isNull();
                assertThat(s.snapshot().get("optee_b")).isEqualTo(before.get("optee_a"));
            } else {
                assertThat(f.step + " " + f.stockSafe).isEqualTo("slots true");
                assertThat(s.snapshot().get("optee_b")).isEqualTo(before.get("optee_b"));
                for (String e : s.d.events) assertThat(e).doesNotContain("write-open");
            }
        }
    }
}
