// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.projector.cec.CecVendorWake.Writer.PAGE;
import static org.lumen.projector.cec.CecVendorWake.Writer.SWITCHES;
import static org.lumen.testkit.FakeCec.CEC;
import static org.lumen.testkit.FakeCec.STANDBY;
import static org.lumen.testkit.FakeCec.SWITCH;
import static org.lumen.testkit.FakeCec.WAKE;

import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.PrefsDisk;

/** The vendor's wake flag over the life of the projector app: its start, its retry, the switches, a power off and the start after it. */
public final class CecVendorWakeTest extends CecSession {
    private void powerOff() {
        app.sendBroadcast(new Intent(Intent.ACTION_SHUTDOWN));
        AppProcess.settle();
    }

    @Test public void theFlagGetsItsValueAtTheStartInItsTime() {
        List<String> order = new ArrayList<>();
        CecVendorWake.install(app, vendor, SWITCHES, 15_000, () -> order.add("first, flag written " + vendor.writes.size()));
        run(14_900);
        assertThat(order).isEmpty();
        run(200);
        assertThat(order).containsExactly("first, flag written 0");
        assertThat(vendor.writes).containsExactly(true);
        CecVendorWake.again();
        run(60_000);
        assertWithMessage("once is enough").that(vendor.writes).hasSize(1);
    }

    @Test public void whatRunsFirstCannotStopTheStart() {
        CecVendorWake.install(app, vendor, SWITCHES, 0, () -> { throw new IllegalStateException("no table"); });
        AppProcess.settle();
        assertThat(vendor.flag).isTrue();
    }

    @Test public void aVendorThatIsNotUpYetIsAskedAgain() {
        vendor.up = false;
        start(SWITCHES);
        run(9_000);
        vendor.up = true;
        run(1_100);
        assertThat(vendor.writes).containsExactly(true);
    }

    @Test public void theStartGivesUpAndTheNextConnectionTriesOnceMore() {
        vendor.up = false;
        start(SWITCHES);
        AppProcess.run(3 * 60_000, 1_000);
        vendor.up = true;
        AppProcess.run(60_000, 1_000);
        assertThat(vendor.writes).isEmpty();
        CecVendorWake.again();
        AppProcess.settle();
        assertThat(vendor.writes).containsExactly(true);
    }

    @Test public void theFlagFollowsTheSwitchesOfThePage() {
        start(SWITCHES);
        vendor.writes.clear();
        CecSettings.setWake(app, false);
        AppProcess.settle();                                // two quick changes may be one write: the runner asks what holds now
        CecSettings.setMaster(app, false);
        AppProcess.settle();
        CecSettings.setWake(app, true);
        AppProcess.settle();
        CecSettings.setMaster(app, true);
        AppProcess.settle();
        assertWithMessage("one write for each").that(vendor.writes).containsExactly(false, false, false, true).inOrder();
        CecSettings.setSendStandby(app, false);
        assertThat(vendor.writes).hasSize(4);
    }

    @Test public void aSwitchThatAndroidRefusesWritesNoFlag() {
        start(SWITCHES);
        vendor.writes.clear();
        cec.writable = false;
        assertThat(CecSettings.setWake(app, false)).isFalse();
        assertThat(vendor.writes).isEmpty();
    }

    @Test public void theSettingsOfAndroidTvReachTheFlagToo() throws Exception {
        start(SWITCHES);
        cec.switchCec(false);
        AppProcess.settle();
        assertThat(vendor.flag).isFalse();
        cec.switchCec(true);
        AppProcess.settle();
        assertThat(vendor.writes).containsExactly(true, false, true).inOrder();
    }

    @Test public void aPowerOffLeavesNothingThatHdmiCecCouldStart() throws Exception {
        for (CecVendorWake.Writer w : CecVendorWake.Writer.values()) {
            vendor.flag = true;
            start(w);
            powerOff();
            assertWithMessage(w + ": the switch of Android").that(cec.on(WAKE)).isFalse();
            assertWithMessage(w + ": the vendor").that(vendor.flag).isFalse();
            vendor.writes.clear();
            CecVendorWake.again();
            cec.switchCec(true);
            AppProcess.settle();
            assertWithMessage(w + ": nothing after that").that(vendor.writes).isEmpty();
            start(w);
            assertWithMessage(w + ": the next start").that(cec.on(WAKE)).isTrue();
            assertWithMessage(w + ": the next start").that(vendor.flag).isTrue();
            cec.taken();
            start(w);
            assertWithMessage(w + ": given back once").that(cec.taken()).isEmpty();
        }
    }

