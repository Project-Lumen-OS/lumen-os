// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;

import org.lumen.menu.EdgeFrame;
import org.lumen.menu.FocusChart;
import org.lumen.projector.R;
import org.lumen.projector.geometry.CornerSession;
import org.lumen.projector.geometry.CornerSession.State;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Stroke;

/**
 * The picture of the four corners. Android puts the window together before the projector bends the picture, so the edge of this
 * view is the edge of the picture on the wall, and its corners are the corners: the user lays the white line on the frame of the
 * screen, and every film ends there too. Hence the line and the marks begin at the very first pixel, on whole pixels and without
 * anti-aliasing: a mark that is drawn a few pixels inside leaves the picture larger than the screen. A card in the middle names
 * the corner, the step and the keys, and shows the form that the corners make now.
 */
final class CornerView extends View {
    /** What is under the marks. The gear goes through them. */
    enum Look {
        /** Light grey with a grid: the edge can be seen also when the film is dark. White would dazzle in a dark room. */
        GRID,
        CHART,
        /** The film: does it end at the line? */
        PICTURE,
        /** The film and the corners at the places that the vendor reports, as if the window were not bent. Tells which of the two a new projector does. */
        FORM;

        Look next() { return values()[(ordinal() + 1) % values().length]; }
    }

    private static final String TAG = "LumenCorners";
    /** Design pixels: the line at the edge, the arms of a corner's mark and their thickness. */
    private static final float EDGE = 6, ARM = 140, ARM_THICK = 12;
    private static final float CARD = 760, PAD = Space.MENU_EDGE;
    private static final float CELL = 120, GRID_LINE = Stroke.W2, CROSS_LINE = Stroke.W4;
    /** From each corner into the picture. */
    private static final int[] IN_X = {1, -1, -1, 1}, IN_Y = {1, 1, -1, -1};

    private final CornerSession session;
    private final Paint cardFill = PanelTheme.fill(PanelTheme.NOTIFY_BG), arrow = PanelTheme.fill(PanelTheme.ACCENT);
    private final Paint dot = PanelTheme.fill(PanelTheme.TEXT_DIM), dotChosen = PanelTheme.fill(PanelTheme.ACCENT);
    private final Paint white = sharp(org.lumen.ui.theme.Theme.Color.WHITE), chosen = sharp(PanelTheme.ACCENT), grid = sharp(Color.KEYSTONE_GRID_LINE);
    private final Paint cardEdge, boxEdge, form, ring, wideForm;
    private final TextPaint head, strong, plain, warning;
    private final FocusChartPainter chart;
    private final String[] names;
    private final Line title, wait, move, pixel, views, reset, standard, onePixel, resetFirst;
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final float[] x = new float[4], y = new float[4];
    private Look look = Look.GRID;
    private boolean measured;
    /** The inner width of the card: as wide as its longest line in this language, if the screen has the room. */
    float inner;

    /** One text of the card, cut to its width once and not for every picture. */
    static final class Line {
        final String text;
        final TextPaint paint;
        String fitted;
        float width = -1;

        Line(Context c, int text, TextPaint paint) {
            this.text = c.getString(text);
            this.paint = paint;
        }

        String fit(float to) {
            if (width != to) {
                width = to;
                fitted = TextUtils.ellipsize(text, paint, to, TextUtils.TruncateAt.END).toString();
            }
            return fitted;
        }
    }

