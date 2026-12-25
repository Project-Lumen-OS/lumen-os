// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import org.lumen.menu.LensSpot;
import org.lumen.menu.PictureSpot;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The range picture of the shift pages, drawn as the stock newsettings DisplacementCell (its 460 design px scene,
 * centred in a 520 px square so the arrows sit outside the travel). Two kinds, one look:
 *
 * LENS ({@link #show(LensSpot)}, the X50 lens shift): the axes with their ticks (horizontal every 18 px, the reachable
 * 72 px bright, the rest at 30 %; vertical every 8 px, the reachable 96 px bright), the picture as a 290 x 166 frame
 * moved by the vendor's position (LensSpot: x * 72, y * 96) and the four arrows of FourTowardsCell, an arrow at the end
 * of its travel spent (stock tint color_grey_alpha_5). Lumen adds a faint dashed outline of the whole travel, so the
 * end is visible before the frame reaches it (tester 2026-11-14: no shift boundaries shown). The frame is white while the
 * vendor says that the lens moves and blue when it stands; without a position there is no frame at all.
 *
 * PICTURE ({@link #show(PictureSpot)}, the digital zoom and shift of the gmpf families): the stock round grid
 * (displacement_view_bg: a 460 px disc with a fine grid and its cross), the projector's panel as a 16:9 outline (all its
 * pixels: the room the picture can move in) and the picture inside it where the vendor's corners put it, animated from
 * where it was. The frame is the Lumen blue in the lossless part and white in the digital one (stock: yellow and white,
 * displacement_view_rectangle_focus / _digital). Our own drawing, no stock asset.
 */
public final class ShiftRangeView extends View {
    static final float SIZE = 520, REACH_X = 72, REACH_Y = 96, PIC_W = 290, PIC_H = 166;
    static final int AXIS = Theme.Color.WHITE_ART_SHIFT_AXIS, TICK = Theme.Color.WHITE, TICK_DIM = Theme.Color.WHITE_ART_SHIFT_TICK_DIM, OUTLINE = Theme.Color.WHITE_ART_SHIFT_OUTLINE,
            MOVING_EDGE = Theme.Color.WHITE,
            ARROW = Theme.Color.WHITE_ART_SHIFT_ARROW, ARROW_SPENT = Theme.Color.WHITE_ART_SHIFT_ARROW_SPENT, PIC_FILL = Palette.alpha(Theme.Color.LUMEN_BLUE, Theme.Alpha.ART_SHIFT_PIC_FILL);
    /** PICTURE: the disc (r 230 = the stock 460 scene), its grid every 23 px, the 384 x 216 panel in it. */
    static final float DISC_R = 230, GRID = 23, PANEL_W = 384, PANEL_H = 216, CROSS = 22; // theme: stock scene geometry
    static final int DISC = Theme.Color.WHITE_ART_SHIFT_DISC, GRID_LINE = Theme.Color.WHITE_ART_SHIFT_DISC,
            DISC_EDGE = Theme.Color.WHITE_ART_SHIFT_DISC_EDGE, PANEL_FILL = Theme.Color.WHITE_ART_SHIFT_PANEL_FILL,
            PANEL_EDGE = Theme.Color.WHITE_ART_SHIFT_PANEL_EDGE, DIGITAL_FILL = Theme.Color.WHITE_ART_SHIFT_DIGITAL_FILL,
            DIGITAL_EDGE = Theme.Color.WHITE;
    /** PICTURE: the frame glides to a new read in this time. */
    static final long GLIDE_MS = 220;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private LensSpot at = LensSpot.UNKNOWN;
    private PictureSpot spot;
    private float[] from, to;
    private long glideAt;
    private boolean digital, ownArrows = true;
    private float side = 300;

    public ShiftRangeView(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
    }

    /** LENS: what the vendor answered now; redraws. */
    public void show(LensSpot now) {
        at = now == null ? LensSpot.UNKNOWN : now;
        spot = null;
        invalidate();
    }

    /** PICTURE: the picture's corners read back now; the frame glides there from where it is drawn. */
    public void show(PictureSpot now) {
        PictureSpot n = now == null ? PictureSpot.UNKNOWN : now;
        float[] target = quad(n);
        from = to == null ? target : current();
        to = target;
        glideAt = SystemClock.uptimeMillis();
        spot = n;
        invalidate();
    }

    /** PICTURE: the frame's colour, blue in the lossless part, white in the digital one. */
    public void digital(boolean on) {
        digital = on;
        invalidate();
    }

    /** Whether the pad draws its own four arrows (off where the screen shows them at its edges, as stock). */
    public void ownArrows(boolean on) {
        ownArrows = on;
        invalidate();
    }

    /** The square's side in design px (default 300; the stock 460 scene is 520). */
    public void side(float design) {
        side = design;
        requestLayout();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int px = Math.round(Ui.pxf(getContext(), side));
        setMeasuredDimension(px, px);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (spot != null) {
            drawPicture(c);
            return;
        }
        float s = Math.min(getWidth(), getHeight()) / SIZE, m = SIZE / 2 * s;
        line.setPathEffect(null);
        line.setStrokeWidth(Math.max(1f, s * 2));
        line.setColor(AXIS);
        c.drawLine(m - 126 * s, m, m + 126 * s, m, line);
        c.drawLine(m, m - 160 * s, m, m + 160 * s, line);
        for (int i = 1; i <= 7; i++) {                           // stock drawCoordinateX: 18 px, 72 / 18 = 4 bright
            fill.setColor(i <= 4 ? TICK : TICK_DIM);
            c.drawRect(m + (18 * i - 1) * s, m - 11 * s, m + (18 * i + 1) * s, m, fill);
            c.drawRect(m - (18 * i + 1) * s, m - 11 * s, m - (18 * i - 1) * s, m, fill);
        }
        for (int i = 1; i <= 20; i++) {                          // stock drawCoordinateY: 8 px, 100 / 8 = 12 bright
            fill.setColor(i <= 12 ? TICK : TICK_DIM);
            float len = (i == 12 || i == 6 ? 13 : 11) * s;
            c.drawRect(m, m - (8 * i + 1) * s, m + len, m - (8 * i - 1) * s, fill);
            c.drawRect(m, m + (8 * i - 1) * s, m + len, m + (8 * i + 1) * s, fill);
        }
        line.setColor(OUTLINE);
        line.setPathEffect(new DashPathEffect(new float[]{8 * s, 6 * s}, 0));
        r.set(m - (PIC_W / 2 + REACH_X) * s, m - (PIC_H / 2 + REACH_Y) * s, m + (PIC_W / 2 + REACH_X) * s,
                m + (PIC_H / 2 + REACH_Y) * s);
        c.drawRect(r, line);
        line.setPathEffect(null);
        if (at.known()) {
            float cx = m + at.x * REACH_X * s, cy = m - at.y * REACH_Y * s;
            r.set(cx - PIC_W / 2 * s, cy - PIC_H / 2 * s, cx + PIC_W / 2 * s, cy + PIC_H / 2 * s);
            fill.setColor(PIC_FILL);
            c.drawRect(r, fill);
            line.setColor(at.moves() ? MOVING_EDGE : QpdStyle.ACCENT);
            line.setStrokeWidth(Math.max(1f, s * Theme.Stroke.W4));
            c.drawRect(r, line);
        }
        float d = 240 * s, a = 12 * s;
        arrow(c, m, m - d, 0, -1, a, at.atTop());
        arrow(c, m, m + d, 0, 1, a, at.atBottom());
        arrow(c, m - d, m, -1, 0, a, at.atLeft());
        arrow(c, m + d, m, 1, 0, a, at.atRight());
    }

    /** PICTURE: the disc, the panel and the picture in it. */
    private void drawPicture(Canvas c) {
        float s = Math.min(getWidth(), getHeight()) / SIZE, m = SIZE / 2 * s, rd = DISC_R * s;
        fill.setColor(DISC);
        c.drawCircle(m, m, rd, fill);
        c.save();
        path.reset();
        path.addCircle(m, m, rd, Path.Direction.CW);
        c.clipPath(path);
        line.setPathEffect(null);
        line.setStrokeWidth(Math.max(1f, s));
        line.setColor(GRID_LINE);
        for (float g = GRID; g < DISC_R; g += GRID) {
            c.drawLine(m - rd, m - g * s, m + rd, m - g * s, line);
            c.drawLine(m - rd, m + g * s, m + rd, m + g * s, line);
            c.drawLine(m - g * s, m - rd, m - g * s, m + rd, line);
            c.drawLine(m + g * s, m - rd, m + g * s, m + rd, line);
        }
        c.restore();
        line.setStrokeWidth(Math.max(1f, s * 2));
        line.setColor(AXIS);
        c.drawLine(m - rd + 8 * s, m, m + rd - 8 * s, m, line);
        c.drawLine(m, m - rd + 8 * s, m, m + rd - 8 * s, line);
        line.setColor(DISC_EDGE);
        c.drawCircle(m, m, rd, line);
        // the panel: every pixel the picture may use
        float pl = m - PANEL_W / 2 * s, pt = m - PANEL_H / 2 * s, pw = PANEL_W * s, ph = PANEL_H * s;
        r.set(pl, pt, pl + pw, pt + ph);
        fill.setColor(PANEL_FILL);
        c.drawRect(r, fill);
        line.setColor(PANEL_EDGE);
        line.setPathEffect(new DashPathEffect(new float[]{8 * s, 6 * s}, 0));
        c.drawRect(r, line);
        line.setPathEffect(null);
        // the picture, gliding to the last read
        float[] q = current();
        path.reset();
        for (int i = 0; i < 4; i++) {
            float x = pl + q[i * 2] * pw, y = pt + q[i * 2 + 1] * ph;
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        fill.setColor(digital ? DIGITAL_FILL : PIC_FILL);
        c.drawPath(path, fill);
        line.setColor(digital ? DIGITAL_EDGE : QpdStyle.ACCENT);
        line.setStrokeWidth(Math.max(1f, s * Theme.Stroke.W4));
        if (!spot.known()) line.setAlpha(Math.round(Theme.Alpha.ART_SHIFT_UNKNOWN * 255));
        c.drawPath(path, line);
        // the frame's centre mark (stock displacement_view_rectangle_*: a dashed cross and a dot)
        float mx = 0, my = 0;
        for (int i = 0; i < 4; i++) { mx += pl + q[i * 2] * pw; my += pt + q[i * 2 + 1] * ph; }
        mx /= 4; my /= 4;
        line.setStrokeWidth(Math.max(1f, s * 2));
        line.setPathEffect(new DashPathEffect(new float[]{4 * s, 4 * s}, 0));
        c.drawLine(mx - CROSS * s, my, mx + CROSS * s, my, line);
        c.drawLine(mx, my - CROSS * s, mx, my + CROSS * s, line);
        line.setPathEffect(null);
        fill.setColor(line.getColor());
        c.drawCircle(mx, my, 4 * s, fill);
        line.setAlpha(255);
        if (ownArrows) {
            float d = 240 * s, a = 12 * s;
            arrow(c, m, m - d, 0, -1, a, !spot.can(PictureSpot.UP));
            arrow(c, m, m + d, 0, 1, a, !spot.can(PictureSpot.DOWN));
            arrow(c, m - d, m, -1, 0, a, !spot.can(PictureSpot.LEFT));
            arrow(c, m + d, m, 1, 0, a, !spot.can(PictureSpot.RIGHT));
        }
        if (q != to) postInvalidateOnAnimation();
    }

    /** The quad drawn now: between the last two reads while gliding (decelerating), else the last read. */
    private float[] current() {
        if (to == null) return quad(PictureSpot.UNKNOWN);
        float t = Math.min(1f, (SystemClock.uptimeMillis() - glideAt) / (float) GLIDE_MS);
        if (t >= 1f || from == null) return to;
        float e = 1f - (1f - t) * (1f - t);
        float[] q = new float[8];
        for (int i = 0; i < 8; i++) q[i] = from[i] + (to[i] - from[i]) * e;
        return q;
    }

    /** The spot's corners as panel shares, the whole panel when nothing is known. */
    private static float[] quad(PictureSpot p) {
        if (!p.known()) return new float[] {0, 0, 1, 0, 1, 1, 0, 1};
        float[] q = new float[8];
        int[] order = {PictureSpot.TL, PictureSpot.TR, PictureSpot.BR, PictureSpot.BL};
        for (int i = 0; i < 4; i++) {
            q[i * 2] = p.x(order[i]);
            q[i * 2 + 1] = p.y(order[i]);
        }
        return q;
    }

    private void arrow(Canvas c, float x, float y, int dx, int dy, float a, boolean spent) {
        fill.setColor(spent ? ARROW_SPENT : ARROW);
        path.reset();
        path.moveTo(x + dx * a, y + dy * a);
        path.lineTo(x - dy * a - dx * a * 0.4f, y + dx * a - dy * a * 0.4f);
        path.lineTo(x + dy * a - dx * a * 0.4f, y - dx * a - dy * a * 0.4f);
        path.close();
        c.drawPath(path, fill);
    }
}
