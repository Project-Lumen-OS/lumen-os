// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;
import android.os.PowerManager;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.jmgo.power.DlpLight;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.power.JmgoSleep;
import org.lumen.projector.power.PowerActions;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The parts of the app of a JMGO projector, and what its power key does. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {AndroidCalls.Power.class, AndroidCalls.Lock.class})
public final class JmgoStartTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Test public void theLightComesBeforeThePowerKey() {
        List<String> names = new ArrayList<>();
        Family.modules().steps(null).forEach(s -> names.add(s.name));
        assertThat(names).containsAtLeast("DlpLight", "JmgoLampOff", "PowerActions", "display", "light of the start", "Screensaver", "RemotePairing", "LumenCore.start").inOrder();
    }

    /**
     * The app starts again, and the display goes off while its other parts are still starting. Nobody heard it before: the light stayed on in the sleep, and the wake
     * did not know that there had been one.
     */
    @Test public void theDisplayIsHeardBeforeItsStateIsRead() {
        ReflectionHelpers.setStaticField(DlpLight.class, "sInstance", null);          // of a test before, with its wake lock
        App starting = new App();
        ReflectionHelpers.callInstanceMethod(starting, "attachBaseContext", ClassParameter.from(Context.class, app));
        List<String> before = List.of("DlpLight", "JmgoLampOff", "PowerActions", "display");
        for (ModuleStep s : Family.modules().steps(starting)) {
            if (s.name.equals("light of the start")) break;
            if (before.contains(s.name)) s.run();
        }
        AndroidCalls.reset();
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(AndroidCalls.calls().toString()).contains("hold LumenJmgoLight for ");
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

    /** The next start says why the projector turned itself off. Of an end that the user was quicker than only the mark goes. */
    @Test public void theEndOfTheStartIsHeard() {
        SharedPreferences ends = app.createDeviceProtectedStorageContext().getSharedPreferences("heat_end", Context.MODE_PRIVATE);
        ends.edit().putString("boot", "the boot before").putString("why", "HOT").putBoolean("asked", false).commit();
        Family.modules().bootCompleted(app);
        AppProcess.settle();
        assertThat(ends.contains("why")).isFalse();
    }
}
