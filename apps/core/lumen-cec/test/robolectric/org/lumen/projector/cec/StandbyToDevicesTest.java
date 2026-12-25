// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.testkit.FakeCec.CEC;
import static org.lumen.testkit.FakeCec.STANDBY;
import static org.lumen.testkit.FakeCec.SWITCH;

import android.hardware.hdmi.HdmiDeviceInfo;

import org.junit.Before;
import org.junit.Test;
import org.lumen.testkit.FakeCec;

/** What the HDMI devices hear of a standby with Android awake: a console on HDMI 2 and a soundbar on HDMI 1. */
public final class StandbyToDevicesTest extends CecSession {
    private boolean dark;

    @Before public void devices() { cec.sources.add(FakeCec.device(4, 2, HdmiDeviceInfo.DEVICE_PLAYBACK, "PS5")); }

    private void began() {
        dark = true;
        StandbyToDevices.began(app, () -> dark, "power key");
        run(1_000);
    }

    private void ended() {
        dark = false;
        StandbyToDevices.ended(app, () -> dark, "key");
    }

    @Test public void theTvTakesTheSourceThenTheSoundbarAndTheRestGoOff() {
        began();
        assertThat(cec.taken()).containsExactly("select 0", "standby 5", "standby 4").inOrder();
    }

    @Test public void itsTwoSwitchesDecide() {
        cec.settings.put(STANDBY, 0);
        began();
        cec.settings.put(STANDBY, 1);
        cec.settings.put(CEC, 0);
        began();
        cec.settings.put(CEC, 1);
        cec.up = false;
        began();
        assertThat(cec.taken()).isEmpty();
    }

    @Test public void nobodyIsConnected() {
        cec.sources.clear();
        cec.soundbar = false;
        began();
        assertThat(cec.taken()).isEmpty();
    }

    @Test public void aWakeInTheMiddleSparesTheDevices() {
        StandbyToDevices.began(app, () -> false, "power key");
        run(1_000);
        assertThat(cec.taken()).containsExactly("select 0");
    }

    @Test public void theSoundbarIsAskedFourSecondsAfterTheEnd() {
        cec.systemAudio = false;
        ended();
        run(3_900);
        assertThat(cec.taken()).isEmpty();
        run(200);
        assertThat(cec.taken()).containsExactly("system audio true");
        run(10_000);
        assertThat(cec.taken()).isEmpty();
    }

    @Test public void aSoundbarThatStaysOffIsTurnedOnOnce() {
        cec.systemAudio = cec.obeys = false;
        ended();
        run(30_000);
        assertThat(cec.taken()).containsExactly("system audio true", "power on 5").inOrder();
    }

    @Test public void aSoundbarThatPlaysOrThatTheUserDoesNotWantIsLeftAlone() {
        ended();
        run(10_000);
        cec.systemAudio = false;
        CecSettings.setAvrOn(app, false);
        ended();
        run(10_000);
        CecSettings.setAvrOn(app, true);
        cec.settings.put(SWITCH, 0);
        ended();
        run(10_000);
        cec.settings.put(SWITCH, 1);
        cec.soundbar = false;
        ended();
        run(10_000);
        assertThat(cec.taken()).isEmpty();
    }

    @Test public void theNextStandbyOrASleepOfAndroidEndsTheQuestion() {
        cec.systemAudio = false;
        cec.settings.put(STANDBY, 0);
        ended();
        run(2_000);
        began();
        run(10_000);
        ended();
        run(2_000);
        StandbyToDevices.androidWoke();
        run(10_000);
        ended();
        run(2_000);
        screen(false);
        run(10_000);
        assertThat(cec.taken()).isEmpty();
    }
}
