// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.hbRev;
import static org.lumen.dsuinstall.Installs.knowTheStep;
import static org.lumen.dsuinstall.Installs.otherBuild;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.report;
import static org.lumen.dsuinstall.Installs.run;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;

/**
 * The answer of the user to the copy of the XGIMI files. On a G0130 of 2026-11-18 XGIMI's update had left every file of the set and the
 * first boot stage different in the other half, the app never asked about the 11 copies, and the install stopped with nothing written.
 */
@ExtendWith(FreshFolder.class)
final class ConsentTest {
    /**
     * The app and its root wrapper (InstallActivity.confirm and startInstall, image/lumen_dsu_install.sh): the question when FwConsent.ask
     * says so, the answer, then the install request of the plan shown. Returns {1 when it asked, the end of the install}.
     */
    private static int[] appInstall(Scenario s, boolean allow) {
        String planId = s.d.prop("sys.lumen.dsu.plan");
        s.d.setProp(Engine.FW_CONSENT, "");
        boolean asked = FwConsent.ask(s.d.prop(Engine.FW_PLAN));
        s.d.setProp(Engine.FW_CONSENT, FwConsent.request(planId, asked && allow ? planId : ""));
        return new int[] {asked ? 1 : 0, run(s, "install", planId, s.d.prop(Engine.FW_CONSENT))};
    }

    /** an HB with one more file to copy, checked: the plan id */
    private static String hbOneCopy(Scenario s) throws Exception {
        otherBuild(s, "mboot_b");
        assertWithMessage("check").that(run(s, "check", null)).isEqualTo(0);
        return s.d.prop("sys.lumen.dsu.plan");
    }

    private static List<String> refusedProperties(Scenario s) {
        List<String> r = new ArrayList<>();
        for (String e : s.d.events) if (e.startsWith("setprop refused")) r.add(e);
        return r;
    }

    /** the whole XGIMI set of every model with an install, the first stage included, fits the property the app's dialog reads */
    @Test
    void theNumberOfFilesFitsTheProperty() throws Exception {
        for (FwModel m : FwModel.ALL) {
            List<String> all = new ArrayList<>(m.pairs);
            all.removeAll(FwSet.NEVER);
            String v = FwConsent.published(all);
            assertWithMessage(m.family + ": '" + v + "' is " + v.length() + " bytes").that(v.length() <= Device.PROP_VALUE_MAX).isTrue();
            assertWithMessage(m.family + ": the app does not ask about " + all).that(FwConsent.ask(v)).isTrue();
        }
    }

