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
 * pattern and saves nothing. The vendor keeps its switches over a power cut, so what goes off is marked on disk before
 * ({@link PowerMarks}), and switched on again when the projector is in use again, also by the next start of the app or the next
 * boot. A trigger that the user sets meanwhile is the user's. Without the mark they stay on, and a bump may light the pattern: the watch of
 * the standby takes that light off again ({@link StandbyWatch}).
 */
public final class MotionHold {
    private static final String TAG = "LumenStandby";
    private static final String K_HELD = "pw_move_off";
    private static final int KEYSTONE = 1, FOCUS = 2;
    /** The first try after the light is asked for, then again while the vendor does not take it. */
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

    private interface Get { boolean on() throws Exception; }

    private interface Set { void to(boolean on) throws Exception; }

    /** The standby begins. Main thread. */
    static void hold() {
        boolean queued = Hal.run((g, g2) -> {
            GmpfCorners.resumeAfterAngles(sApp, g);
            int on = (reads(KEYSTONE, g::getMoveAk) ? KEYSTONE : 0) | (reads(FOCUS, g::getMoveAf) ? FOCUS : 0);
            if (on == 0) return;
            if (!hold(on)) {                                    // a cut after it would leave them off for good
                Log.w(TAG, "standby: the mark is not on the disk, motion triggers left as they are (" + names(on) + ")");
                return;
            }
            if ((on & KEYSTONE) != 0) writes(KEYSTONE, g::setMoveAk, false);
            if ((on & FOCUS) != 0) writes(FOCUS, g::setMoveAf, false);
            Log.i(TAG, "standby: motion triggers off (" + names(on) + ")");
            Ui.main().post(() -> { if (inUse()) giveBack("standby already over"); });
        });
        if (!queued) Log.w(TAG, "standby: HAL not available, motion triggers left as they are");
    }

    /** One that cannot be read stays as it is. */
    private static boolean reads(int trigger, Get get) {
        try {
            return get.on();
        } catch (Exception e) {
            Log.w(TAG, names(trigger) + " not read: " + e);
            return false;
        }
    }

    private static boolean writes(int trigger, Set set, boolean on) {
        try {
            set.to(on);
            return true;
        } catch (Exception e) {
            Log.w(TAG, names(trigger) + " to " + on + ": " + e);
            return false;
        }
    }

    /** The projector is in use again. While it is dark they stay off. Main thread. */
    static void giveBack(String why) { giveBack(why, 0); }

    private static void giveBack(final String why, final int tries) {
        if (held() == 0) return;
        Runnable retry = () -> Ui.main().post(() -> {
            if (tries + 1 < TRIES) {
                Ui.main().postDelayed(() -> giveBack(why, tries + 1), RETRY_MS);
            } else {
                Log.w(TAG, "motion triggers not restored (" + why + "): the vendor does not take them. The next start tries again");
            }
        });
        boolean queued = Hal.runDelayed((g, g2) -> {
            if (!inUse()) return;                               // dark again
            int held = held(), on = 0;                          // the user may have set one since
            if ((held & KEYSTONE) != 0 && writes(KEYSTONE, g::setMoveAk, true)) on |= KEYSTONE;
            if ((held & FOCUS) != 0 && writes(FOCUS, g::setMoveAf, true)) on |= FOCUS;
            if (on != 0) {
                mark(0, on);
                Log.i(TAG, "motion triggers restored (" + why + "): " + names(on));
            }
            if (on != held) retry.run();
        }, tries == 0 ? GIVE_BACK_DELAY_MS : 0, retry);
        if (!queued) retry.run();
    }

    /** The user set autofocus after moving (587), directly or through the smart autofocus: the value from before a standby must not come back later. Any thread. */
    public static void userSetFocus() { userSet(FOCUS); }

    /** The same for the keystone after a move (585). */
    public static void userSetKeystone() { userSet(KEYSTONE); }

    private static void userSet(int trigger) {
        if ((held() & trigger) == 0) return;
        mark(0, trigger);
        Log.i(TAG, names(trigger) + " set by the user: standby marker cleared");
    }

    private static boolean inUse() { return !StandbyState.isActive() && ScreenState.now(sApp).isOn(); }

    private static synchronized int held() { return sHeld; }

    /** HAL thread: {@code off} is marked, on the disk when it returns true. False: what was not held before is not held now. */
    private static boolean hold(int off) {
        final int fresh, now;
        synchronized (MotionHold.class) {
            fresh = off & ~sHeld;
            now = sHeld |= off;
        }
        if (PowerMarks.kept(e -> e.putInt(K_HELD, now))) return true;
        mark(0, fresh);
        return false;
    }

    /** The marks reach the disk in the order of these calls. Any thread. */
    private static synchronized void mark(int off, int back) {
        sHeld = (sHeld | off) & ~back;
        final int now = sHeld;
        PowerMarks.write(e -> e.putInt(K_HELD, now));
    }

    private static String names(int triggers) {
        return triggers == KEYSTONE ? "real-time keystone" : triggers == FOCUS ? "AF after moving" : "real-time keystone + AF after moving";
    }
}
