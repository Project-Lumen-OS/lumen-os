// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

/**
 * Whether the projector stands by with the light off while Android stays awake, on every family: the standby that a family has
 * ({@link StandbyController} on the gmpf projectors, {@link LampStandby} on the Play 6) sets it, everybody else asks here, also
 * the other apps through {@link StandbyStateProvider}. A family without such a standby never sets it. Any thread.
 */
public final class StandbyState {
    /** Lumen Home, org.lumen.tvinput and the problem reports listen for it: extra {@link #EXTRA_STANDBY}, under {@link #PERMISSION_STANDBY_STATE}. */
    public static final String ACTION_STANDBY_CHANGED = "org.lumen.projector.action.STANDBY_CHANGED";
    public static final String EXTRA_STANDBY = "standby";
    /** The signature permission of the state, declared by the projector app. */
    public static final String PERMISSION_STANDBY_STATE = "org.lumen.projector.permission.STANDBY_STATE";

    enum Phase {
        /** In use, or Android sleeps. */
        NONE,
        /** The app started again during a standby of this boot and has not entered it again yet: a wake ends it already. */
        RESTORING,
        /** The light is going off. */
        ENTERING,
        /** The light is off. */
        HELD
    }

    private static volatile Phase sPhase = Phase.NONE;
    /** uptimeMillis of our last shutdown or restart request, -1 without one, and how long it counts as on its way. */
    private static volatile long sShutdownAt = -1, sShutdownStuckMs;
    /** uptimeMillis of the last wake by the user or an HDMI device, -1 before the first. */
    private static volatile long sWokeAt = -1;

    private StandbyState() { }

    /** The light is off or going off, or a standby of this boot waits to be entered again. */
    public static boolean isActive() { return sPhase != Phase.NONE; }

    static Phase phase() { return sPhase; }

    /** The standby has been entered and has not ended. */
    static boolean entered() { return sPhase == Phase.ENTERING || sPhase == Phase.HELD; }

    static void to(Phase phase) { sPhase = phase; }

    /** Tells the other apps what {@link #isActive} says now. */
    static void tell(Context app) {
        try {
            app.sendBroadcast(new Intent(ACTION_STANDBY_CHANGED).putExtra(EXTRA_STANDBY, isActive()).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY),
                    PERMISSION_STANDBY_STATE);
        } catch (Throwable t) {
            Log.w("LumenStandby", "broadcast: " + t);
        }
    }

    /** Our shutdown or restart is asked for now; it counts as on its way for {@code stuckMs} at most. Its time names it. */
    static long shutdownAsked(long stuckMs) {
        long at = SystemClock.uptimeMillis();
        sShutdownStuckMs = stuckMs;
        sShutdownAt = at;
        return at;
    }

    /** The request of {@code at} is the last one, and nobody has said that it failed. */
    static boolean isLastShutdown(long at) { return sShutdownAt == at; }

    static void shutdownFailed() { sShutdownAt = -1; }

    /** Our own shutdown or restart is on its way: a wake now would light the lamp for a projector that turns off. */
    public static boolean shutdownInFlight() {
        long at = sShutdownAt;
        return at >= 0 && SystemClock.uptimeMillis() - at < sShutdownStuckMs;
    }

    static void woken() { sWokeAt = SystemClock.uptimeMillis(); }

    /** Milliseconds since somebody ended the standby, Long.MAX_VALUE if nobody did: the press that woke must not also press a tile of Lumen Home. */
    public static long msSinceWake() {
        long at = sWokeAt;
        return at < 0 ? Long.MAX_VALUE : SystemClock.uptimeMillis() - at;
    }
}
