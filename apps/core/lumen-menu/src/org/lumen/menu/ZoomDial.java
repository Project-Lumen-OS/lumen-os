// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.ArrayList;
import java.util.List;

/**
 * The zoom dial of the stock zoom and shift screen (newsettings CompositeDialView in ZoomMoveView, 640 x 640 design px
 * in the middle of the screen) as numbers for the shared
 * ZoomDialView: a white ring, a red needle at 12 o'clock, and a scale that turns under the needle as the picture gets
 * smaller. Stock geometry (CompositeDialView.setParams / getTarget / resetFgDial):
 *   the limit positions take (limit ratio - end ratio) / 0.05 x 12 degrees, the lens steps (end ratio - 1.0) / 0.05 x 12
 *   (the Z9X and HB zoom.ini: 1.32 and 1.30, so 4.8 and 72 degrees, 6 a lens step), each digital step 2 degrees;
 *   fine ticks every 1.2 degrees on the lossless part, a long one at every 0.05x of the lens part labelled with its
 *   ratio (\"1.3x\" at the lens start down to \"1.0x\" at the lens end), one short tick per digital step and no label
 *   (the digital part is the scale past 1.0x), then the rest of the circle grey, a tick a degree, every tenth long.
 * The scale is bright (#E5FFFFFF, color_7), the rest grey (#80FFFFFF, color_79), the lower half fades out (the stock
 * mask), and the turn eases a tenth of the way per frame (the stock animator). Without the vendor's ratios (a failed
 * read) every lossless position gets 6 degrees with a long tick and the scale has no labels. A lens whose end ratio is no
 * mark itself (the X50 Ultra starts at 2.07x) has its long ticks and labels at the marks after it, and a scale that would
 * be longer than the circle is drawn closer. Pure Java.
 */
public final class ZoomDial {
    /** The dial square and its parts in design px (CompositeDialView): ring 4 px, needle 4 x 25, ticks 12 / 18 long. */
    public static final float DESIGN = 640f, RING_W = 4f, RING_INSET = 2f, NEEDLE_W = 4f, NEEDLE_L = 25f;
    /** Ticks start 6 px in; the labels' baseline 48 px further in, 20 px text, tops towards the ring. */
    public static final float TICK_FROM = 6f, TICK_SHORT = 12f, TICK_LONG = 18f, TICK_W = 2f, LABEL_IN = 48f, LABEL_SIZE = 20f;
    public static final int RING = 0xFFFFFFFF, NEEDLE = 0xFFFF0000, SCALE = 0xE5FFFFFF, REST = 0x80FFFFFF;
    /** Degrees per 0.05x of ratio, between fine ticks, per digital step, between grey ticks; the fallback lens step. */
    public static final float RATIO_DEG = 12f, FINE_DEG = 1.2f, DIGITAL_DEG = 2f, REST_DEG = 1f, STEP_DEG = 6f;
    /** Kinds of {@link #ticks}: a fine tick, a long one (a 0.05x mark), a digital step, a grey one, a long grey one. */
    public static final int FINE = 0, MAJOR = 1, DIGITAL = 2, GREY = 3, GREY_LONG = 4;
    /** The ratio (x100) at the lens end: the stock scale starts at 1.0x; a label every 0.05x. */
    public static final int RATIO_START = 100, RATIO_STEP = 5;
    /** The stock animator stops when the gap is below this many degrees. */
    static final float SNAP = 0.0002f;

    /** The longest scale, so that a piece of the grey rest stays between its two ends. */
    static final float LONGEST = 340f;

    private final int limit, opticalLast, last, endRatio;
    private final float limitDeg, lensDeg, closer;

    /**
     * @param limit the limit positions before the lens (stock zeroStep; 0 = none),
     * @param opticalLast the last lossless position (limit positions + lens steps; 0 = the biggest picture),
     * @param last the last position (opticalLast + digital steps),
     * @param endRatio the zoom ratio x100 at the lens start ({@link #ratio} of the vendor's zoomControl(11, 10)),
     *     0 = unknown,
     * @param limitRatio the ratio x100 at the first limit position ({@link #ratio} of zoomControl(13, 10)).
     */
    public ZoomDial(int limit, int opticalLast, int last, int endRatio, int limitRatio) {
        if (limit < 0 || opticalLast < limit || last < opticalLast) {
            throw new IllegalArgumentException(limit + ", " + opticalLast + ".." + last);
        }
        this.limit = limit;
        this.opticalLast = opticalLast;
        this.last = last;
        boolean known = endRatio > RATIO_START && opticalLast > limit;
        this.endRatio = known ? endRatio : 0;
        lensDeg = known ? (endRatio - RATIO_START) * RATIO_DEG / RATIO_STEP / (opticalLast - limit) : STEP_DEG;
        limitDeg = !known ? STEP_DEG : limit == 0 ? 0f : Math.max(0, limitRatio - endRatio) * RATIO_DEG / RATIO_STEP / limit;
        closer = Math.min(1f, LONGEST / Math.max(1f, stock(last)));
    }

    /** A dial without the vendor's ratios: 6 degrees a lossless position, no labels. */
    public ZoomDial(int opticalLast, int last) {
        this(0, opticalLast, last, 0, 0);
    }

