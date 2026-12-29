// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.OwedCalls.Close;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.ReplyException;

import java.util.List;

/**
 * The vendor session of the three Play 6 cards that adjust the picture: the corners ({@link CornerPanel},
 * stock KeyStoneWind), zoom and shift ({@link Play6Zoom}, stock ZoomDisplacementWind) and {@link RotatePanel} (stock RotateWind).
 * The stock windows bracket their work the same way, and so do we:
 *   open:  IGmpf2 125(1) setPushPullScreenState (stock GmSystemManager.setPushPullScreenState(1), first); when it
 *          is not delivered the card closes BEFORE any IGmpf write;
 *          586 real-time keystone, and only when it is on 573(2,false) (stock mAkStatus); the zoom card then
 *          121 zoomStart(0).
 *   close: the zoom card 120 zoomFinish(0); 573(2,true) only when this session paused it; IGmpf2 125(0).
 *          Never 158 generateLogoByTrapezoid and nothing of MBOOT, env or calibration.
 * What a session still owes the vendor is written down before each opening call ({@link OwedCalls}), so a process death
 * mid-session is settled by {@link #install} 5 s after the next IGmpf (re)connect, with a bounded retry. One card is open
 * at a time, so they owe the same things. HAL thread only, except install.
 */
public final class Play6AdjustSession {
    static final String TAG = "LumenAdjust";
    /** Real-time keystone was on and this session sent 573(2,false): 573(2,true) owed. */
    private static final String KEYSTONE = "adjust_ak_paused";
    /** IGmpf2 125(1) was sent: 125(0) owed. */
    private static final String SCREEN = "adjust_screen";
    /** IGmpf 121 zoomStart(0) was sent: 120 zoomFinish(0) owed. */
    private static final String ZOOM = "adjust_zoom";
    private static final long RECOVER_DELAY_MS = 5_000;
    private static final int RETRY_MAX = 3;
    private static final long RETRY_GAP_MS = 5_000;

    private Play6AdjustSession() {}

    /**
     * Play6Modules at the start gate: after every IGmpf (re)connect, whatever an adjustment session still owes the
     * vendor (markers) is sent once; a failure re-arms the bounded retry. No HAL call here.
     */
    public static void install(Context ctx) {
        final Context app = ctx.getApplicationContext();
        // the file of versions before 2026-12-26
        OwedStore.takeOver(app, "p6_adjust", "rt_paused", KEYSTONE);
        OwedStore.takeOver(app, "p6_adjust", "push_pull", SCREEN);
        OwedStore.takeOver(app, "p6_adjust", "zoom_session", ZOOM);
        OwedStore.takeOver(app, "p6_kst", "rt_paused", KEYSTONE);
        OwedStore.takeOver(app, "p6_kst", "push_pull", SCREEN);
        Hal.addConnectedListener(() -> {
            OwedCalls owed = OwedStore.calls(app);
            if (!owed.owed(ZOOM) && !owed.owed(KEYSTONE) && !owed.owed(SCREEN)) return;      // nothing owed: no task
            Hal.runDelayed((g, g2) -> {
                if (!recover(app, g, g2, "connect")) scheduleRetry(app, 1);
            }, RECOVER_DELAY_MS);
        });
    }

    // ------------------------------------------------------------------ open
    /**
     * HAL thread. IGmpf2 125(1) first. False = not delivered (guard closed, transport error, no mark on the disk): the caller closes
     * before any IGmpf write. A delivered call with a bad reply counts as sent (125(0) stays owed).
     */
    static boolean pushPullOn(Context app, Play6Gmpf2 g2, String who) {
        if (!OwedStore.calls(app).owe(SCREEN)) return false;
        try {
            Log.i(TAG, who + ": IGmpf2 125(1) -> " + g2.setAdjustScreenOpen(true));
            return true;
        } catch (ReplyException e) {
            Log.w(TAG, who + ": IGmpf2 125(1) delivered, bad reply (continuing): " + e.getMessage());
            return true;
        } catch (Throwable t) {
            OwedStore.calls(app).paid(SCREEN);
            Log.w(TAG, who + ": IGmpf2 125(1) not delivered: " + t);
            return false;
        }
    }

