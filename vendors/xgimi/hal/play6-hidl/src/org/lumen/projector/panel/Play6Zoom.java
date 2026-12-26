// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.geometry.ZoomIo;
import org.lumen.projector.geometry.ZoomScale;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.hal.ShiftDir;
import org.lumen.projector.ui.OverlayPanelHost;

import java.util.Arrays;

/**
 * Zoom and shift of the Play 6, the stock ZoomDisplacementWind of a platform without a zoom motor (zoom.ini ZoomControlEn = 0): the
 * keystone engine makes the picture smaller and moves it inside the panel, in the bracket of {@link Play6AdjustSession}.
 *
 * <p>The size: 117 the range and 116 the step, 0 = the whole picture; one press is 118 to the step beside 116, as the stock
 * setScreenResolutions. The vendor decides where the end is, the range of 117 is no limit. The optical step never moves
 * here: when it does, the answers are not what they seem, and the screen closes.
 *
 * <p>The place: 141 as a check, then 141, and 186 with the four checks where the picture stands. The vendor counts its sizes anew from
 * the moved picture, so 200 ms after the last move the zoom session begins again (120, 121, 117, 116); the stock sends 121 alone, which
 * this vendor refuses inside a session, and then the range keeps the values from before the move while 116 went back to 0.
 *
 * <p>The reset is the one of the keystone page (207, 130), 500 ms before the next session, as the stock. No boot logo (158) here.
 */
public final class Play6Zoom implements ZoomIo, ShiftIo {
    private static final String TAG = "LumenZoom";
    private static final int MOST = Play6Gmpf.ZOOM_STEP_MAX, LEAST = Play6Gmpf.ZOOM_STEP_MIN, AT_EDGE = -1;
    private static final ZoomScale.Bounds DIAL = new ZoomScale.Bounds(0, 0, MOST);
    private static final long RESTS_MS = 200, AFTER_RESET_MS = 500;

    /** 117 or 116 made no sense in this process: the row stays hidden. */
    private static volatile boolean sUnsupported;

    private final Context app;
    private Play6Gmpf g;
    private Play6Gmpf2 g2;
    private int optical;

    private Play6Zoom(Context app) { this.app = app; }

    private Play6Zoom with(Play6Gmpf g, Play6Gmpf2 g2) {
        this.g = g;
        this.g2 = g2;
        return this;
    }

    static boolean isUnsupported() { return sUnsupported; }

    static void markUnsupported(String why) {
        if (!sUnsupported) Log.w(TAG, "zoom and shift hidden for this process: " + why);
        sUnsupported = true;
    }

    /** Main thread. */
    public static void open(Context app, Runnable back) {
        Play6Zoom z = new Play6Zoom(app);
        CardVendor<ZoomIo> vendor = Play6PanelIo.vendor(z::with);
        ZoomPanel.open(app, OverlayPanelHost.get(app), vendor, new Play6ZoomKeys(), back);
    }

    @Override public int refusal() { return Play6PanelIo.refusal(g, g2); }

    @Override public boolean open(String who) {
        if (!Play6AdjustSession.pushPullOn(app, g2, who)) return false;
        Play6AdjustSession.pauseRealtime(app, g, who);
        return true;
    }

    @Override public boolean close(String who, boolean moved) { return Play6AdjustSession.close(app, g, g2, who); }

    @Override public boolean badReply(Throwable t) { return t instanceof ReplyException; }

    // ------------------------------------------------------------------ the size

    /** 117 and 116 of a new session: {the first digital step, the last, the one now}, null = they make no range. */
    private int[] range(String who) throws Exception {
        Play6AdjustSession.zoomRestart(app, g, who);
        int[] range = g.getZoomStepRange(), step = g.getZoomStep();
        optical = step[1];
        int lo = Math.min(range[3], range[4]), hi = Math.max(range[3], range[4]), at = step[2];
        boolean usable = hi > lo && hi - lo <= MOST && lo >= LEAST && hi <= MOST && at >= lo && at <= hi;
        Log.i(TAG, who + ": 117 " + Arrays.toString(range) + ", 116 " + Arrays.toString(step) + (usable ? "" : ": no range"));
        return usable ? new int[] {lo, hi, at} : null;
    }

    /** {@code last} is not asked for: a press reads for itself. */
    @Override public Size size(Size last) throws Exception {
        try {
            int[] r = range("zoom");
            return r == null ? null : new Size(new ZoomScale(DIAL, 0, 0, r[0], r[1]), r[2] - r[0], -1, 0, 0);
        } catch (ReplyException e) {
            markUnsupported("117 / 116: " + e.getMessage());
            throw e;
        }
    }

    /** The dial counts what the vendor took, whatever number it gives the step. */
    @Override public Press press(Size last, int dir) throws Exception {
        int[] now = g.getZoomStep();
        int to = now[2] + dir;
        if (now[1] != optical) return new Press(Answer.LOST, last);
        if (to < LEAST || to > MOST) return new Press(Answer.END, last);
        int r = g.setDigitalZoomStep(to);
        int[] is = g.getZoomStep();
        Log.i(TAG, "118(" + to + ") -> " + r + ", 116 " + Arrays.toString(is));
        if (is[1] != optical) return new Press(Answer.LOST, last);
        if (r != 0 || is[2] != to) return new Press(Answer.END, last);
        return new Press(Answer.MOVED, last.at(on(last.dial, last.at + dir), -1));
    }

    /** A vendor that goes further than its range said does not leave the dial. */
    private static int on(ZoomScale dial, int at) { return Math.max(0, Math.min(dial.last(), at)); }

    @Override public Size rested(Size last) throws Exception {
        int[] r = range("after a move");
        return r == null || last == null ? last : last.at(on(last.dial, r[2] - r[0]), -1);
    }

    @Override public long reset() throws Exception {
        Log.i(TAG, "reset: 207(0), 130 -> " + g.resetKeystone());
        return AFTER_RESET_MS;
    }

    // ------------------------------------------------------------------ the place

    @Override public ShiftIo shift() { return this; }

    @Override public Place press(Way way, boolean repeat) throws Exception {
        ShiftDir dir = ShiftDir.valueOf(way.name());
        int check = g.shiftPicture(dir, true), r = check == 0 ? g.shiftPicture(dir, false) : check;
        Log.i(TAG, "141(" + dir + ") check " + check + " -> " + r);
        if (check != 0) return look().says(Says.EDGE);
        return r == AT_EDGE ? look() : look().rests(RESTS_MS);
    }

    @Override public Place look() {
        Corners is = null;
        try {
            is = g.getKeystonePoints();
        } catch (Exception e) {
            Log.w(TAG, "186: " + e);
        }
        return Place.of(Corners.spot(is, g.shiftChecks()));
    }
}
