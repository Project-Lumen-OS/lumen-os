// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.menu.SleepRule;
import org.lumen.projector.panel.Halt;

/**
 * Standby the stock way (com.xgimi.shutdown PowerUtils.shutDownsendKeyCode): the system power key, injected on a
 * worker thread (INJECT_EVENTS; the app runs as android.uid.system). The framework's short press puts the projector
 * to sleep (X50PowerOverlay). One path for the sleep timer's end, Lumen Home's Sleep tile and the held remote power key
 * (the power menu's Power off is Android's shutdown, X50Power). Before it, the stock choice between sleep and power off (PowerManagerService
 * getShutdownMode, lumen-menu SleepRule): the user setup not complete or the 15th sleep of a boot is a real power off
 * (Android shutdown), never inside Lumen OS Live (a cold start there leaves it).
 */
final class Standby {
    private Standby() {}

    private static Context sApp;
    /** Sleeps of this boot so far (App SCREEN_OFF): stock strSuspendCnt - 1. */
    private static int sSleeps;

    /** App start: the context of the power off. */
    static void install(Context c) {
        sApp = c.getApplicationContext();
    }

    /** Android went to sleep (App SCREEN_OFF): one more sleep of this boot. */
    static void onScreenOff() {
        sSleeps++;
    }

    /** Why this sleep is a power off (SleepRule), null = the sleep. */
    private static String powerOffReason() {
        if (sApp == null || "1".equals(SystemProperties.get("ro.gsid.image_running", ""))) return null;
        boolean setup = Settings.Secure.getInt(sApp.getContentResolver(), "user_setup_complete", 0) != 0;
        return SleepRule.powerOffReason(sSleeps, SystemProperties.getInt(SleepRule.MAX_STR_PROP, SleepRule.STOCK_MAX_STR), setup);
    }

    /** Presses the power key, or powers off where the stock would ({@link #powerOffReason}); {@code r} (a receiver's goAsync, or null) finishes after it. */
    static void press(String why, BroadcastReceiver.PendingResult r) {
        String off = powerOffReason();
        if (off == null) Log.i(App.TAG, why + ": power key (stock shutDownsendKeyCode)");
        else Log.i(App.TAG, why + ", " + off + ": power off (stock getShutdownMode)");
        new Thread(() -> {
            try {
                if (off == null) {
                    org.lumen.hdmi.SleepSource.beforeSleep(sApp);   // stock order: <Active Source> 0.0.0.0, the vendor sleep
                    new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_POWER);
                }
                else Halt.powerOff(sApp, why + ", " + off);
            } catch (Throwable t) {
                Log.e(App.TAG, why + " power key: " + t);
            } finally {
                if (r != null) r.finish();
            }
        }, "x50-standby").start();
    }
}