    CornerView(Context c, int titleText, CornerSession session) {
        super(c);
        this.session = session;
        cardEdge = PanelTheme.stroke(c, PanelTheme.PANEL_STROKE, PanelTheme.STROKE);
        boxEdge = PanelTheme.stroke(c, PanelTheme.TRACK, 2);
        form = PanelTheme.stroke(c, PanelTheme.TEXT, 3);
        ring = PanelTheme.stroke(c, PanelTheme.ACCENT, 3);
        wideForm = PanelTheme.stroke(c, Color.KEYSTONE_EDGE, Stroke.W4);
        head = PanelTheme.text(c, PanelTheme.ROW_TITLE_BOLD, PanelTheme.TEXT);
        strong = PanelTheme.text(c, PanelTheme.ROW_VALUE_BOLD, PanelTheme.ACCENT);
        plain = PanelTheme.text(c, PanelTheme.NOTIFY_DESC_TEXT, PanelTheme.TEXT_DIM);
        warning = PanelTheme.text(c, PanelTheme.NOTIFY_DESC_TEXT, PanelTheme.TEXT);
        chart = new FocusChartPainter(FocusChart.geometry(MenuController.profile(c)));
        names = new String[] {c.getString(R.string.lumen_top_left), c.getString(R.string.lumen_top_right),
                c.getString(R.string.lumen_bottom_right), c.getString(R.string.lumen_bottom_left)};
        title = new Line(c, titleText, head);
        wait = new Line(c, R.string.corners_wait, plain);
        move = new Line(c, R.string.corners_hint_move, plain);
        pixel = new Line(c, R.string.corners_hint_pixel, plain);
        views = new Line(c, R.string.corners_hint_view, plain);
        reset = new Line(c, R.string.corners_hint_reset, plain);
        standard = new Line(c, R.string.corners_step_standard, plain);
        onePixel = new Line(c, R.string.corners_step_pixel, strong);
        resetFirst = new Line(c, R.string.corners_reset_first, warning);
        setFocusableInTouchMode(true);                       // the activity host gives the keys to a view with the focus
        setDefaultFocusHighlightEnabled(false);
        setWillNotDraw(false);
    }

    private static Paint sharp(int color) {
        Paint p = new Paint();
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        return p;
    }

    /** What the card says about the keys. */
    Line[] lines() { return new Line[] {move, pixel, reset, views, resetFirst}; }

    void show(Look now) {
        look = now;
        invalidate();
    }

    private float px(float design) { return PanelTheme.pxf(getContext(), design); }

