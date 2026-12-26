// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.MotorThread;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.hal.ManualFocus;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.panel.FocusCard;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The focus motor of the gmpf families and the Play 6, a {@link HeldMotor} on a thread of its own. What this class adds:
 *  - no move while an auto keystone runs or the lens goes to a stored position: the vendor moves the same motor then;
 *  - a move the other way, or on top of a stop that did not go through, sends the stop first and starts only after it;
 *  - a start that fails is stopped at once;
 *  - when the vendor is gone the mark on disk stays, and {@link #stopAndWait} of the next connection sends the stop.
 * Allowed manualFocus values: 17 (the window opened), 0 (stock RIGHT), 1 (stock LEFT), 2 (stop).
 * A stop is sent only when something may be moving (or the window entered 17): any manualFocus call interrupts a running
 * autofocus of the vendor.
 */
final class MotorController implements FocusCard.Lens {
    private static final String TAG = "LumenMotor";
    /** Its stop is owed (geometry.OwedCalls). */
    private static final String OWED = "focus_moving";
    /** The same in the preferences of the family's HAL session, as versions before 2026-12-26 kept it. */
    private static final String OLD_KEY = "manual_moving";

    /** The family's side. */
    interface Vendor {
        /** A call can reach the vendor now. */
        boolean ready();

        /** An auto keystone of ours is queued or runs. */
        boolean keystoneRuns();

        void send(ManualFocus value) throws Exception;
    }

    private final Context app;
    private final SafeHandler h;
    private final Vendor vendor;
    private final HeldMotor motor;
    private final MotorThread thread;
    private final boolean leaves;
    /** 17 went out for the window on screen, and no stop since (motor thread). */
    private boolean entered;

    /**
     * {@code leaves}: this vendor has a manual mode, so a window that closes without a move sends the stop too.
     * The Play 6 vendor has none ("invalid m_MF_StateMachine:17"), and there a stop could cut into an autofocus.
     */
    MotorController(Context app, SafeHandler h, HeldMotor.Written written, boolean leaves, Vendor vendor) {
        this.app = app;
        this.h = h;
        this.leaves = leaves;
        this.vendor = vendor;
        this.motor = new HeldMotor(new HeldMotor.Drive() {
            @Override public void start(int way) throws Exception { send(way == 1 ? ManualFocus.STOCK_LEFT : ManualFocus.STOCK_RIGHT); }

            @Override public void stop() throws Exception { send(ManualFocus.STOP); }
        }, OwedStore.calls(app).mark(OWED), written);
        this.thread = new MotorThread(h, motor, TAG, "manual focus", () -> stopping(motor::timeUp));
    }

    /** What a version before 2026-12-26 wrote down is owed here too. */
    static void takeOver(Context app, SharedPreferences old) { OwedStore.takeOver(app, old, OLD_KEY, OWED); }

    /** A dead process left the motor running, or its stop did not go through. */
    static boolean stopOwed(Context app) { return OwedStore.calls(app).owed(OWED); }

    private void send(ManualFocus value) throws Exception {
        vendor.send(value);
        Log.i(TAG, "manualFocus " + value);
    }

    // ------------------------------------------------------------------ any thread
    boolean isMoving() { return motor.moving(); }

    /** Nothing moves and no stop is owed (a failed stop leaves both). */
    boolean isIdleConfirmed() { return !motor.running(); }

    /** The window opened: manualFocus(17). */
    void enter() {
        thread.post("enter", () -> {
            if (!vendor.ready() || vendor.keystoneRuns() || motor.moving()) return;
            if (AkOverlay.isActive()) { Log.i(TAG, "manualFocus(17) refused: auto keystone overlay active"); return; }
            try {
                send(ManualFocus.ENTER);
                entered = true;
            } catch (ReplyException e) {
                entered = true;                                    // delivered
                Log.w(TAG, "manualFocus(17) reply: " + e);
            }
        });
    }

    /** Key DOWN with repeatCount 0. way 1 = stock LEFT, 0 = stock RIGHT. */
    @Override public void start(int way) { thread.post("start " + way, () -> startNow(way)); }

    /** Key repeat (no HAL call). */
    @Override public void feed() { thread.feed(); }

    /** Key UP, focus loss, screen off, a motor limit: stop if anything may be moving. */
    @Override public void stop() { thread.post("stop", this::stopNow); }

    /** The window closed: stop if anything may be moving, or to leave the manual mode. */
    void exit() {
        thread.post("exit", () -> {
            if (leaves && entered && !motor.running()) send(ManualFocus.STOP);
            else stopNow();
            entered = false;
        });
    }

    /**
     * The window closed because an autofocus starts: a window that only entered 17 leaves without a stop, which would
     * interrupt the vendor's running autofocus (the autofocus itself ends the manual mode).
     */
    void exitForAutofocus() {
        thread.post("exit", () -> {
            stopNow();
            entered = false;
        });
    }

    /** From other worker threads (a keystone, a new connection): stop if anything may be moving, and wait until done. */
    boolean stopAndWait(long timeoutMs) {
        if (h.isCurrentThread()) {
            thread.run("stop", this::stopNow);
            return true;
        }
        final CountDownLatch done = new CountDownLatch(1);
        h.post(() -> {
            try { thread.run("stop", this::stopNow); } finally { done.countDown(); }
        });
        try {
            return done.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** The vendor died: nothing is reachable. */
    void onHalDied() {
        thread.post("vendor gone", () -> {
            motor.gone();
            entered = false;
        });
    }

    String describe() {
        return motor.moving() ? "moving, direction " + motor.way() : motor.running() ? "stop not confirmed" : "idle";
    }

    // ------------------------------------------------------------------ motor thread
    private void startNow(int way) throws Exception {
        if (way != 0 && way != 1 || !vendor.ready()) return;
        if (vendor.keystoneRuns()) {
            Log.i(TAG, "move refused: auto keystone in flight");
            Ui.toast(app, R.string.toast_kst_busy);
            return;
        }
        if (AkOverlay.isActive()) {          // the vendor's auto keystone runs its own autofocus and zoom motor
            Log.i(TAG, "move refused: auto keystone overlay active");
            return;
        }
        if (GeometryOwner.isOpen(GeometryOwner.Tool.MEMORY)) {      // and so does its way back to a stored lens position
            Log.i(TAG, "move refused: the lens goes to a stored position");
            Ui.toast(app, R.string.lumen_the_lens_is_moving);
            return;
        }
        if (motor.running() && motor.way() != way) {
            stopNow();
            if (motor.running()) return;     // never start on top of a stop that did not go through
        }
        try {
            motor.press(way);
        } catch (HeldMotor.NotWritten e) {
            Log.e(TAG, "no move: " + e.getMessage());
            Ui.toast(app, R.string.toast_failed);
        } catch (Exception e) {
            Log.w(TAG, "start " + way + " failed, stopping: " + e);
            stopNow();                       // it may have started
        }
    }

    private void stopNow() throws Exception { stopping(motor::stop); }

    /** A stop that fails because the vendor is gone waits for the next connection, any other one for the motor's timer. */
    private void stopping(Callable<Boolean> stop) throws Exception {
        try {
            if (stop.call()) entered = false;
        } catch (Exception e) {
            if (vendor.ready()) throw e;
            Log.w(TAG, "stop failed, the vendor is gone: the next connection sends it: " + e);
            motor.gone();
            entered = false;
        }
    }
}
