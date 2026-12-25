// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.projector.Ui;

/**
 * The mic key of the remote (KEYCODE_SEARCH), one rule for every projector app: nothing while the first setup runs or while
 * the eye protection or an auto keystone has the picture ({@link VoiceHost#covered}); a press that began in sleep wakes the
 * projector and opens the search without the voice (the first words would be lost); else the assistant listens while the key
 * is held, and without a speech recogniser Lumen Home's search does. Main thread.
 */
public final class MicKey {
    private static final String TAG = "LumenMic";

    /** Who listens to the press that is held now. */
    private enum Press { NONE, ASSISTANT, SEARCH }

    private static Press sPress = Press.NONE;
    private static long sDownTime;

    private MicKey() {}

    /** @param beganAsleep the press began while the screen was off (the window manager's extra of the key) */
    public static void key(Context c, KeyEvent ev, boolean beganAsleep, boolean setupDone) {
        if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
            sDownTime = ev.getDownTime();
            sPress = down(c, beganAsleep, setupDone);
        } else if (ev.getAction() == KeyEvent.ACTION_UP && ev.getDownTime() == sDownTime) {
            Press p = sPress;
            sPress = Press.NONE;
            if (p == Press.ASSISTANT) Assistant.micUp();
            else if (p == Press.SEARCH) Assistant.host().searchUp(c);
        }
    }

    private static Press down(Context c, boolean beganAsleep, boolean setupDone) {
        VoiceHost host = Assistant.host();
        if (host == null || !setupDone) {
            Log.i(TAG, "mic key ignored: " + (setupDone ? "not started yet" : "the first setup runs"));
            return Press.NONE;
        }
        if (host.covered(c)) {
            Log.i(TAG, "mic key ignored: eye protection or auto keystone");
            return Press.NONE;
        }
        PowerManager pm = c.getSystemService(PowerManager.class);
        boolean asleep = pm != null && !pm.isInteractive();
        if (asleep || beganAsleep) {
            if (asleep) wake(pm);
            host.search(c, false, "mic from sleep");
            return Press.NONE;
        }
        Ui.wakeFromDream(c);                         // a screensaver would stay over the capsule and over the search
        if (Assistant.micDown()) return Press.ASSISTANT;
        return host.search(c, true, "mic down") ? Press.SEARCH : Press.NONE;
    }

    private static void wake(PowerManager pm) {
        try {
            pm.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_WAKE_KEY, "lumen:mic");
        } catch (RuntimeException e) {
            Log.w(TAG, "wakeUp: " + e);
        }
    }
}
