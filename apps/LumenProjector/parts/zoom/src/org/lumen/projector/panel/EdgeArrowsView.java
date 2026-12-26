// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import org.lumen.menu.PictureSpot;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Stroke;

/**
 * The arrows at the screen's edges of the zoom and shift screen (stock LeftRightTowardsView on the zoom page,
 * FourTowardsCell on the shift page: icon_displacement_arrow, 48 design px, 16 px from the edge). An arrow shows which
 * way the arrow key still works: lit, or dimmed to 20 % at the end (stock alpha 255 / 51). Kept left to right in every
 * language: the arrows are the remote's. Our own drawing (a chevron), no stock asset.
 */
public final class EdgeArrowsView extends View {
    static final float DESIGN_W = 1920f, DESIGN_H = 1080f, SIZE = 48f, MARGIN = Space.EDGE_ZOOM_ARROWS, STROKE = Stroke.W5;
    static final int LIT = org.lumen.ui.theme.Theme.Color.WHITE, DIM = Color.WHITE_ART;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int shown, lit;

    public EdgeArrowsView(Context c) {
        super(c);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    /** Which arrows show and which of them are lit, as PictureSpot UP / DOWN / LEFT / RIGHT bits. */
    public void set(int shownWays, int litWays) {
        if (shownWays == shown && litWays == lit) return;
        shown = shownWays;
        lit = litWays;
        invalidate();
    }

    public int shown() { return shown; }

    public int lit() { return lit; }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w / DESIGN_W, h / DESIGN_H), half = SIZE / 2f * s, in = (MARGIN + SIZE / 2f) * s;
        p.setStrokeWidth(STROKE * s);
        chevron(c, PictureSpot.UP, w / 2f, in, 0, -1, half);
        chevron(c, PictureSpot.DOWN, w / 2f, h - in, 0, 1, half);
        chevron(c, PictureSpot.LEFT, in, h / 2f, -1, 0, half);
        chevron(c, PictureSpot.RIGHT, w - in, h / 2f, 1, 0, half);
    }

    /** A chevron pointing (dx, dy) in a SIZE square at (x, y). */
    private void chevron(Canvas c, int way, float x, float y, int dx, int dy, float half) {
        if ((shown & way) == 0) return;
        p.setColor((lit & way) != 0 ? LIT : DIM);
        float tip = half * 0.45f, wing = half * 0.6f;
        path.reset();
        path.moveTo(x - dx * tip - dy * wing, y - dy * tip - dx * wing);
        path.lineTo(x + dx * tip, y + dy * tip);
        path.lineTo(x - dx * tip + dy * wing, y - dy * tip + dx * wing);
        c.drawPath(path, p);
    }
}
