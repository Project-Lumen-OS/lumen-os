// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.util.Log;
import android.view.KeyEvent;

/**
 * Standby the stock way (com.xgimi.shutdown PowerUtils.shutDownsendKeyCode): the system power key, injected on a
 * worker thread (INJECT_EVENTS; the app runs as android.uid.system). The framework's short press puts the projector
 * to sleep (LumenPowerOverlay). One path for the sleep timer's end, Lumen Home's Sleep tile and the held remote power key
 * (the power menu's Power off is Android's shutdown, X50Power). Before the key, the stock order of a sleep
 * (SleepSource.beforeSleep): {@code <Active Source>} 0.0.0.0, then X50Sleep.beforeSleep, which asks the stock choice
 * between this sleep and a power off (the core's power.SleepRule, stock getShutdownMode); a power off sends no key.
 */
final class Standby {
    private Standby() {}

    private static Context sApp;

    /** App start: the context of the sleep. */
    static void install(Context c) {
        sApp = c.getApplicationContext();
    }

    /**
     * Presses the power key, unless the stock choice made this sleep a power off (X50Sleep.poweringOff); {@code r} (a
     * receiver's goAsync, or null) finishes after it.
     */
    static void press(String why, BroadcastReceiver.PendingResult r) {
        Log.i(App.TAG, why + ": power key (stock shutDownsendKeyCode)");
        new Thread(() -> {
            try {
                org.lumen.hdmi.SleepSource.beforeSleep(sApp);   // stock order: <Active Source> 0.0.0.0, the vendor sleep
                if (X50Sleep.poweringOff()) Log.i(App.TAG, why + ": the stock power off instead of the sleep, no key");
                else new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_POWER);
            } catch (Throwable t) {
                Log.e(App.TAG, why + " power key: " + t);
            } finally {
                if (r != null) r.finish();
            }
        }, "lumen-standby").start();
    }
}