    /** At least one whole pixel. */
    private float whole(float design) { return Math.max(1f, Math.round(px(design))); }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        inner = px(CARD - 2 * PAD);
        for (Line line : lines()) inner = Math.max(inner, line.paint.measureText(line.text));
        inner = Math.min(inner, getWidth() - px(2 * PAD + 96));
        if (measured) return;
        measured = true;
        int[] at = new int[2];
        getLocationOnScreen(at);
        Point display = new Point();
        if (getDisplay() != null) getDisplay().getRealSize(display);
        boolean all = at[0] == 0 && at[1] == 0 && getWidth() == display.x && getHeight() == display.y;
        Log.i(TAG, "window " + getWidth() + "x" + getHeight() + " at " + at[0] + "," + at[1] + ", display " + display.x + "x" + display.y
                + (all ? "" : ": the line is NOT at the edge of the picture"));
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        State state = session.state();
        boolean known = (state == State.READY || state == State.RESET_FIRST) && session.target(x, y);
        if (look == Look.GRID) drawGrid(c, w, h);
        if (look == Look.CHART) {
            c.drawColor(EdgeFrame.PAGE);
            chart.draw(c, (int) w, (int) h);
        }
        if (look != Look.FORM) {
            drawEdge(c, w, h);
            if (known) drawMarks(c, w, h, state == State.READY);
        } else if (known) {
            drawForm(c, 0, 0, w, h, wideForm, px(10));
            int at = session.corner();
            if (state == State.READY) drawArrows(c, x[at] + IN_X[at] * px(80), y[at] + IN_Y[at] * px(80));
        }
        drawCard(c, w, h, known, state);
    }

    private void drawGrid(Canvas c, float w, float h) {
        c.drawColor(Color.KEYSTONE_GRID);
        float cell = whole(CELL), thin = whole(GRID_LINE) / 2, wide = whole(CROSS_LINE) / 2;
        for (float at = cell; at < w - 1; at += cell) c.drawRect(at - thin, 0, at + thin, h, grid);
        for (float at = cell; at < h - 1; at += cell) c.drawRect(0, at - thin, w, at + thin, grid);
        float cx = Math.round(w / 2f), cy = Math.round(h / 2f);
        c.drawRect(cx - wide, 0, cx + wide, h, grid);
        c.drawRect(0, cy - wide, w, cy + wide, grid);
    }

    private void drawEdge(Canvas c, float w, float h) {
        float t = whole(EDGE);
        c.drawRect(0, 0, w, t, white);
        c.drawRect(0, h - t, w, h, white);
        c.drawRect(0, 0, t, h, white);
        c.drawRect(w - t, 0, w, h, white);
    }

    private void drawMarks(Canvas c, float w, float h, boolean moves) {
        float arm = whole(ARM), thick = whole(ARM_THICK);
        for (int i = 0; i < 4; i++) {
            float cx = IN_X[i] > 0 ? 0 : w, cy = IN_Y[i] > 0 ? 0 : h;
            Paint p = i == session.corner() ? chosen : white;
            box(c, cx, cy, cx + IN_X[i] * arm, cy + IN_Y[i] * thick, p);
            box(c, cx, cy, cx + IN_X[i] * thick, cy + IN_Y[i] * arm, p);
            if (moves && i == session.corner()) drawArrows(c, cx + IN_X[i] * px(110), cy + IN_Y[i] * px(110));
        }
    }

    private static void box(Canvas c, float x0, float y0, float x1, float y1, Paint p) {
        c.drawRect(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1), p);
    }

    private void drawArrows(Canvas c, float cx, float cy) {
        float d = px(30);
        c.drawCircle(cx, cy, px(7), arrow);
        drawArrow(c, cx, cy - d, 0, -1);
        drawArrow(c, cx, cy + d, 0, 1);
        drawArrow(c, cx - d, cy, -1, 0);
        drawArrow(c, cx + d, cy, 1, 0);
    }

    private void drawArrow(Canvas c, float cx, float cy, int dx, int dy) {
        float a = px(12), foot = a * 0.2f;
        path.rewind();
        path.moveTo(cx + dx * a, cy + dy * a);
        path.lineTo(cx - dy * a - dx * foot, cy + dx * a - dy * foot);
        path.lineTo(cx + dy * a - dx * foot, cy - dx * a - dy * foot);
        path.close();
        c.drawPath(path, arrow);
    }

    /** The form of the target in a box; {@link #x} and {@link #y} are places in this view then. */
    private void drawForm(Canvas c, float left, float top, float w, float h, Paint line, float radius) {
        path.rewind();
        for (int i = 0; i < 4; i++) {
            x[i] = left + x[i] * w / session.panelWidth();
            y[i] = top + y[i] * h / session.panelHeight();
            if (i == 0) path.moveTo(x[i], y[i]);
            else path.lineTo(x[i], y[i]);
        }
        path.close();
        c.drawPath(path, line);
        for (int i = 0; i < 4; i++) {
            boolean own = i == session.corner();
            c.drawCircle(x[i], y[i], own ? radius * 1.6f : radius, own ? dotChosen : dot);
        }
    }

    private void drawCard(Canvas c, float w, float h, boolean known, State state) {
        float pad = px(PAD), cw = inner + 2 * pad, ch = px(556), left = (w - cw) / 2f, top = (h - ch) / 2f, radius = px(PanelTheme.PANEL_RADIUS);
        rect.set(left, top, left + cw, top + ch);
        c.drawRoundRect(rect, radius, radius, cardFill);
        c.drawRoundRect(rect, radius, radius, cardEdge);
        float base = top + pad - head.ascent(), last = top + ch - pad;
        String name = known ? names[session.corner()] : "";
        float beside = strong.measureText(name);
        c.drawText(title.fit(known ? inner - beside - px(PAD) : inner), left + pad, base, head);
        float bw = px(384), bh = bw * 9f / 16f, bl = left + (cw - bw) / 2f, bt = base + px(36);
        c.drawRect(bl, bt, bl + bw, bt + bh, boxEdge);
        if (!known) {
            centred(c, wait, left, cw, last);
            return;
        }
        c.drawText(name, left + cw - pad - beside, base, strong);
        session.target(x, y);
        drawForm(c, bl, bt, bw, bh, form, px(8));
        if (state == State.READY) drawRing(c, bl, bt, bw, bh);
        centred(c, state == State.RESET_FIRST ? resetFirst : session.pixelSteps() ? onePixel : standard, left, cw, last - px(152));
        centred(c, move, left, cw, last - px(108));
        centred(c, pixel, left, cw, last - px(72));
        centred(c, reset, left, cw, last - px(36));
        centred(c, views, left, cw, last);
    }

    /** Where the projector shows the corner while it still follows the key. */
    private void drawRing(Canvas c, float left, float top, float w, float h) {
        Corners at = session.shown();
        if (at == null) return;
        int i = session.corner();
        float cx = left + at.x(i) * w / at.width, cy = top + at.y(i) * h / at.height;
        if (Math.abs(cx - x[i]) >= 1f || Math.abs(cy - y[i]) >= 1f) c.drawCircle(cx, cy, px(8) * 2.2f, ring);
    }

    private void centred(Canvas c, Line line, float left, float width, float base) {
        String s = line.fit(inner);
        c.drawText(s, left + (width - line.paint.measureText(s)) / 2f, base, line.paint);
    }
}
