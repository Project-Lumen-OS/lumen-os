// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.TextPaint;
import android.view.View;

import org.lumen.projector.R;
import org.lumen.ui.theme.Theme;

/**
 * The four-corner keystone screen of every projector that runs it from a tool screen (X50 family CornerActivity), drawn
 * as the stock newsettings KeyStoneWind four-point page (layout keystone_view_layout, 1920 x 1080 design px): an opaque
 * grey page (color_bg_pure_2 #4A4A4A), the title on top with the circle hint under it, the 1728 x 888 frame with a small
 * ring on each corner (keystone_4_bk), the centre circle (320) with its cross (96), one corner mark per corner
 * (KeyStoneArrowBt: a 40 px dot, the arrows 48 px at 44 px from it) where only the chosen corner is in the accent colour
 * and shows the arrows of the directions the projector still accepts (stock arrow probes), and the keys at the bottom.
 * Under the circle hint the step the arrows take (org.lumen.menu.KeystoneStep): "Step: standard" (stock) or, in the
 * accent colour, "Step: 1 pixel"; the keys name hold OK, which switches it (keystone-fine-1211).
 * Our own drawing, no stock asset. The window is composed before the projector warps the picture, so the frame and the
 * marks move with the corners on the wall, as on stock. State only: the caller reads the projector and calls
 * {@link #show}.
 */
public final class CornerView extends View {
    /** Stock color_bg_pure_2. */
    static final int PAGE = Theme.Color.XGIMI_PAGE;
    static final int LINE = Theme.Color.WHITE_ART_CORNER_LINE, DOT = Theme.Color.WHITE_ART_CORNER_DOT;
    /** Corner order of the vendor and of every Lumen corner tool: top left, top right, bottom right, bottom left. */
    static final int TL = 0, TR = 1, BR = 2, BL = 3;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final TextPaint title, sub, keys;
    private final String titleText, circleText, moveText, moreText, pixelKeyText, stepStandard, stepPixel;
    private final TextPaint stepPaint;
    private final String[] names;
    private int corner;
    private boolean up, down, left, right;
    /** The arrows move the corner by 1 pixel (KeystoneStep.pixel()), not the stock step. */
    private boolean pixelSteps;
    /** The grey stock page; off while the screen's test chart shows under this view. */
    private boolean page = true;

    public CornerView(Context c) {
        super(c);
        title = QpdStyle.text(c, Theme.Text.MENU_TITLE, QpdStyle.INK);
        sub = QpdStyle.text(c, Theme.Text.MENU_BODY, QpdStyle.MUTE);
        keys = QpdStyle.text(c, Theme.Text.MENU_CAPTION, QpdStyle.INK);
        titleText = c.getString(R.string.lumen_corner_title);
        circleText = c.getString(R.string.lumen_corner_circle);
        moveText = c.getString(R.string.lumen_corner_keys_move);
        moreText = c.getString(R.string.lumen_corner_keys_more);
        pixelKeyText = c.getString(R.string.lumen_corner_keys_pixel_ok);
        stepStandard = c.getString(R.string.lumen_corner_step_standard);
        stepPixel = c.getString(R.string.lumen_corner_step_pixel);
        stepPaint = QpdStyle.text(c, Theme.Text.MENU_BODY, QpdStyle.ACCENT);
        names = new String[]{c.getString(R.string.lumen_corner_tl), c.getString(R.string.lumen_corner_tr),
                c.getString(R.string.lumen_corner_br), c.getString(R.string.lumen_corner_bl)};
        line.setStyle(Paint.Style.STROKE);
    }

    /** The chosen corner (TL..BL) and the directions it can still move; redraws. */
    public void show(int corner, boolean up, boolean down, boolean left, boolean right) {
        this.corner = Math.floorMod(corner, 4);
        this.up = up;
        this.down = down;
        this.left = left;
        this.right = right;
        invalidate();
    }

    /** The step the arrows take: 1 pixel ({@code true}) or the stock step; redraws. */
    public void setPixelSteps(boolean on) {
        pixelSteps = on;
        invalidate();
    }

    /** The step line under the circle hint (what the screen reader and the tests read). */
    public String stepText() { return pixelSteps ? stepPixel : stepStandard; }

    /** The chosen corner's name (what the screen reader and the tests read). */
    public String cornerName() { return names[corner]; }

    /** The grey page on (stock) or off, so the test chart under this view shows. */
    public void setPage(boolean on) {
        page = on;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = getWidth() / 1920f, w = getWidth(), h = getHeight();
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(PAGE);
        if (page) c.drawRect(0, 0, w, h, fill);
        float l = w / 2 - 864 * s, r = w / 2 + 864 * s, t = h / 2 - 444 * s, b = h / 2 + 444 * s;
        line.setColor(LINE);
        line.setStrokeWidth(2 * s);
        c.drawRect(l, t, r, b, line);
        float[][] at = {{l, t}, {r, t}, {r, b}, {l, b}};
        for (float[] p : at) c.drawCircle(p[0], p[1], 9 * s, line);
        line.setStrokeWidth(Theme.Stroke.W4 * s);
        c.drawCircle(w / 2, h / 2, 160 * s, line);
        c.drawLine(w / 2 - 48 * s, h / 2, w / 2 + 48 * s, h / 2, line);
        c.drawLine(w / 2, h / 2 - 48 * s, w / 2, h / 2 + 48 * s, line);
        // stock KeyStoneArrowBt: 150 x 150 at 39 / 31 px from the window edges, the dot in its centre
        float[][] mark = {{114 * s, 106 * s}, {w - 114 * s, 106 * s}, {w - 114 * s, h - 106 * s}, {114 * s, h - 106 * s}};
        for (int i = 0; i < 4; i++) {
            fill.setColor(i == corner ? QpdStyle.ACCENT : DOT);
            c.drawCircle(mark[i][0], mark[i][1], (i == corner ? 20 : 14) * s, fill);
        }
        float x = mark[corner][0], y = mark[corner][1], d = 44 * s, a = 14 * s;
        fill.setColor(QpdStyle.ACCENT);
        if (up) arrow(c, x, y - d, 0, -1, a);
        if (down) arrow(c, x, y + d, 0, 1, a);
        if (left) arrow(c, x - d, y, -1, 0, a);
        if (right) arrow(c, x + d, y, 1, 0, a);
        centred(c, titleText, title, w, 160 * s - title.ascent());
        float circleBase = 160 * s - title.ascent() + 8 * s + title.descent() - sub.ascent();
        centred(c, circleText, sub, w, circleBase);
        centred(c, stepText(), pixelSteps ? stepPaint : sub, w, circleBase + sub.descent() + 8 * s - sub.ascent());
        centred(c, pixelKeyText, keys, w, b - 140 * s);
        centred(c, moveText, keys, w, b - 96 * s);
        centred(c, moreText, keys, w, b - 52 * s);
    }

    private void arrow(Canvas c, float x, float y, int dx, int dy, float a) {
        path.reset();
        path.moveTo(x + dx * a, y + dy * a);
        path.lineTo(x - dy * a - dx * a * 0.4f, y + dx * a - dy * a * 0.4f);
        path.lineTo(x + dy * a - dx * a * 0.4f, y - dx * a - dy * a * 0.4f);
        path.close();
        c.drawPath(path, fill);
    }

    private static void centred(Canvas c, String s, TextPaint p, float w, float baseline) {
        c.drawText(s, (w - p.measureText(s)) / 2f, baseline, p);
    }
}
