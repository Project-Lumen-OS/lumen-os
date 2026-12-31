// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.os.PowerManager;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.power.JmgoSleep;
import org.lumen.projector.power.PowerActions;
import org.lumen.testkit.AndroidCalls;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The parts of the app of a JMGO projector, and what its power key does. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = AndroidCalls.Power.class)
public final class JmgoStartTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Test public void theLightComesBeforeThePowerKey() {
        List<String> names = new ArrayList<>();
        Family.modules().steps(null).forEach(s -> names.add(s.name));
        assertThat(names).containsAtLeast("DlpLight", "JmgoLampOff", "PowerActions", "Screensaver", "RemotePairing", "LumenCore.start").inOrder();
    }

    @Test public void theSleepIsAndroidsOwn() {
        PowerActions.install(app, new JmgoSleep());
        AndroidCalls.reset();
        PowerActions.sleep("test");
        assertThat(AndroidCalls.calls()).containsExactly("0 sleep " + PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON + " 0");
    }

    /** The key of a remote is this app's, the one on the projector Android's. */
    @Test public void onlyThePowerKeyOfARemoteIsOurs() {
        assertThat(Family.keys().power(app, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POWER), false)).isFalse();
        assertThat(Family.keys().power(app, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SETTINGS), false)).isFalse();
    }

    /** What waits for the first look at the heat has said so before it. */
    @Test public void theGuardOverTheHeatIsAPartOfEachStart() {
        List<String> names = new ArrayList<>();
        Family.modules().steps(null).forEach(s -> names.add(s.name));
        assertThat(names).containsAtLeast("Screensaver", "JmgoGuard").inOrder();
    }
}
