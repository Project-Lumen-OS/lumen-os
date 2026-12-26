// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.GmpfCorners;

/**
 * The vendor's motion triggers of the user (real-time keystone 586 / 585, autofocus after moving 588 / 587) during a standby:
 * those that are on are switched off, so that a bump of the dark projector runs no keystone and no autofocus, lights no
 * pattern and saves nothing. What was switched off is marked ({@link PowerMarks}) and switched on again when the projector is
 * in use again, also by the next start of the app or the next boot. Main thread.
 */
public final class MotionHold {
    private static final String TAG = "LumenStandby";
    private static final String K_HELD = "pw_move_off";
    private static final int KEYSTONE = 1, FOCUS = 2;
    /** The first try after the light is asked for, then again while the HAL is not up. */
    private static final long GIVE_BACK_DELAY_MS = 1_500, RETRY_MS = 5_000;
    private static final int TRIES = 120;

    private static Context sApp;
    /** The triggers that are off because of a standby (KEYSTONE | FOCUS), as marked. */
    private static int sHeld;

    private MotionHold() { }

    static void install(Context app) {
        if (sApp != null) return;
        sApp = app;
        try {
            sHeld = PowerMarks.read().getInt(K_HELD, 0);
        } catch (Throwable t) {
            Log.w(TAG, "motion marks: " + t);
        }
    }

    /** The standby begins. */
    static void hold() {
        boolean queued = Hal.run((g, g2) -> {
            int off = 0;
            GmpfCorners.resumeAfterAngles(sApp, g);
            try {
                if (g.getMoveAk()) {
                    g.setMoveAk(false);
                    off |= KEYSTONE;
                }
            } catch (Throwable t) {
                Log.w(TAG, "standby: real-time keystone 586/585: " + t);
            }
            try {
                if (g.getMoveAf()) {
                    g.setMoveAf(false);
                    off |= FOCUS;
                }
            } catch (Throwable t) {
                Log.w(TAG, "standby: AF after moving 588/587: " + t);
            }
            final int now = off;
            if (now == 0) return;
            Ui.main().post(() -> {
                mark(sHeld | now);
                Log.i(TAG, "standby: motion triggers off (" + names(now) + ")");
                if (inUse()) giveBack("standby already over");
            });
        });
        if (!queued) Log.w(TAG, "standby: HAL not available, motion triggers left as they are");
    }

    /** The projector is in use again. While it is dark they stay off. */
    static void giveBack(String why) { giveBack(why, 0); }

    private static void giveBack(final String why, final int tries) {
        if (sHeld == 0) return;
        final int held = sHeld;
        Runnable retry = () -> Ui.main().post(() -> {
            if (tries + 1 < TRIES) {
                Ui.main().postDelayed(() -> giveBack(why, tries + 1), RETRY_MS);
            } else {
                Log.w(TAG, "motion triggers not restored (" + why + "): HAL not available");
            }
        });
        boolean queued = Hal.runDelayed((g, g2) -> {
            if (!inUse()) return;                               // dark again
            int on = 0;
            try {
                if ((held & KEYSTONE) != 0) {
                    g.setMoveAk(true);
                    on |= KEYSTONE;
                }
            } catch (Throwable t) {
                Log.w(TAG, "restore 585: " + t);
            }
            try {
                if ((held & FOCUS) != 0) {
                    g.setMoveAf(true);
                    on |= FOCUS;
                }
            } catch (Throwable t) {
                Log.w(TAG, "restore 587: " + t);
            }
            final int now = on;
            if (now == 0) return;
            Ui.main().post(() -> {
                mark(sHeld & ~now);
                Log.i(TAG, "motion triggers restored (" + why + "): " + names(now));
            });
        }, tries == 0 ? GIVE_BACK_DELAY_MS : 0, retry);
        if (!queued) retry.run();
    }

    /** The user set autofocus after moving (587), directly or through the smart autofocus: the value from before a standby must not come back later. */
    public static void userSetFocus() {
        if ((sHeld & FOCUS) == 0) return;
        mark(sHeld & ~FOCUS);
        Log.i(TAG, "AF after moving set by the user: standby marker cleared");
    }

    private static boolean inUse() { return !StandbyState.isActive() && PowerActions.interactive(sApp); }

    private static void mark(final int held) {
        sHeld = held;
        PowerMarks.write(e -> e.putInt(K_HELD, held));
    }

    private static String names(int triggers) {
        return triggers == KEYSTONE ? "real-time keystone" : triggers == FOCUS ? "AF after moving" : "real-time keystone + AF after moving";
    }
}