    /** A ratio read as the stock dial takes it (ZoomStateView.getEndRation): up to 1.0x means 1.25x, at most {@code most}. */
    public static int ratio(int raw, int most) {
        if (raw <= RATIO_START) return 125;
        return Math.min(raw, most);
    }

    /** The text of a ratio label as stock writes it (Float.toString + \"x\"): 1.0x, 1.05x, 1.3x; never locale digits. */
    public static String label(int ratio100) {
        int cents = ratio100 % 100;
        String frac = cents % 10 == 0 ? String.valueOf(cents / 10) : (cents < 10 ? "0" : "") + cents;
        return ratio100 / 100 + "." + frac + "x";
    }

    public int last() { return last; }

    public int opticalLast() { return opticalLast; }

    /** The ratio x100 at the lens start, 0 when unknown (no labels). */
    public int endRatio() { return endRatio; }

    /** True when the position is in the digital tail. */
    public boolean digital(int progress) { return progress > opticalLast; }

    /** Degrees of a position from position 0 along the scale (clamped to the scale), stock getTarget. */
    public float angle(int progress) { return stock(progress) * closer; }

    private float stock(int progress) {
        int p = Math.max(0, Math.min(progress, last));
        if (p <= limit) return p * limitDeg;
        if (p <= opticalLast) return limit * limitDeg + (p - limit) * lensDeg;
        return limit * limitDeg + (opticalLast - limit) * lensDeg + (p - opticalLast) * DIGITAL_DEG;
    }

    /** The whole scale in degrees (position 0 .. the last one). */
    public float span() { return angle(last); }

    /** The ratio labels x100 along the lens part, every 0.05x from the end ratio down to 1.0x; none unknown. */
    public int[] labels() {
        if (endRatio == 0) return new int[0];
        int n = (endRatio - RATIO_START) / RATIO_STEP + 1;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = endRatio - endRatio % RATIO_STEP - i * RATIO_STEP;
        return out;
    }

    /** Where a ratio label stands, degrees from position 0 (the lens start is the end ratio). */
    public float labelAngle(int ratio100) {
        return (stock(limit) + (endRatio - ratio100) * RATIO_DEG / RATIO_STEP) * closer;
    }

    /**
     * Every tick of the dial, {degrees from position 0, kind}: FINE ticks every 1.2 degrees over the limit part and
     * the lens part, MAJOR on every 0.05x mark of the lens part and its end (without the ratios: on every lossless
     * position), a DIGITAL tick on every digital step, then GREY ticks a degree apart (every tenth GREY_LONG) round the
     * circle back to (but not onto) position 0.
     */
    public float[][] ticks() {
        List<float[]> out = new ArrayList<>();
        float lensFrom = endRatio != 0 ? stock(limit) : 0f, lensTo = stock(opticalLast);
        for (int i = 0, k = Math.round(lensFrom / FINE_DEG); i < k; i++) out.add(new float[] {i * FINE_DEG * closer, FINE});
        int n = Math.round((lensTo - lensFrom) / FINE_DEG), per = Math.round((endRatio != 0 ? RATIO_DEG : STEP_DEG) / FINE_DEG);
        int mark = endRatio % RATIO_STEP * per / RATIO_STEP;             // the first mark after the lens start
        for (int i = 0; i <= n; i++) {
            out.add(new float[] {Math.min(lensFrom + i * FINE_DEG, lensTo) * closer, i % per == mark || i == n ? MAJOR : FINE});
        }
        for (int d = 1; d <= last - opticalLast; d++) out.add(new float[] {angle(opticalLast + d), DIGITAL});
        float end = span();
        for (int i = 0; end + (i + 1) * REST_DEG < 360f - REST_DEG / 2; i++) {
            out.add(new float[] {end + (i + 1) * REST_DEG, i % 10 == 0 ? GREY_LONG : GREY});
        }
        return out.toArray(new float[0][]);
    }

    /** True for the bright scale ticks (the lossless and the digital part), false for the grey rest of the circle. */
    public static boolean onScale(float[] tick) {
        return tick[1] != GREY && tick[1] != GREY_LONG;
    }

    /** True for the long ticks (the 0.05x marks and every tenth grey one). */
    public static boolean longTick(float[] tick) {
        return tick[1] == MAJOR || tick[1] == GREY_LONG;
    }

    /** Where a tick of the scale stands on screen when the dial shows {@code at} degrees under the needle: degrees
     *  clockwise from 12 o'clock, -180 .. 180. */
    public static float screen(float deg, float at) {
        float a = (deg - at) % 360f;
        if (a > 180f) a -= 360f;
        if (a <= -180f) a += 360f;
        return a;
    }

    /** Opacity of a tick at a screen angle: whole on the upper half, fading to none at 6 o'clock (the stock mask). */
    public static float fade(float screenDeg) {
        return 1f + Math.min(0f, (float) Math.cos(Math.toRadians(screenDeg)));
    }

    /** One frame of the stock turn: a tenth of the gap, onto the target when within SNAP or past it. */
    public static float ease(float now, float target) {
        float gap = target - now;
        if (Math.abs(gap) < SNAP) return target;
        float next = now + gap * 0.1f;
        if ((gap > 0 && next > target) || (gap < 0 && next < target)) return target;
        return next;
    }
}
