// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.util.Arrays;

/**
 * The zoom page of the stock X50 zoom and lens shift screen (plain Java, host-tested, one thread: the screen's
 * worker). Stock: settings tree projection_screen > zoom_and_optical_shift -> CoreFactory.openZoomAndDisplacementWind
 * (feature support_tiltshift_type 2 and support_zoom_and_displacement_type 2 on the X50) -> openZoomAndOpticalShift ->
 * ZoomMoveWind.showZoomAndOpticalShift -> ZoomMoveView.configZoomAndOpticalShift, whose zoom page is
 * newsettings com/xgimi/keystone/view/zoommove/zoom/ZoomStateView (non-professional, not digital only, zoom code 0).
 *
 * The stock dial (ZoomStateView.initZoom, getParams, setZoom): limit steps L = zoomControl(12, 10), optical steps
 * O = getZoomStepRange().zoomOutOpticalMaxNum, digital steps D = |zoomInDigtalMinNum - zoomOutDigtalMaxNum|; positions
 * 0..L+O+D. In the optical part the position is opt + L, except at optical 0 inside the limit zone (190 reads -1..-L),
 * where it is L - |limit|; in the digital part (|digMin - dig| + opt > O) it is |digMin - dig| + L + O. LEFT (the
 * position + 1, stock "smaller") and RIGHT (- 1, "bigger"), each key DOWN at most every 220 ms (stock fastClickTime):
 *   LEFT:  position < L -> SetOpticalZoomLimitStep(limit + 1) (189, ZoomUtils.setOpticalZoomLimitStep(21));
 *          optical below O -> setOpticalZoomStep(opt + 1) (95, KeyStoneManager.zoomControl(0, 10), after a 98 read);
 *          from O on -> setDigitalZoomStep(dig + 1) (96, setScreenResolutions(4)).
 *   RIGHT: position > L + O -> setDigitalZoomStep(dig - 1) (setScreenResolutions(0)); L != 0 and position <= L ->
 *          SetOpticalZoomLimitStep(limit - 1); else setOpticalZoomStep(opt - 1) (zoomControl(1, 10)).
 * Session: zoomStart(0) when the page opens (93; when one is open already, zoomFinish(0) first, stock initZoom(true)),
 * setKstPrepare(true, 2) at the first key (185, MiddleWareApi.notifyKeystone), setKstPrepare(false, 2) when the page
 * hides or closes after a key; at close, when the optical position changed and getShiftProfessionalMode() is not 1,
 * autoFocus(47) (ProjectorFocusManager 3, support_af_calibration true, zoom_direct_trigger_af default true), then
 * zoomFinish(0). Reads for the ratio text: zoomControl(18, 1) start ratio, (11, 10) end ratio, stock rounding.
 *
 * Lumen differences, all of them refusals: at the two ends nothing is sent (stock sends the next step anyway and shows
 * "adjusted to the maximum / minimum"); at optical O stock first sends 95(O + 1), which the vendor refuses with -1, and
 * then 96; Lumen sends 96 directly. Every step is bounded by the last reads (97 range, 63(12, 10) limit count, 190 /
 * 98 positions) and Gmpf's argument ranges; an inconsistent read sends nothing (UNKNOWN).
 */
final class Zoom {
    /** Stock ZoomStateView.dispatchKeyEvent: a LEFT / RIGHT within 220 ms of the last one is dropped. */
    static final long DEBOUNCE_MS = 220;
    /**
     * Sanity bounds of the reads (the Gmpf argument ranges of 95 / 96 / 189 are the same, ProjectorTest holds them
     * equal). The optical count is the vendor's: libxgimi Msrv_Zooming_Control::ZoomStart divides the factory-calibrated
     * motor travel into getZoomMaxManualStep(10) positions, so it differs per unit. The X50 Ultra reads 97 = optical
     * 0..94, digital 0..40 and 63(12, 10) = 1 (live 2026-11-14). The earlier optical bound 64 had no stock source and
     * kept the zoom page shut on that unit. 200 = the digital bound.
     */
    static final int MAX_OPTICAL = 200, MAX_DIGITAL = 200, MAX_LIMIT = 16;

