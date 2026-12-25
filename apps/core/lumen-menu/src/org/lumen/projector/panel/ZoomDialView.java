// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import org.lumen.menu.ZoomDial;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Ui;

/**
 * The zoom dial of the zoom and shift screen, drawn as the stock CompositeDialView (numbers in org.lumen.menu.ZoomDial):
 * the white ring fading out at the bottom, the red needle at 12 o'clock, the bright scale turning under it with the
 * stock easing as the picture gets smaller (fine ticks and the zoom ratios along the lossless part, a tick per step
 * along the digital part), the rest of the circle grey. Our own drawing, no stock asset. Kept left to right in every
 * language, as stock: it turns with the remote's LEFT / RIGHT, and the ratios are numbers (\"1.3x\") in every language.
 */
public final class ZoomDialView extends View {
    /** The ring is drawn in arcs of this many degrees, each a little longer than its step, so it can fade out. */
    static final float RING_ARC = 5f, RING_OVERLAP = 0.2f;
    /** The ratio labels: the stock 20 px, in the Lumen face. */
    static final TextStyle LABEL = org.lumen.ui.theme.Theme.Text.LABEL_ZOOM_DIAL;
    private ZoomDial dial = new ZoomDial(0, 0);
    private float[][] ticks = dial.ticks();
    private int[] labels = dial.labels();
    private float at, target;
    private boolean running;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Runnable frame = new Runnable() {
        @Override public void run() {
            at = ZoomDial.ease(at, target);
            invalidate();
            if (at != target) postOnAnimation(this); else running = false;
        }
    };

    public ZoomDialView(Context c) {
        super(c);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Ui.font(c, LABEL));
    }

    /** The scale (positions and the vendor's ratios, ZoomDial); the same scale again is kept. */
    public void setScale(int limit, int opticalLast, int last, int endRatio, int limitRatio) {
        ZoomDial d = new ZoomDial(limit, opticalLast, last, endRatio, limitRatio);
        if (d.last() == dial.last() && d.opticalLast() == dial.opticalLast() && d.endRatio() == dial.endRatio()
                && d.span() == dial.span()) return;
        dial = d;
        ticks = d.ticks();
        labels = d.labels();
        invalidate();
    }

    /** Turns the dial to a position: eased as stock, or at once (the first read when the screen opens). */
    public void show(int progress, boolean animate) {
        target = dial.angle(progress);
        if (!animate) {
            at = target;
            invalidate();
            return;
        }
        if (!running) {
            running = true;
            postOnAnimation(frame);
        }
    }

    /** The angle the dial stands at now (degrees from position 0), for the screen tests. */
    public float shownAngle() { return at; }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(frame);
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int side = PanelTheme.px(getContext(), ZoomDial.DESIGN);
        setMeasuredDimension(side, side);
    }

    @Override
    protected void onDraw(Canvas c) {
        float side = Math.min(getWidth(), getHeight());
        if (side <= 0) return;
        float s = side / ZoomDial.DESIGN, cx = getWidth() / 2f, cy = getHeight() / 2f;
        float half = ZoomDial.DESIGN / 2f;
        // the ring, in short arcs so it fades out towards the bottom (the stock mask)
        float rr = (half - ZoomDial.RING_INSET) * s;
        oval.set(cx - rr, cy - rr, cx + rr, cy + rr);
        line.setStrokeWidth(ZoomDial.RING_W * s);
        line.setStrokeCap(Paint.Cap.BUTT);
        for (int i = 0; i < 360 / RING_ARC; i++) {
            float a0 = -180f + i * RING_ARC;
            line.setColor(alpha(ZoomDial.RING, ZoomDial.fade(a0 + RING_ARC / 2)));
            c.drawArc(oval, a0 - 90f, RING_ARC + RING_OVERLAP, false, line);
        }
        // the ticks: the scale bright, the rest of the circle grey, faded at the bottom
        float r0 = (half - ZoomDial.TICK_FROM) * s;
        line.setStrokeWidth(Math.max(1f, ZoomDial.TICK_W * s));
        for (float[] t : ticks) {
            float a = ZoomDial.screen(t[0], at), f = ZoomDial.fade(a);
            if (f < 0.02f) continue;
            float len = (ZoomDial.longTick(t) ? ZoomDial.TICK_LONG : ZoomDial.TICK_SHORT) * s;
            line.setColor(alpha(ZoomDial.onScale(t) ? ZoomDial.SCALE : ZoomDial.REST, f));
            double rad = Math.toRadians(a);
            float sin = (float) Math.sin(rad), cos = (float) Math.cos(rad);
            c.drawLine(cx + r0 * sin, cy - r0 * cos, cx + (r0 - len) * sin, cy - (r0 - len) * cos, line);
        }
        // the zoom ratios along the lossless part, tops towards the ring (stock: rotated -90 at the tick, 48 px in)
        text.setTextSize(ZoomDial.LABEL_SIZE * s);
        float rb = (half - ZoomDial.TICK_FROM - ZoomDial.LABEL_IN) * s;
        for (int r : labels) {
            float a = ZoomDial.screen(dial.labelAngle(r), at), f = ZoomDial.fade(a);
            if (f < 0.02f) continue;
            text.setColor(alpha(ZoomDial.SCALE, f));
            c.save();
            c.rotate(a, cx, cy);
            c.drawText(ZoomDial.label(r), cx, cy - rb, text);
            c.restore();
        }
        // the needle at 12 o'clock
        line.setColor(ZoomDial.NEEDLE);
        line.setStrokeWidth(ZoomDial.NEEDLE_W * s);
        float top = cy - (half - ZoomDial.TICK_FROM) * s;
        c.drawLine(cx, top, cx, top + ZoomDial.NEEDLE_L * s, line);
    }

    private static int alpha(int colour, float f) {
        int a = Math.round(((colour >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, f)));
        return (a << 24) | (colour & 0x00FFFFFF);
    }
}
