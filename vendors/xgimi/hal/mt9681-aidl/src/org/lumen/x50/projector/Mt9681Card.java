// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import org.lumen.projector.geometry.CardIo;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.MotorThread;
import org.lumen.ui.TvFocus;

/**
 * An MT9681 projector behind a card of the geometry. The cards have one thread to the vendor, so the closing calls of one are out
 * before the next one begins. The vendor's service is always there, or a call throws. The stock's pages do not close by themselves.
 */
final class Mt9681Card<I extends CardIo> implements CardVendor<I> {
    private static final Handler HAL;

    static {
        HandlerThread t = new HandlerThread("lumen-card-hal");
        t.start();
        HAL = new Handler(t.getLooper());
    }

    private final I io;

    /** {@code io} keeps the session of this one card. */
    Mt9681Card(I io) { this.io = io; }

    /** The timer of a motor that a held key of a card runs. */
    static MotorThread motor(HeldMotor motor, String name, MotorThread.Job timeUp) { return new MotorThread(HAL, motor, Unit.TAG, name, timeUp); }

    /** Main thread, for what is no card: something without a page has the motors, an auto keystone or a moving lens. The note says so. */
    static boolean refused(Context c) {
        GeometryOwner.Refusal why = GeometryOwner.refusal();
        if (why == null) return false;
        Log.i(Unit.TAG, "geometry page refused: " + why);
        TvFocus.toast(c, why == GeometryOwner.Refusal.KEYSTONE ? R.string.lumen_auto_keystone_is_running_try : R.string.lm_moving, false);
        return true;
    }

    @Override public boolean ready() { return Unit.known(); }

    @Override public boolean run(Job<I> job) {
        return HAL.post(() -> {
            try {
                job.run(io);
            } catch (Exception e) {
                Log.w(Unit.TAG, "card: " + e);
            }
        });
    }

    @Override public boolean closesIdle() { return false; }
}