    private final Hal h;
    private boolean session, prepared;
    /** The reads: limit steps L, optical max O, digital min / max, positions; valid only when ready. */
    private boolean ready;
    private String problem = "not read";
    private int limitSteps, optMax, digMin, digMax, opt, dig, limit;
    /**
     * The optical step when this screen opened (stock ZoomStateView.isOpticalCurStep, taken once per window in
     * onAttachedToWindow); -1 = not read yet. A reopen within the screen (MENU reset, the page switch) keeps it, the
     * screen's close forgets it: LensActivity keeps one Zoom for the process, and a kept value made every later screen
     * start an autofocus once any screen had moved the lens (a tester's X50, beta32).
     */
    private int entryOpt = -1;
    private float startRatio = 1f, endRatio = 1.25f;

    Zoom(Hal h) {
        this.h = h;
    }

    boolean session() {
        return session;
    }

    boolean prepared() {
        return prepared;
    }

    /** The page opens (or reopens after a reset): stock initZoom: zoomFinish(0) first if a session is open, zoomStart(0). */
    void open() throws Exception {
        if (session) {
            session = false;
            h.zoomFinish();
        }
        h.zoomStart();
        session = true;
        read();
        if (entryOpt < 0 && ready) entryOpt = opt;
    }

    /** All reads of initZoom; ready only when every value is inside its bounds, else {@link #problem} names the read. */
    void read() throws Exception {
        ready = false;
        problem = "reads failed";
        int[] r = h.zoomRange();
        int[] s = h.zoomStep();
        int l = h.zoomQuery(Hal.ZOOM_Q_LIMIT_STEPS);
        int lim = 0;
        if (l > 0 && l <= MAX_LIMIT) {
            int[] ls = h.zoomLimitStep();
            lim = ls[1];
        }
        endRatio = ratio(h.zoomQuery(Hal.ZOOM_Q_END), true);
        startRatio = ratio(h.zoomQuery(Hal.ZOOM_Q_START), false);
        if (r == null || s == null || r.length < 5 || s.length < 3) { problem = "97 or 98 gave no answer"; return; }
        int oMax = r[2], dMin = r[3], dMax = r[4];
        if (oMax < 0 || oMax > MAX_OPTICAL || Math.abs(dMin) > MAX_DIGITAL || Math.abs(dMax) > MAX_DIGITAL) {
            problem = "97 range " + Arrays.toString(r);
            return;
        }
        if (l < 0 || l > MAX_LIMIT) l = 0;                       // stock: no limit zone unless 63(12,10) gives a count
        if (lim > 0 || lim < -l) { problem = "190 limit " + lim + " of " + l; return; }
        if (s[1] < 0 || s[1] > oMax || s[2] < Math.min(dMin, dMax) || s[2] > Math.max(dMin, dMax)) {
            problem = "98 step " + Arrays.toString(s) + " outside 97 range " + Arrays.toString(r);
            return;
        }
        problem = null;
        limitSteps = l;
        optMax = oMax;
        digMin = dMin;
        digMax = dMax;
        opt = s[1];
        dig = s[2];
        limit = lim;
        ready = true;
    }

    /** Stock getEndRation (<= 100 -> 125, > 400 -> 400) and getStartRation (<= 0 -> 1.0), value / 100, two decimals. */
    static float ratio(int v, boolean end) {
        if (end) {
            if (v <= 100) v = 125;
            if (v > 400) v = 400;
            return Math.round(v / 100f * 100f) / 100f;
        }
        if (v <= 0) return 1f;
        return Math.round(v / 100f * 100f) / 100f;
    }

    boolean ready() {
        return ready;
    }

    /** Why the last reads left the page not ready (for the log), null when ready. */
    String problem() {
        return problem;
    }

    float startRatio() {
        return startRatio;
    }

    float endRatio() {
        return endRatio;
    }

    /** The number of dial positions minus one (stock CompositeDialView max). */
    int max() {
        return limitSteps + optMax + Math.abs(digMin - digMax);
    }

