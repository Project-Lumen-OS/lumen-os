// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.menu.LensPulse;
import org.lumen.menu.ProjectorFeatures.LensPositions;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Family;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.geometry.ZoomIo;
import org.lumen.projector.geometry.ZoomScale;
import org.lumen.projector.geometry.ZoomSteps;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.hal.ShiftDir;
import org.lumen.projector.ui.OverlayPanelHost;

import java.util.Arrays;

/**
 * The zoom of the gmpf projectors, as the stock ZoomStateView, ZoomUtils and KeyStoneManager (the codes are those of the Z9X; what the
 * family does its own way is in {@link Family}).
 *
 * <p>The dial ({@link ZoomScale}): the limit position, read by IGmpf2 13 as -1 while 116 says 0, then the steps 0..12 of the lens (117),
 * then the digital ones. One press is one place, one unit of the motor: IGmpf2 14 at the limit, 119 on the lens, 118 past its end. Both
 * calls of the lens block until the motor stopped, so 116 and 13 read right after them are final, and the clients refuse a step that is
 * not next to a fresh read. A projector whose lens has no motor ({@link Family#zoomLens}) has the digital steps alone, and nothing asks for its lens.
 *
 * <p>The other page moves the picture into the pixels that the digital zoom left free: 141 as a check, 141, while the real-time
 * keystone is paused; then 186 and the four checks say where it stands. A picture that was moved gets its boot logo at the end (158).
 *
 * <p>The reset is the one of the zoom alone: the digital steps back to 0, then 153(5, 10), which leaves the lens in the
 * limit position. The whole reset of the stock is a row of the menu.
 *
 * <p>Autofocus after the closing calls, only when the step of the lens (116) is another one than at the opening, as the stock
 * isZoomFocus: the limit position does not count, and there is no switch for it. The menu comes back after its card.
 */
public final class GmpfZoom implements ZoomIo, ShiftIo {
    private static final String TAG = "LumenZoom";
    /** The session in the list of owed closes. */
    private static final String OWED = "zoom_session";
    /** What is plausible on these lenses. */
    private static final ZoomScale.Bounds DIAL = new ZoomScale.Bounds(64, 4, 200);
    private static final int MOST_RATIO = 200, AT_EDGE = -1;
    private static final long RECOVER_MS = 6_000;
    /** The menu comes back at the latest this long after the autofocus was asked for, when no card came. */
    private static final long FOCUS_CARD_MS = 5_000;

    private final Context app;
    private GmpfClient g;
    private Gmpf2Client g2;
    private ZoomScale dial;
    private boolean shifted, paused;
    /** Main thread: the autofocus after the closing calls was taken. */
    private boolean focuses;

    private GmpfZoom(Context app) { this.app = app; }

    /** The clients that one job of the HAL thread has. */
    private GmpfZoom with(GmpfClient g, Gmpf2Client g2) {
        this.g = g;
        this.g2 = g2;
        return this;
    }

    private GmpfCard<ZoomIo> vendor() { return new GmpfCard<>(this::with); }

    /** Main thread. */
    public static void open(Context c, Runnable back) {
        Context app = c.getApplicationContext();
        GmpfZoom z = new GmpfZoom(app);
        ZoomPanel.open(app, OverlayPanelHost.get(app), z.vendor(), z.kind(), back);
    }

    private ZoomKind kind() {
        return new ZoomKind() {
            @Override public Kind shift() { return Family.ZOOM_SHIFT ? Kind.DIGITAL : Kind.NONE; }

            @Override public Gear gear() { return Gear.RESETS; }

            @Override public int title() { return Family.zoomLens() ? R.string.lumen_optical_zoom : R.string.lumen_digital_zoom; }

            @Override public int text(Says says) { return says == Says.RESET ? R.string.zoom_reset_done : 0; }

            @Override public boolean menuWaits() { return true; }

            @Override public void back(Runnable menu) {
                if (focuses) Hal.runAfterAutofocus(menu, FOCUS_CARD_MS);
                else menu.run();
            }
        };
    }

