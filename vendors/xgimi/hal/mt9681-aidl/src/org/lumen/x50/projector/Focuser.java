// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import org.lumen.menu.LensPulse;
import org.lumen.projector.geometry.HeldMotor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The app's one focus motor ({@link HeldMotor}) on its own thread "lumen-focus" (Gmpf refuses the main thread). Every
 * focus call of the app (the overlay keys, the remote's focus keys, auto focus) goes through here, so they reach the
 * vendor in key order. The calls are those of the stock remote overlay (SystemUI FocusAdjust): manualFocus(17) once when
 * the overlay opens (showFocusAdjust); then (newVontrolAf) a LEFT key DOWN sends 1 (nearer), a RIGHT key DOWN 0
 * (farther) and the key UP 2 (stop), so a short press is a short step.
 */
final class Focuser {
    private Focuser() {}

    interface Job { void run() throws Exception; }

    private static final Handler H;
    private static final Hal HAL = new Gmpf();
    private static final HeldMotor MOTOR = new HeldMotor(new HeldMotor.Drive() {
        @Override public void start(int way) throws Exception { HAL.manualFocus(way); }

        @Override public void stop() throws Exception { HAL.manualFocus(Hal.FOCUS_STOP); }
    });
    private static volatile boolean sMoving;

    static {
        HandlerThread t = new HandlerThread("lumen-focus");
        t.start();
        H = new Handler(t.getLooper());
    }

    /** No key repeat for too long, or a stop that did not go through. */
    private static final Runnable TIMER = () -> {
        Log.w(App.TAG, "focus: stopping without a key up");
        act("stop", MOTOR::timeUp);
    };

    /** The lens may be moving (a key is held or a stop is pending). Any thread. */
    static boolean isMoving() {
        return sMoving;
    }

    /** The overlay opens: manualFocus(17). */
    static void enter() {
        run("enter", () -> HAL.manualFocus(Hal.FOCUS_ENTER));
    }

    /** A focus key DOWN, repeat 0: Hal.FOCUS_NEAR (LEFT) or Hal.FOCUS_FAR (RIGHT). */
    static void press(int dir) {
        H.post(() -> act("press " + dir, () -> start(dir)));
    }

    /** A key repeat of the held focus key: no HAL call. */
    static void feed() {
        H.post(() -> { if (MOTOR.feed()) arm(); });
    }

    /** The key UP, focus loss, the overlay closing: stop if the lens may be moving. */
    static void stop() {
        H.post(() -> act("stop", MOTOR::stop));
    }

    /**
     * The network API's focus steps (ProjectorFeatures.LensSteps): {@code steps} pulses of the stock settings' focus step
     * (LensPulse.FOCUS_MS: 1 or 0, the hold, 2) on this thread after the queued key work, the caller blocked until they
     * ran. A stop that failed is retried as after a key. Returns the pulses that ran to their stop, -1 when the thread
     * did not answer in time.
     */
    static int pulse(int dir, int steps) {
        AtomicInteger got = new AtomicInteger(-1);
        CountDownLatch done = new CountDownLatch(1);
        H.post(() -> {
            act("pulse " + dir, () -> {
                int ran = 0;
                try {
                    ran = LensPulse.run(new LensPulse.Motor() {
                        @Override public void start() throws Exception {
                            sMoving = true;
                            Focuser.start(dir);
                        }

                        @Override public void stop() throws Exception { MOTOR.stop(); }
                    }, steps, LensPulse.FOCUS_MS, LensPulse.THREAD);
                } finally {
                    got.set(ran);
                }
            });
            done.countDown();
        });
        try {
            done.await(steps * (LensPulse.FOCUS_MS + LensPulse.GAP_MS) + 5_000, TimeUnit.MILLISECONDS);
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

    /** One call of the motor on this thread, then its timer as it stands now. */
    private static void act(String what, Job j) {
        try {
            j.run();
        } catch (Exception e) {
            Log.w(App.TAG, "focus " + what + ": " + e);
        }
        sMoving = MOTOR.moving();
        arm();
    }

    private static void arm() {
        H.removeCallbacks(TIMER);
        if (MOTOR.timer() >= 0) H.postDelayed(TIMER, MOTOR.timer());
    }

    private static void start(int dir) throws Exception {
        if (dir != Hal.FOCUS_NEAR && dir != Hal.FOCUS_FAR) throw new IllegalArgumentException("focus direction " + dir);
        MOTOR.press(dir);
    }
}
