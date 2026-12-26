// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.projector.Family;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.game.GamePrefs;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.KstPoint;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.ui.OverlayPanelHost;

/**
 * The four corners of the gmpf projectors, as the stock KeyStoneWind asks for them (the codes are those of the Z9X):
 * 647 and the family's rules, the family's screen state (194), 586 and 573(2, false) while the real-time keystone is on, 186
 * the corners, 150 the check, 185 the new corners; after them 18(false, 0) if 18(true, 0) went out, 158(0) for the boot logo,
 * 573(2, true) and 194 again. 573 only arms the vendor's motion sensor again, it starts no keystone.
 *
 * <p>What the family does its own way is in {@link Family}: the lock of a top speed game, the refusal in 3D, 194, 18 and the reset.
 *
 * <p>The pause of the real-time keystone is also for the two shorter moves of the picture here, the shift of the zoom card and the
 * reset of the menu ({@link #pauseRealtime}), and for the level angles of the keystone page ({@link #pauseForAngles}). What a session
 * still owes is sent after the next connection, and three times 5 s after a call that failed.
 */
public final class GmpfCorners implements CornersIo {
    private static final String TAG = "LumenCorners";
    /** 18(true, 0) went out: 18(false, 0) is owed. */
    private static final String PREPARED = "corners_prepared";
    /** The real-time keystone was on and 573(2, false) went out: 573(2, true) is owed. */
    private static final String PAUSED = "realtime_paused";
    /** The same call, owed by the level angles, and by the card of the rotation. */
    private static final String BY_ANGLES = "angles_ak_paused";
    static final String BY_ROTATION = "rotate_ak_paused";
    private static final long AGAIN_MS = 5_000;
    private static final int TRIES = 3;

    private final Context app;
    private final OwedCalls owed;
    private final GmpfClient g;
    private final Gmpf2Client g2;

    GmpfCorners(Context app, GmpfClient g, Gmpf2Client g2) {
        this.app = app;
        this.owed = OwedStore.calls(app);
        this.g = g;
        this.g2 = g2;
    }

    /** Main thread. */
    public static void open(Context c, Runnable back) {
        Context app = c.getApplicationContext();
        CornerPanel.open(app, OverlayPanelHost.get(app), new GmpfCard<CornersIo>((g, g2) -> new GmpfCorners(app, g, g2)), Family.KST_TITLE, back);
    }

    // ------------------------------------------------------------------ what is owed

    /** App start: what a session left is sent after every connection, past the first calls of the vendor's start. */
    public static void install(Context c) {
        Context app = c.getApplicationContext();
        OwedStore.takeOver(app, "lumen_kst", "kst_prepared", PREPARED);           // the file of versions before 2026-12-26
        OwedStore.takeOver(app, "lumen_kst", "rt_paused", PAUSED);
        Hal.addConnectedListener(() -> later(app, 1));
    }

    private static void later(Context app, int attempt) {
        if (attempt > TRIES) {
            Log.w(TAG, "what is owed waits for the next connection");
            return;
        }
        Hal.runDelayed((g, g2) -> {
            OwedCalls owed = OwedStore.calls(app);
            if (!owed.owed(PREPARED) && !owed.owed(PAUSED) && !owed.owed(BY_ANGLES)) return;
            boolean paid = false;
            if (!GeometryOwner.busy()) {                                          // a card that is open may need the pause, and pays itself
                Log.i(TAG, "sending what a session owes");
                paid = unprepare(app, g2) & resume(app, g);
            }
            if (!paid) later(app, attempt + 1);
        }, AGAIN_MS);
    }

    /**
     * HAL thread, before the picture is moved: the real-time keystone pauses if it is on. True: {@link #resumeRealtime} is owed.
     * One that cannot be read is left alone, else the way back could switch on what the user switched off; one that is still
     * paused from before was on.
     */
    static boolean pauseRealtime(Context app, GmpfClient g, String who) {
        OwedCalls owed = OwedStore.calls(app);
        if (!owed.owed(PAUSED) && !owed.owed(BY_ANGLES)) {
            try {
                if (!g.getMoveAk()) return false;
            } catch (Exception e) {
                Log.w(TAG, who + ": real-time keystone not read, not paused: " + e);
                return false;
            }
        }
        owed.owe(PAUSED);
        try {
            Log.i(TAG, who + ": real-time keystone paused -> " + g.setRealtimeAkTemporarily(false));
        } catch (Exception e) {
            Log.w(TAG, who + ": pause: " + e);
        }
        return true;
    }

    /** HAL thread, after {@link #pauseRealtime} said true. */
    static void resumeRealtime(Context app, GmpfClient g, String who) {
        if (!resume(app, g)) {
            Log.w(TAG, who + ": the real-time keystone is still paused");
            later(app, 1);
        }
    }

    /**
     * HAL thread: the level angles begin. The vendor keeps one byte for the pause and for the switch of the user (586), so while they are
     * read the switch is asked for with {@link #pausedForAngles}, and set after {@link #resumeAfterAngles}.
     */
    static void pauseForAngles(Context app, GmpfClient g) throws Exception {
        if (!g.getMoveAk()) return;
        OwedStore.calls(app).owe(BY_ANGLES);
        Log.i(TAG, "level angles: keystone after a move paused -> " + g.setRealtimeAkTemporarily(false));
    }