    /** Steps for the network API, on the caller's thread, never the main one. */
    public static Result step(Context app, String dir, int steps) {
        if (!Hal.isReady()) return Result.notReady();
        Object run = new Object();
        if (!GeometryOwner.take(GeometryOwner.Tool.STEPS, run)) return Result.refused(LensPositions.SCREEN_OPEN, null);
        try {
            ZoomSteps zoom = new ZoomSteps(new GmpfZoom(app).vendor(), LensPulse.THREAD, line -> Log.i(TAG, line));
            Result r = zoom.run(LensSteps.ZOOM, dir, steps);
            return zoom.rule() == 0 ? r : Result.refused(app.getResources().getResourceEntryName(zoom.rule()), null);
        } finally {
            GeometryOwner.closed(run);
        }
    }

    /** App start: a session that a dead process left open is closed after every connection. */
    public static void install(Context c) {
        Context app = c.getApplicationContext();
        OwedStore.takeOver(app, "lumen_zoom", "session_open", OWED);
        Hal.addConnectedListener(() -> Hal.runDelayed((g, g2) -> {
            if (GeometryOwner.isOpen(GeometryOwner.Tool.ZOOM) || GeometryOwner.isOpen(GeometryOwner.Tool.STEPS) || !OwedStore.calls(app).owed(OWED)) return;
            Log.i(TAG, "connect: closing a session that was left open");
            new GmpfZoom(app).with(g, g2).close("connect", false);
        }, RECOVER_MS));
    }

    // ------------------------------------------------------------------ the session

    @Override public int refusal() { return KeystoneRule.refusal(g, g2); }

    @Override public boolean open(String who) throws Exception {
        if (!OwedStore.calls(app).owe(OWED)) return false;
        Log.i(TAG, "open: " + Family.zoomEnter(g, g2));
        return true;
    }

    @Override public boolean close(String who, boolean moved) {
        if (shifted) {
            shifted = false;
            try { Log.i(TAG, "158(0) after a shift -> " + g.regenerateBootLogo()); } catch (Exception e) { Log.w(TAG, "158: " + e); }
        }
        if (paused) {
            paused = false;
            GmpfCorners.resumeRealtime(app, g, "zoom shift");
        }
        boolean ok = Family.zoomClose(g, g2, TAG);
        if (ok) OwedStore.calls(app).paid(OWED);
        if (moved) Ui.main().post(() -> focuses = Hal.requestAutofocus(app) == Hal.REQ_OK);
        return ok;
    }

    @Override public boolean badReply(Throwable t) { return t instanceof ReplyException; }

    // ------------------------------------------------------------------ the size

    @Override public Size size(Size last) throws Exception {
        if (last != null) return read(last);
        int[] range = g.getZoomStepRange();
        if (!Family.zoomLens()) {
            dial = new ZoomScale(DIAL, 0, 0, 0, digitalSteps(range));
            Log.i(TAG, "97 " + Arrays.toString(range) + ", no lens that moves");
            if (dial.digital() == 0) throw new IllegalStateException("no digital steps, and no lens that moves");
            return read(new Size(dial, 0, -1, 0, 0));
        }
        int limit = g.getZoomLimitTotal();
        Log.i(TAG, "117 " + Arrays.toString(range) + ", limit positions " + limit);
        if (range[1] != 0 || range[2] < 1 || range[2] > DIAL.optical) throw new IllegalStateException("unexpected zoom range");
        dial = new ZoomScale(DIAL, range[2], Family.zoomHasLimit(g2) ? limit : 0, 0, digitalSteps(range));
        int ratio = 0, limitRatio = 0;
        try {   // what the stock writes on its dial (zoom.ini: 130 and 132 on the Z9X and the HB)
            ratio = ZoomDial.ratio(g.getZoomEndRatio(), MOST_RATIO);
            limitRatio = dial.limit() > 0 ? ZoomDial.ratio(g.getZoomLimitRatio(), MOST_RATIO) : ratio;
        } catch (Exception e) {
            ratio = 0;                                                       // a scale without labels
            Log.w(TAG, "ratios: " + e);
        }
        if (dial.digital() > 0) {   // a digital step away from the end of the lens (the stock never makes one) goes back to 0
            int[] z = g.getZoomStep();
            // a lens that does not reach its last step has the digital ones behind the one before
            if (Family.ZOOM_END_SHRINK && z[2] != 0 && z[1] == dial.max() - 1) dial.refusedAtEnd(dial.opticalLast() - 1, 1);
            if (z[2] != 0 && z[1] != dial.max()) Log.w(TAG, "digital " + z[2] + " at " + z[1] + ": walked back to " + g.digitalZoomHome(z[2]));
        }
        return read(new Size(dial, 0, 0, ratio, limitRatio));
    }

