// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

/**
 * The app's one focus motor: FocusHold on its own thread "x50-focus" (Gmpf refuses the main thread), with the
 * watchdog and the stop retry. Every focus call of the app (the overlay keys, the remote's focus keys, auto focus) goes
 * through here, so they reach the vendor in key order.
 */
final class Focuser {
    private Focuser() {}

    interface Job { void run() throws Exception; }

    private static final Handler H;
    private static final FocusHold HOLD = new FocusHold(new Gmpf());
    private static volatile boolean sMoving;
    private static int sRetries;

    static {
        HandlerThread t = new HandlerThread("x50-focus");
        t.start();
        H = new Handler(t.getLooper());
    }

    private static final Runnable WATCHDOG = () -> {
        if (HOLD.moving()) {
            Log.w(App.TAG, "focus: no key repeat for " + FocusHold.WATCHDOG_MS + " ms, stopping");
            sRetries = 0;
            stopNow();
        }
    };
    private static final Runnable RETRY = Focuser::stopNow;

    /** The lens may be moving (a key is held or a stop is pending). Any thread. */
    static boolean isMoving() {
        return sMoving;
    }

    /** The overlay opens: manualFocus(17) (stock showFocusAdjust). */
    static void enter() {
        run("enter", HOLD::enter);
    }

    /** A focus key DOWN, repeat 0: Hal.FOCUS_NEAR (LEFT) or Hal.FOCUS_FAR (RIGHT). */
    static void press(int dir) {
        H.post(() -> {
            H.removeCallbacks(RETRY);
            try {
                HOLD.press(dir);
            } catch (Exception e) {
                Log.w(App.TAG, "focus press " + dir + ": " + e);
            }
            sMoving = HOLD.moving();
            H.removeCallbacks(WATCHDOG);
            if (sMoving) H.postDelayed(WATCHDOG, FocusHold.WATCHDOG_MS);
        });
    }

    /** A key repeat of the held focus key: re-arm the watchdog, no HAL call. */
    static void feed() {
        H.post(() -> {
            if (!HOLD.moving()) return;
            H.removeCallbacks(WATCHDOG);
            H.postDelayed(WATCHDOG, FocusHold.WATCHDOG_MS);
        });
    }

    /** The key UP, focus loss, the overlay closing: stop if the lens may be moving. */
    static void stop() {
        H.post(() -> {
            sRetries = 0;
            stopNow();
        });
    }

    /** Any other focus job (auto focus) after the queued key work. */
    static void run(String what, Job j) {
        H.post(() -> {
            try {
                j.run();
            } catch (Exception e) {
                Log.w(App.TAG, "focus " + what + ": " + e);
            }
        });
    }

    private static void stopNow() {
        H.removeCallbacks(WATCHDOG);
        H.removeCallbacks(RETRY);
        try {
            HOLD.stop();
        } catch (Exception e) {
            Log.w(App.TAG, "focus stop: " + e);
            if (HOLD.moving() && sRetries++ < FocusHold.STOP_RETRIES) H.postDelayed(RETRY, FocusHold.STOP_RETRY_MS);
        }
        sMoving = HOLD.moving();
    }
}