    /** The disk does not take the marks of a power off: what nobody could give back is not taken away. */
    @Test public void aPowerOffWhoseMarksAreNotKeptTakesNothingAway() throws Exception {
        for (CecVendorWake.Writer w : CecVendorWake.Writer.values()) {
            vendor.flag = true;
            start(w);
            PrefsDisk disk = new PrefsDisk(app).refuses();
            powerOff();
            disk.accepts();
            assertWithMessage(w + ": the switch of Android").that(cec.on(WAKE)).isTrue();
            if (w == PAGE) assertWithMessage("the page alone knows the flag").that(vendor.flag).isTrue();
            PrefsDisk.powerCut();
            start(w);
            assertWithMessage(w + ": the next start").that(cec.on(WAKE)).isTrue();
            assertWithMessage(w + ": the next start").that(vendor.flag).isTrue();
        }
    }

    /** The mark of a power off could not be taken off the disk. The user switches it off since, and that is his last word. */
    @Test public void aMarkThatStayedDoesNotOutvoteTheUser() throws Exception {
        start(SWITCHES);
        powerOff();
        PrefsDisk disk = new PrefsDisk(app).refuses();
        start(SWITCHES);
        assertThat(cec.on(WAKE)).isTrue();
        disk.accepts();
        CecSettings.setWake(app, false);
        PrefsDisk.powerCut();
        start(SWITCHES);
        assertThat(cec.on(WAKE)).isFalse();
    }

    @Test public void whatWasOffStaysOffOverAPowerOff() {
        cec.settings.put(WAKE, 0);
        start(SWITCHES);
        powerOff();
        assertThat(cec.taken()).isEmpty();
        start(SWITCHES);
        assertThat(cec.on(WAKE)).isFalse();
        assertThat(vendor.flag).isFalse();
    }

    /** The Play 6 starts so: what stands there is the choice of the user, and no step for older images comes before it. */
    @Test public void aStartOfItsOwnWritesNoSwitch() {
        for (int on : new int[] {0, 1}) {
            for (String k : new String[] {CEC, WAKE, STANDBY, SWITCH}) cec.settings.put(k, on);
            cec.taken();
            start(SWITCHES);
            start(SWITCHES);
            assertThat(cec.taken()).isEmpty();
            for (String k : new String[] {CEC, WAKE, STANDBY, SWITCH}) assertThat(cec.settings.get(k)).isEqualTo(on);
        }
    }

    /** MT9681 out of the box: the vendor's flag on, both switches of Android off. */
    @Test public void aFlagOfThePageComesBackAsItWas() {
        cec.settings.put(WAKE, 0);
        vendor.flag = true;
        start(PAGE);
        CecSettings.setMaster(app, true);
        assertWithMessage("neither the start nor a switch writes it").that(vendor.writes).isEmpty();
        powerOff();
        assertThat(vendor.flag).isFalse();
        start(PAGE);
        assertThat(vendor.flag).isTrue();
        assertThat(cec.on(WAKE)).isFalse();
    }

    @Test public void aStartWithoutTheServiceOfAndroidGivesTheSwitchBackLater() {
        start(SWITCHES);
        powerOff();
        cec.up = false;
        start(SWITCHES);
        run(5_000);
        cec.up = true;
        run(2_000);
        assertThat(cec.on(WAKE)).isTrue();
        assertThat(vendor.flag).isTrue();
    }

    @Test public void theUserHasTheLastWord() {
        start(SWITCHES);
        powerOff();
        cec.up = false;
        start(SWITCHES);
        cec.up = true;
        CecSettings.setWake(app, false);
        run(5_000);
        assertThat(cec.on(WAKE)).isFalse();
        assertThat(vendor.flag).isFalse();
    }

    @Test public void aRefusedSwitchIsNotGivenBack() {
        start(SWITCHES);
        cec.writable = false;
        powerOff();
        assertWithMessage("the flag goes off all the same").that(vendor.flag).isFalse();
        assertThat(CecVendorWake.switchHeld(app)).isFalse();
        assertThat(cec.settings.get(CEC)).isEqualTo(1);
    }
}