    /** The digital steps of the dial, from the range {ret, optical first and last, digital first and last}. */
    private static int digitalSteps(int[] range) {
        if (!Family.zoomDigital()) return 0;
        if (range.length < 5 || range[3] != 0 || range[4] < 1 || range[4] > DIAL.digital) {
            Log.w(TAG, "no digital steps: their range is not plausible");
            return 0;
        }
        return range[4];
    }

    /** 116, then the limit position: both fresh, as the clients ask for it. */
    private Size read(Size on) throws Exception {
        int[] z = g.getZoomStep();
        int limit = on.dial.limit() > 0 ? Family.zoomLimitStep(g, g2) : 0, digital = on.dial.digital() > 0 ? z[2] : 0;
        boolean lens = Family.zoomLens();                                           // without a motor the vendor's number for it says nothing
        int at = on.dial.progress(lens ? z[1] : 0, limit, digital);
        if (at < 0) throw new IllegalStateException("lens " + z[1] + ", limit " + limit + ", digital " + digital + " is no place of the dial");
        return on.at(at, lens ? z[1] : -1);
    }

    @Override public Press press(Size last, int dir) throws Exception {
        Size now = read(last);
        ZoomScale.Step to = now.dial.move(now.at, dir);
        if (to == null) return new Press(Answer.END, now);
        long t = SystemClock.uptimeMillis();
        int r = to.part == ZoomScale.Part.LIMIT ? Family.zoomLimitMove(g, g2, to.value)
                : to.part == ZoomScale.Part.DIGITAL ? g.setDigitalZoomStep(to.value) : g.setOpticalZoomStep(to.value);
        Size is = read(now);
        Log.i(TAG, to + " -> " + r + " in " + (SystemClock.uptimeMillis() - t) + " ms, place " + now.at + " -> " + is.at);
        if (Family.ZOOM_JUMP_STOP && Math.abs(is.at - now.at) > 1) return new Press(Answer.LOST, is);
        if (r == 0) return new Press(Answer.MOVED, is);
        if (Family.ZOOM_END_SHRINK && is.at == now.at && now.dial.refusedAtEnd(now.at, dir)) {
            Size end = read(is);
            return end.dial.move(end.at, dir) == null ? new Press(Answer.END, end) : press(end, dir);    // the lens ends here, the digital steps go on
        }
        return new Press(Answer.REFUSED, is);
    }

    @Override public int lens() {
        if (!Family.zoomLens()) return -1;                                          // nothing that the focus depends on
        try {
            int step = g.getZoomStep()[1];
            return step >= 0 && step <= dial.max() ? step : -1;
        } catch (Exception e) {
            Log.w(TAG, "116: " + e);
            return -1;
        }
    }

    @Override public long reset() throws Exception {
        int digital = dial.digital() > 0 ? g.getZoomStep()[2] : 0;
        if (digital > 0) Log.i(TAG, "digital " + digital + " -> " + g.digitalZoomHome(digital));
        if (Family.zoomLens()) Log.i(TAG, "lens home -> " + g.zoomHome());
        return -1;
    }

    // ------------------------------------------------------------------ the place

    @Override public ShiftIo shift() { return Family.ZOOM_SHIFT ? this : null; }

    /** The way is asked for first: it is free when the check answers 0. */
    @Override public Place press(Way way, boolean repeat) throws Exception {
        if (!paused && !shifted) paused = GmpfCorners.pauseRealtime(app, g, "zoom shift");
        ShiftDir dir = ShiftDir.valueOf(way.name());
        int check = g.shiftPicture(dir, true), r = check == 0 ? g.shiftPicture(dir, false) : check;
        Log.i(TAG, "141(" + dir + ") check " + check + " -> " + r);
        if (check == 0 && r != AT_EDGE) shifted = true;
        return check == 0 ? look() : look().says(Says.EDGE);
    }

    @Override public Place look() {
        Corners is = null;
        try {
            is = g.getKeystonePoints();
        } catch (Exception e) {
            Log.w(TAG, "186: " + e);
        }
        Place at = Place.of(Corners.spot(is, g.shiftChecks()));
        Log.i(TAG, "picture: " + is + ", ways " + at.picture.ways());
        return at;
    }
}