    /** The keystone after a move is on, and waits for the level angles. */
    public static boolean pausedForAngles(Context app) { return OwedStore.calls(app).owed(BY_ANGLES); }

    /** HAL thread: the angles end, or the switch is about to change. A card that has opened meanwhile needs the pause still, and ends it itself. */
    public static void resumeAfterAngles(Context app, GmpfClient g) {
        OwedCalls owed = OwedStore.calls(app);
        if (!owed.owed(BY_ANGLES)) return;
        if (owed.owed(PAUSED) || owed.owed(BY_ROTATION)) owed.paid(BY_ANGLES);
        else resumeRealtime(app, g, "level angles");
    }

    /** Nothing owed, or the vendor said yes. */
    private static boolean resume(Context app, GmpfClient g) {
        OwedCalls owed = OwedStore.calls(app);
        if (!owed.owed(PAUSED) && !owed.owed(BY_ANGLES)) return true;
        try {
            boolean on = g.setRealtimeAkTemporarily(true);
            Log.i(TAG, "real-time keystone again -> " + on);
            if (on) {
                owed.paid(PAUSED);
                owed.paid(BY_ANGLES);
            }
            return on;
        } catch (Exception e) {
            Log.w(TAG, "real-time keystone again: " + e);
            return false;
        }
    }

    /** Nothing owed, or the vendor got the call, whatever it said. */
    private static boolean unprepare(Context app, Gmpf2Client g2) {
        OwedCalls owed = OwedStore.calls(app);
        if (!owed.owed(PREPARED)) return true;
        try {
            if (g2.hasKstPrepare()) Log.i(TAG, "setKstPrepare(false, 0) -> " + g2.setKstPrepare(false));
            owed.paid(PREPARED);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "setKstPrepare(false, 0): " + e);
            return false;
        }
    }

    // ------------------------------------------------------------------ the card

    /**
     * The stock's rules: a top speed game on HDMI (isGameKeystoneMutex: the option alone is not enough, as it keeps its last value
     * on every other source), and 3D.
     */
    @Override public int refusal() {
        GameModeOption o = null;
        try { o = g.getGameModeOption(); } catch (Exception e) { Log.w(TAG, "game option: " + e); }
        StringBuilder read = new StringBuilder();
        int rule = 0;
        if (o != null && o.isTopSpeed()) {
            boolean hdmi = InputWindow.get().onHdmi(g::getCurrentInputSource);
            read.append("option ").append(o).append(" hdmi=").append(hdmi);
            if (Family.kstGameLocked(g, g2, o.wire, hdmi, read, TAG)) rule = R.string.kst_reason_game;
        }
        if (rule == 0) {
            boolean threeD = Family.threeD(g);
            read.append(" 3D=").append(threeD);
            if (threeD) rule = Family.keystoneNote(RefusalReason.THREE_D);
        }
        Log.i(TAG, "rules: " + read + (rule == 0 ? "" : ": refused"));
        return rule;
    }

    @Override public boolean open(String who) {
        Family.kstScreenOpen(g2, true, TAG);
        pauseRealtime(app, g, who);
        return true;
    }

    @Override public Corners read() throws Exception { return g.getKeystonePoints(); }

    @Override public boolean check(Corners c) throws Exception { return g.checkKeystonePoints((KstPoint) c); }

    @Override public int apply(Corners c) throws Exception { return g.applyKeystonePoints((KstPoint) c); }

    @Override public String reset() throws Exception { return Family.kstStockReset(g, TAG); }

    @Override public Corners full() { return KstPoint.fullFrame(); }

    /**
     * 18(true, 0), which lets the vendor choose between the bend of its light engine and the quicker one of the display processor,
     * as the stock does. Off with persist.lumen.kst_prepare=0. 18(false, 0) goes out only after it: without it the vendor takes
     * the correction away and still reports the corners. The RS 20 with v1.6.52 has no such call.
     */
    @Override public void prepare() {
        if (!Family.KST_PREPARE || !SystemProperties.getBoolean("persist.lumen.kst_prepare", true) || !g2.hasKstPrepare()) {
            Log.i(TAG, "setKstPrepare not sent");
            return;
        }
        owed.owe(PREPARED);
        try {
            Log.i(TAG, "setKstPrepare(true, 0) -> " + g2.setKstPrepare(true));
        } catch (Exception e) {
            Log.w(TAG, "setKstPrepare(true, 0): " + e);
        }
    }

    /** The top speed of a game takes a correction away, so it asks whether there is one. */
    @Override public void moved(boolean full) {
        if (full) GamePrefs.keystoneFullFrame(app, "corners reset");
        else GamePrefs.keystoneChanged(app, "corners");
    }

    /** {@code saved}: the boot logo gets the same form (158), but not while an auto keystone runs. */
    @Override public void finish(boolean saved) {
        unprepare(app, g2);
        if (!saved || GeometryOwner.keystoneRuns()) return;
        try {
            Log.i(TAG, "boot logo -> " + g.regenerateBootLogo());
        } catch (Exception e) {
            Log.w(TAG, "boot logo: " + e);
        }
    }

    @Override public boolean close(String who, boolean moved) {
        boolean paid = resume(app, g) & !owed.owed(PREPARED);
        Family.kstScreenOpen(g2, false, TAG);
        if (!paid) later(app, 1);
        return paid;
    }

    @Override public boolean badReply(Throwable t) { return t instanceof ReplyException; }
}
