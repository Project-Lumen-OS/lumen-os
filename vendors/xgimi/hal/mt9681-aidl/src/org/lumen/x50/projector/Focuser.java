// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

/**
 * The app's one focus motor: FocusHold on its own thread "lumen-focus" (Gmpf refuses the main thread), with the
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
        HandlerThread t = new HandlerThread("lumen-focus");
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

    /**
     * The network API's focus steps (ProjectorFeatures.LensSteps): {@code steps} pulses of the stock settings' focus step
     * (LensPulse.FOCUS_MS: 1 or 0, the hold, 2) on this thread after the queued key work, the caller blocked until they
     * ran. A stop that failed is retried as after a key. Returns the pulses that ran to their stop, -1 when the thread
     * did not answer in time.
     */
    static int pulse(int dir, int steps) {
        java.util.concurrent.atomic.AtomicInteger got = new java.util.concurrent.atomic.AtomicInteger(-1);
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        H.post(() -> {
            H.removeCallbacks(RETRY);
            H.removeCallbacks(WATCHDOG);
            try {
                got.set(org.lumen.menu.LensPulse.run(new org.lumen.menu.LensPulse.Motor() {
                    @Override public void start() throws Exception {
                        sMoving = true;
                        HOLD.press(dir);
                    }

                    @Override public void stop() throws Exception { HOLD.stop(); }
                }, steps, org.lumen.menu.LensPulse.FOCUS_MS, org.lumen.menu.LensPulse.THREAD));
            } catch (Exception e) {
                Log.w(App.TAG, "focus pulse " + dir + ": " + e);
                got.set(0);
                sRetries = 0;
                if (HOLD.moving()) H.postDelayed(RETRY, FocusHold.STOP_RETRY_MS);
            }
            sMoving = HOLD.moving();
            done.countDown();
        });
        try {
            done.await(steps * (org.lumen.menu.LensPulse.FOCUS_MS + org.lumen.menu.LensPulse.GAP_MS) + 5_000,
                    java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return got.get();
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