    /**
     * HAL thread. 586, then 573(2,false) only when real-time keystone is on (a "paused" marker left by an earlier
     * session counts as on). 586 unreadable and no marker: not paused. Returns true when this session paused it.
     */
    static boolean pauseRealtime(Context app, Play6Gmpf g, String who) {
        boolean on;
        if (OwedStore.calls(app).owed(KEYSTONE)) {
            on = true;
            Log.i(TAG, who + ": paused marker present: real-time keystone counted as on");
        } else {
            try {
                on = g.getMoveAk();                                    // 586
                Log.i(TAG, who + ": 586 real-time keystone -> " + on);
            } catch (Throwable t) {
                Log.w(TAG, who + ": 586: " + t + " (573 not sent)");
                return false;
            }
        }
        if (!on) return false;
        if (!OwedStore.calls(app).owe(KEYSTONE)) {
            Log.w(TAG, who + ": 573(2,false) not sent, its mark is not on the disk");
            return false;
        }
        try {
            Log.i(TAG, who + ": 573(2,false) -> " + g.setRealtimeAkTemporarily(false));
        } catch (Throwable t) {
            Log.w(TAG, who + ": 573(2,false): " + t + " (continuing)");
        }
        return true;
    }

    /** HAL thread. 121 zoomStart(0) with its marker; throws when not delivered (nothing owed then). */
    static void zoomStart(Context app, Play6Gmpf g, String who) throws Exception {
        OwedStore.calls(app).mustOwe(ZOOM);
        try {
            Log.i(TAG, who + ": 121 zoomStart(0) -> " + g.zoomSessionStart());
        } catch (ReplyException e) {
            Log.w(TAG, who + ": 121 delivered, bad reply (continuing): " + e.getMessage());
        } catch (Exception e) {
            OwedStore.calls(app).paid(ZOOM);
            throw e;
        }
    }

    /**
     * HAL thread. 120 zoomFinish(0) then 121 zoomStart(0): a fresh zoom session (stock initZoom(stepChange = true)).
     * The zoom card runs it after a move: the vendor re-bases 116 to 0 on a move but keeps the 117 range of the
     * session start, so the last steps back to the full picture were refused (device test); a fresh
     * session answers the true range.
     */
    static void zoomRestart(Context app, Play6Gmpf g, String who) throws Exception {
        if (OwedStore.calls(app).pay(List.of(new Close(ZOOM, () -> zoomFinish(g, who)))) > 0) {
            throw new IllegalStateException("120 not delivered");
        }
        zoomStart(app, g, who);
    }

    // ------------------------------------------------------------------ close
    /** HAL thread. Sends everything that is owed, in stock order. True = nothing left. */
    static boolean close(Context app, Play6Gmpf g, Play6Gmpf2 g2, String who) {
        return OwedStore.calls(app).pay(List.of(
                new Close(ZOOM, () -> zoomFinish(g, who)),
                new Close(KEYSTONE, () -> {
                    if (!g.setRealtimeAkTemporarily(true)) throw new IllegalStateException("573(2,true) returned false");
                    Log.i(TAG, who + ": 573(2,true)");
                }),
                new Close(SCREEN, () -> screenOff(g2, who)))) == 0;
    }

    private static void zoomFinish(Play6Gmpf g, String who) throws Exception {
        try {
            Log.i(TAG, who + ": 120 zoomFinish(0) -> " + g.zoomSessionFinish());
        } catch (ReplyException e) {
            Log.w(TAG, who + ": 120 delivered, bad reply: " + e.getMessage());
        }
    }

    private static void screenOff(Play6Gmpf2 g2, String who) throws Exception {
        try {
            Log.i(TAG, who + ": IGmpf2 125(0) -> " + g2.setAdjustScreenOpen(false));
        } catch (ReplyException e) {
            Log.w(TAG, who + ": IGmpf2 125(0) delivered, bad reply: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ recovery
    private static boolean recover(Context app, Play6Gmpf g, Play6Gmpf2 g2, String who) {
        // the open card settles them
        for (GeometryOwner.Tool t : new GeometryOwner.Tool[] {GeometryOwner.Tool.CORNERS, GeometryOwner.Tool.ZOOM, GeometryOwner.Tool.ROTATION}) {
            if (GeometryOwner.isOpen(t)) return true;
        }
        if (GeometryOwner.isOpen(GeometryOwner.Tool.STEPS)) return false;      // the network API moves something: later
        Log.i(TAG, who + ": closing a card that was left open");
        return close(app, g, g2, who);
    }

    private static void scheduleRetry(final Context app, final int attempt) {
        if (attempt > RETRY_MAX) {
            Log.w(TAG, "marker retries used up: left to the next IGmpf connect");
            return;
        }
        boolean q = Hal.runDelayed((g, g2) -> {
            if (!recover(app, g, g2, "retry " + attempt)) scheduleRetry(app, attempt + 1);
        }, RETRY_GAP_MS);
        if (!q) Log.w(TAG, "marker retry not queued: left to the next IGmpf connect");
    }
}
