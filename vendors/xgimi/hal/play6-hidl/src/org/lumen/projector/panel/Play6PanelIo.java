// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.game.GameState;
import org.lumen.projector.geometry.CardIo;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.CornerSteps;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.geometry.GeometryLimit;
import org.lumen.projector.hal.AbsentException;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6KstPoint;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.ui.OverlayPanelHost;

/**
 * The HAL steps of the corners and of the rotation on the Play 6 (zoom and shift: {@link Play6Zoom}), over the clients that one
 * Hal.run hands out, each in the bracket of {@link Play6AdjustSession}. HAL thread only, like the clients.
 */
public final class Play6PanelIo {
    private static final String TAG = "LumenCorners";

    private Play6PanelIo() {}

    interface Steps<I> {
        I of(Play6Gmpf g, Play6Gmpf2 g2);
    }

    /** The bracket is on IGmpf2, so without it no card opens. */
    static <I extends CardIo> CardVendor<I> vendor(Steps<I> steps) {
        return new CardVendor<I>() {
            @Override public boolean ready() { return Hal.hasGmpf2(); }

            @Override public boolean run(Job<I> job) { return Hal.run((g, g2) -> job.run(steps.of(g, g2))); }
        };
    }

    /** Main thread. */
    static void openCorners(Context app, Runnable back) {
        CornerPanel.open(app, OverlayPanelHost.get(app), vendor((g, g2) -> corners(app, g, g2)), R.string.lumen_manual_keystone, back);
    }

    /** For the network API. */
    static CornerSteps cornerSteps(Context app) { return CornerSteps.of(app, () -> vendor((g, g2) -> corners(app, g, g2))); }

    /** Main thread. A turn is slow on this vendor (IGmpf2 138), so the keys add up. */
    static void openRotation(Context app, Runnable back) {
        RotatePanel.open(app, OverlayPanelHost.get(app), vendor((g, g2) -> rotate(app, g, g2)), true, back);
    }

    private static RotateIo rotate(Context app, Play6Gmpf g, Play6Gmpf2 g2) {
        return new RotateIo() {
            @Override public int refusal() { return Play6PanelIo.refusal(g, g2); }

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
                app.getSharedPreferences("lumen_rotate_lens", Context.MODE_PRIVATE).edit().putBoolean("ok", true).apply();
            }

            @Override public boolean badReply(Throwable t) { return t instanceof ReplyException || t instanceof AbsentException; }
        };
    }

    /**
     * The common rule ({@link GeometryLimit}: 647 the speed, IGmpf2 33 the game mode, 666 the picture) for the auto keystone, the corners, the zoom
     * and the rotation. What cannot be read refuses nothing, as in the stock, and 3D neither: this vendor corrects such a picture
     * (support_Trapezoid_3D 3). The note, 0 = none.
     */
    public static int refusal(Play6Gmpf g, Play6Gmpf2 g2) {
        return GeometryLimit.now(new GeometryLimit.Vendor() {
            @Override public Integer speed() { return GeometryLimit.read(g::getGameModeOptionRaw); }

            @Override public Boolean game(int speed) { return GameState.running(GeometryLimit.read(g2::getGameModeProp)); }

            @Override public Integer picture() { return GeometryLimit.read(g::getPictureModeRaw); }
        }) == GeometryLimit.NONE ? 0 : R.string.panel_kst_game_mode;
    }

    /**
     * The stock KeyStoneWind of a platform without setKstPrepare, on a panel of 1920 x 1080: the common rule, 125(1), 586 and 573(2, false), 186 the corners, 150 the check, 185 the new corners and 186 again after each (the vendor
     * may put them elsewhere), then 573(2, true) and 125(0). What it reports for the whole picture is not known, so the reset (207,
     * 130, as the zoom card sends it) is whatever it reports after it. No boot logo here.
     */
    static CornersIo corners(Context app, Play6Gmpf g, Play6Gmpf2 g2) {
        return new CornersIo() {
            @Override public int refusal() { return Play6PanelIo.refusal(g, g2); }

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
}