    /** the projector of 2026-11-18: 11 files differ, the first boot stage among them, the app asks, and the yes copies them all */
    @Test
    void everyFileAfterAnUpdateOfTheStock() throws Exception {
        Scenario s = hbRev("G0130", "6.17.12");
        knowTheStep();
        List<String> set = FwSet.of(FwModel.HB, null).copy();
        for (String n : set) if (!n.equals("rom_emmc_boot")) otherBuild(s, n + "_b");
        s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(s.random(s.firstStage.length)));
        assertThat(run(s, "check", null)).isEqualTo(0);
        assertThat(s.d.prop(Engine.FW_PLAN)).isEqualTo("11");
        Map<String, String> before = s.snapshot();
        assertThat(appInstall(s, true)).isEqualTo(new int[] {1, 0});
        for (String n : set) if (!n.equals("rom_emmc_boot")) assertWithMessage(n).that(s.snapshot().get(n + "_b")).isEqualTo(before.get(n + "_a"));
        assertThat(Arrays.copyOf(s.read("rom_emmc_boot_b"), s.firstStage.length)).isEqualTo(s.firstStage);
        assertThat(refusedProperties(s)).isEmpty();
    }

    /** the dialog shows unless the check said nothing is copied (an unread or empty value asks too) */
    @Test
    void theQuestionIsSkippedOnlyWhenNothingIsCopied() throws Exception {
        assertWithMessage("ask").that(FwConsent.ask("1") && FwConsent.ask("11") && FwConsent.ask("") && !FwConsent.ask("0")).isTrue();
        Scenario s = hb();
        for (String n : plan(s).copy) s.put(s.d.byName(n + "_b"), s.read(n + "_a"));
        assertWithMessage("check").that(run(s, "check", null)).isEqualTo(0);
        assertWithMessage("nothing to copy on the same halves").that(s.d.prop(Engine.FW_PLAN)).isEqualTo("0");
        int[] r = appInstall(s, false);
        assertWithMessage("no question, install rc " + r[1] + " " + s.d.log).that(r[0] == 0 && r[1] == 0).isTrue();
    }

    /** Not now: the install request carries no consent, refused at the check step, nothing written */
    @Test
    void notNowWritesNothing() throws Exception {
        Scenario s = hb();
        hbOneCopy(s);
        Map<String, String> before = s.snapshot();
        int[] r = appInstall(s, false);
        assertWithMessage("asked " + r[0] + ", rc " + r[1]).that(r[0] == 1 && r[1] == 1).isTrue();
        assertWithMessage("stopped at").that(s.d.prop("sys.lumen.dsu.fail")).isEqualTo("check");
        assertWithMessage("written").that(s.snapshot()).isEqualTo(before);
    }

    /** a new check of the same plan keeps the user's allowance, a check that gives another plan drops it and that install is refused */
    @Test
    void theAnswerCountsForItsPlanAlone() throws Exception {
        Scenario s = hb();
        String id = hbOneCopy(s);
        s.d.setProp(Engine.FW_CONSENT, id);                    // the user allowed it
        assertWithMessage("the same check again").that(run(s, "check", null)).isEqualTo(0);
        assertWithMessage("the same plan").that(s.d.prop("sys.lumen.dsu.plan")).isEqualTo(id);
        assertWithMessage("the allowance kept").that(s.d.prop(Engine.FW_CONSENT)).isEqualTo(id);
        byte[] b = s.read("optee_b");
        b[9] ^= 1;
        s.put(s.d.byName("optee_b"), b);
        assertWithMessage("a check of another plan").that(run(s, "check", null)).isEqualTo(0);
        assertWithMessage("another plan id").that(s.d.prop("sys.lumen.dsu.plan").equals(id)).isFalse();
        assertWithMessage("the allowance dropped").that(s.d.prop(Engine.FW_CONSENT)).isEqualTo("");
        Map<String, String> before = s.snapshot();
        assertWithMessage("the old allowance with the new plan").that(run(s, "install", s.d.prop("sys.lumen.dsu.plan"), id)).isEqualTo(1);
        assertWithMessage("written").that(s.snapshot()).isEqualTo(before);
    }

    /** a refused check drops the allowance */
    @Test
    void aRefusedCheckDropsTheAnswer() throws Exception {
        Scenario s = hb();
        String id = hbOneCopy(s);
        s.d.setProp(Engine.FW_CONSENT, id);
        s.d.props.put("ro.boot.xgimi.modelname", "G0999");
        assertWithMessage("refused").that(run(s, "check", null)).isEqualTo(1);
        assertWithMessage("the allowance dropped").that(s.d.prop(Engine.FW_CONSENT)).isEqualTo("");
    }

    /** the plan cannot be handed to the app (a property not kept): the check is blocked, no plan id, the app shows an internal error */
    @Test
    void aPlanThatTheAppCannotReadIsNoPlan() throws Exception {
        Scenario s = hb();
        s.d.refuseProps.add(Engine.FW_PLAN);
        byte[] b = s.read("mboot_b");
        b[7] ^= 1;
        s.put(s.d.byName("mboot_b"), b);
        assertWithMessage("rc").that(run(s, "check", null)).isEqualTo(1);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("blocked");
        assertWithMessage("plan id").that(s.d.prop("sys.lumen.dsu.plan")).isEqualTo("");
        assertWithMessage("live").that(s.d.prop("sys.lumen.dsu.live")).isEqualTo("0");
        String last = null;
        for (String l : report(s).split("\n")) if (l.startsWith("2\t")) last = l;
        assertWithMessage("report " + last).that(last != null && last.startsWith("2\treport\tthe plan could not be handed to the app")).isTrue();
        assertWithMessage("shown as").that(CheckText.failKey("report", "")).isEqualTo("chk_internal");
    }
}
