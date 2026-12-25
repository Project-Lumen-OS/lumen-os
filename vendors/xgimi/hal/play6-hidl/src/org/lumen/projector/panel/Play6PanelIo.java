// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.game.GameState;
import org.lumen.projector.geometry.CardIo;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.hal.AbsentException;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6KstPoint;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.hal.ShiftDir;
import org.lumen.projector.ui.OverlayPanelHost;

/**
 * The HAL steps of the cards that adjust the picture on the Play 6 (the corners, the rotation, zoom and shift), over the clients
 * that one Hal.run hands out, each in the bracket of {@link Play6AdjustSession}. HAL thread only, like the clients.
 */
public final class Play6PanelIo {
    private static final String TAG = "LumenCorners";
    /** 647: top speed, with or without the high frame rate. */
    private static final int TOP_SPEED = 2, TOP_SPEED_HFR = 3;

    private Play6PanelIo() {}

    private interface Steps<I> {
        I of(Play6Gmpf g, Play6Gmpf2 g2);
    }

    /** The bracket is on IGmpf2, so without it no card opens. */
    private static <I extends CardIo> CardVendor<I> vendor(Steps<I> steps) {
        return new CardVendor<I>() {
            @Override public boolean ready() { return Hal.hasGmpf2(); }

            @Override public boolean run(Job<I> job) { return Hal.run((g, g2) -> job.run(steps.of(g, g2))); }
        };
    }

    /** Main thread. */
    static void openCorners(Context app, Runnable back) {
        CornerPanel.open(app, OverlayPanelHost.get(app), vendor((g, g2) -> corners(app, g, g2)), R.string.lumen_manual_keystone, back);
    }

    /** Main thread. A turn is slow on this vendor (IGmpf2 138), so the keys add up. */
    static void openRotation(Context app, Runnable back) {
        RotatePanel.open(app, OverlayPanelHost.get(app), vendor((g, g2) -> rotate(app, g, g2)), true, back);
    }

    private static RotateIo rotate(Context app, Play6Gmpf g, Play6Gmpf2 g2) {
        return new RotateIo() {
            @Override public boolean open(String who) {
                if (!Play6AdjustSession.pushPullOn(app, g2, who)) return false;
                Play6AdjustSession.pauseRealtime(app, g, who);
                return true;
            }

            @Override public boolean close(String who, boolean moved) { return Play6AdjustSession.close(app, g, g2, who); }

            @Override public float[] rotation() throws Exception { return g2.getScreenRotation(); }

            @Override public boolean rotate(boolean cw, float deg) throws Exception { return g2.rotateScreen(cw, deg); }

            /** A 130 parsed on this projector (any process), as before the fold. */
            @Override public void supported() {
                try {
                    app.getSharedPreferences("lumen_rotate_lens", Context.MODE_PRIVATE).edit().putBoolean("ok", true).apply();
                } catch (Throwable ignored) { }
            }

            @Override public boolean badReply(Throwable t) { return t instanceof ReplyException || t instanceof AbsentException; }
        };
    }

    static ZoomIo zoom(Context app, Play6Gmpf g, Play6Gmpf2 g2) {
        return new ZoomIo() {
            @Override public boolean pushPullOn(String who) { return Play6AdjustSession.pushPullOn(app, g2, who); }

            @Override public boolean pauseRealtime(String who) { return Play6AdjustSession.pauseRealtime(app, g, who); }

            @Override public void zoomStart(String who) throws Exception { Play6AdjustSession.zoomStart(app, g, who); }

            @Override public void zoomRestart(String who) throws Exception { Play6AdjustSession.zoomRestart(app, g, who); }

            @Override public boolean close(String who) { return Play6AdjustSession.close(app, g, g2, who); }

            @Override public int[] zoomStepRange() throws Exception { return g.getZoomStepRange(); }

            @Override public int[] zoomStep() throws Exception { return g.getZoomStep(); }

            @Override public int setDigitalZoomStep(int step) throws Exception { return g.setDigitalZoomStep(step); }

            @Override public int shift(Way dir, boolean check) throws Exception { return g.shiftPicture(dir(dir), check); }

            @Override public int resetKeystone() throws Exception { return g.resetKeystone(); }

            @Override public boolean replyRefused(Throwable t) { return t instanceof ReplyException; }
        };
    }

    /**
     * The stock KeyStoneWind of a platform without setKstPrepare, on a panel of 1920 x 1080: 666, IGmpf2 33 and 647 for the game
     * rule, 125(1), 586 and 573(2, false), 186 the corners, 150 the check, 185 the new corners and 186 again after each (the vendor
     * may put them elsewhere), then 573(2, true) and 125(0). What it reports for the whole picture is not known, so the reset (207,
     * 130, as the zoom card sends it) is whatever it reports after it. No boot logo here.
     */
    static CornersIo corners(Context app, Play6Gmpf g, Play6Gmpf2 g2) {
        return new CornersIo() {
            /** isGameKeystoneMutex: top speed, and the game mode runs or has set its picture. What cannot be read keeps nothing shut, as in the stock. */
            @Override public int refusal() {
                int picture = -1, option = -1;
                int[] game = null;
                try { picture = g.getPictureModeRaw(); } catch (Exception e) { Log.w(TAG, "666: " + e); }
                try { game = g2.getGameModeProp(); } catch (Exception e) { Log.w(TAG, "IGmpf2 33: " + e); }
                try { option = g.getGameModeOptionRaw(); } catch (Exception e) { Log.w(TAG, "647: " + e); }
                boolean fast = option == TOP_SPEED || option == TOP_SPEED_HFR;
                return fast && (Play6MenuGates.gamePicture(picture) || GameState.running(game)) ? R.string.panel_kst_game_mode : 0;
            }

            @Override public boolean open(String who) {
                if (!Play6AdjustSession.pushPullOn(app, g2, who)) return false;
                Play6AdjustSession.pauseRealtime(app, g, who);
                try {
                    Log.i(TAG, "keystone mode " + g.getKeystoneMode());
                } catch (Exception e) {
                    Log.w(TAG, "130: " + e);
                }
                return true;
            }

            @Override public Corners read() throws Exception { return g.getKeystonePoints(); }

            @Override public boolean check(Corners c) throws Exception { return g.checkKeystonePoints((Play6KstPoint) c); }

            @Override public int apply(Corners c) throws Exception { return g.applyKeystonePoints((Play6KstPoint) c); }

            @Override public String reset() throws Exception { return "207(0) sent, mode " + g.resetKeystone(); }

            @Override public boolean readsBack() { return true; }

            @Override public boolean close(String who, boolean moved) { return Play6AdjustSession.close(app, g, g2, who); }

            @Override public boolean badReply(Throwable t) { return t instanceof ReplyException; }
        };
    }

    private static ShiftDir dir(Way m) {
        switch (m) {
            case UP: return ShiftDir.UP;
            case DOWN: return ShiftDir.DOWN;
            case LEFT: return ShiftDir.LEFT;
            default: return ShiftDir.RIGHT;
        }
    }
}
