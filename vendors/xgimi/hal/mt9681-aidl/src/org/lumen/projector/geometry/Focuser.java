// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.os.Handler;
import android.os.HandlerThread;

import org.lumen.menu.LensPulse;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.FocusCard;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * The app's one focus motor ({@link HeldMotor}) on its own thread "lumen-focus" (Gmpf refuses the main thread). Every
 * focus call of the app (the overlay keys, the remote's focus keys, auto focus) goes through here, so they reach the
 * vendor in key order. The calls are those of the stock remote overlay (SystemUI FocusAdjust): manualFocus(17) once when
 * the overlay opens (showFocusAdjust); then (newVontrolAf) a LEFT key DOWN sends 1 (nearer), a RIGHT key DOWN 0
 * (farther) and the key UP 2 (stop), so a short press is a short step.
 */
public final class Focuser {
    private Focuser() {}

    private static final Handler H;
    private static final GeometryHal HAL = new GeometryGmpf();
    private static final HeldMotor MOTOR = new HeldMotor(new HeldMotor.Drive() {
        @Override public void start(int way) throws Exception { HAL.manualFocus(way); }

        @Override public void stop() throws Exception { HAL.manualFocus(GeometryHal.FOCUS_STOP); }
    }, GeometryOwed.mark(GeometryOwed.FOCUS), HeldMotor.Written.AFTER_THE_START);

    static {
        HandlerThread t = new HandlerThread("lumen-focus");
        t.start();
        H = new Handler(t.getLooper());
    }

    /** For the keys of the manual focus. */
    public static final FocusCard.Lens LENS = new FocusCard.Lens() {
        @Override public void start(int way) { press(way == FocusCard.LEFT ? GeometryHal.FOCUS_NEAR : GeometryHal.FOCUS_FAR); }

        @Override public void feed() { Focuser.feed(); }

        @Override public void stop() { Focuser.stop(); }
    };

    private static final MotorThread THREAD = new MotorThread(H, MOTOR, Unit.TAG, "focus", MOTOR::timeUp);

    /** The overlay opens: manualFocus(17). */
    public static void enter() {
        run("enter", () -> HAL.manualFocus(GeometryHal.FOCUS_ENTER));
    }

    /** A focus key DOWN, repeat 0: GeometryHal.FOCUS_NEAR (LEFT) or GeometryHal.FOCUS_FAR (RIGHT). */
    public static void press(int dir) {
        THREAD.post("press " + dir, () -> start(dir));
    }

    /** A key repeat of the held focus key: no HAL call. */
    public static void feed() {
        THREAD.feed();
    }

    /** The key UP, focus loss, the overlay closing: stop if the lens may be moving. */
    public static void stop() {
        THREAD.post("stop", MOTOR::stop);
    }

    /**
     * The network API's focus steps (ProjectorFeatures.LensSteps): {@code steps} pulses of the stock settings' focus step
     * (LensPulse.FOCUS_MS: 1 or 0, the hold, 2) on this thread after the queued key work, the caller blocked until they
     * ran. Before each one it asks {@code may} there. A stop that failed is retried as after a key. Returns the pulses that ran to their stop, -1 when the thread
     * did not answer in time.
     */
    public static int pulse(int dir, int steps, BooleanSupplier may) {
        AtomicInteger got = new AtomicInteger(-1);
        CountDownLatch done = new CountDownLatch(1);
        H.post(() -> {
            THREAD.run("pulse " + dir, () -> {
                int ran = 0;
                try {
                    ran = LensPulse.run(new LensPulse.Motor() {
                        @Override public boolean start() throws Exception {
                            if (!may.getAsBoolean()) return false;
                            Focuser.start(dir);
                            return true;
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

    /** Any other focus job (auto focus, the end of the overlay) after the queued key work. */
    public static void run(String what, MotorThread.Job j) { THREAD.post(what, j); }

    private static void start(int dir) throws Exception {
        if (dir != GeometryHal.FOCUS_NEAR && dir != GeometryHal.FOCUS_FAR) throw new IllegalArgumentException("focus direction " + dir);
        MOTOR.press(dir);
    }
}