    /** The dial position of the last reads (stock currentIndex), -1 when not ready. */
    int position() {
        if (!ready) return -1;
        int dIdx = Math.abs(digMin - dig);
        if (dIdx + opt <= optMax) {
            boolean inLimit = opt == 0 && limit != 0 && limitSteps >= Math.abs(limit);
            return inLimit ? limitSteps - Math.abs(limit) : opt + limitSteps;
        }
        return dIdx + limitSteps + optMax;
    }

    /**
     * One key DOWN after the debounce, LEFT = +1 (the position grows: smaller picture) or RIGHT = -1 (bigger): fresh
     * reads, the stock call of that position, the reads again. setKstPrepare(true, 2) goes first at the page's first key.
     */
    ZoomResult step(int dir) throws Exception {
        if (dir != 1 && dir != -1) throw new IllegalArgumentException("zoom direction " + dir);
        if (!session) return ZoomResult.UNKNOWN;
        firstKey();
        read();
        if (!ready) return ZoomResult.UNKNOWN;
        int p = position(), max = max();
        int r;
        if (dir > 0) {
            if (p >= max) return ZoomResult.AT_MIN;
            if (limitSteps != 0 && p < limitSteps) {
                int next = limit + 1;
                if (next > 0) return ZoomResult.UNKNOWN;
                r = h.zoomLimit(next);
            } else if (p < limitSteps + optMax) {
                r = h.zoomOptical(opt + 1);
            } else {
                int next = dig + 1;
                if (next > Math.max(digMin, digMax)) return ZoomResult.UNKNOWN;   // a digital range the dial cannot place
                r = h.zoomDigital(next);
            }
        } else {
            if (p <= 0) return ZoomResult.AT_MAX;
            if (p > limitSteps + optMax) {
                int next = dig - 1;
                if (next < Math.min(digMin, digMax)) return ZoomResult.UNKNOWN;
                r = h.zoomDigital(next);
            } else if (limitSteps != 0 && p <= limitSteps) {
                int next = limit - 1;
                if (next < -limitSteps) return ZoomResult.AT_MAX;
                r = h.zoomLimit(next);
            } else {
                if (opt <= 0) return ZoomResult.UNKNOWN;
                r = h.zoomOptical(opt - 1);
            }
        }
        read();
        return r < 0 ? ZoomResult.REFUSED : ZoomResult.MOVED;
    }

    /** Any key DOWN of the page but OK / BACK (stock isFirst): setKstPrepare(true, 2) once. */
    void firstKey() throws Exception {
        if (!session || prepared) return;
        prepared = true;
        GeometryOwed.owe(GeometryOwed.prepare(Hal.PREPARE_ZOOM));
        h.kstPrepare(true, Hal.PREPARE_ZOOM);
    }

    /** The page hides (OK to the shift page): stock onZoomPageHide, setKstPrepare(false, 2) after a key. */
    void hide() throws Exception {
        if (!prepared) return;
        prepared = false;
        h.kstPrepare(false, Hal.PREPARE_ZOOM);
        GeometryOwed.paid(GeometryOwed.prepare(Hal.PREPARE_ZOOM));
    }

    /**
     * The screen closes: stock ZoomStateView.release: autoFocus(47) when the optical position changed since this screen
     * opened and getShiftProfessionalMode() is not 1, zoomFinish(0), then setKstPrepare(false, 2) after a key. Each
     * step runs even when an earlier one failed; the first failure is thrown at the end. The entry position is
     * forgotten here, so the next screen compares with its own.
     */
    void close() throws Exception {
        Exception first = null;
        if (session) {
            try {
                int[] s = h.zoomStep();
                if (entryOpt >= 0 && s != null && s.length >= 3 && s[1] != entryOpt && h.shiftProMode() != 1) {
                    h.zoomAutoFocus();
                }
            } catch (Exception e) {
                first = e;
            }
            entryOpt = -1;                                   // the next screen reads its own entry position
            session = false;
            try {
                h.zoomFinish();
            } catch (Exception e) {
                if (first == null) first = e;
            }
        }
        try {
            hide();
        } catch (Exception e) {
            if (first == null) first = e;
        }
        if (first != null) throw first;
    }
}
