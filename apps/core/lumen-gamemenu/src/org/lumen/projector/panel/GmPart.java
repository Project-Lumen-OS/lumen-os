// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.panel.GmView.PANEL;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.StaticLayout;
import android.text.TextPaint;

import org.lumen.ui.theme.Theme;

/**
 * A part of the game menu's picture ({@link GmView}): what it draws with, and the shapes that several parts have. A part keeps nothing
 * between two frames but its paints. In 1920 x 1080 design units.
 */
abstract class GmPart {
    final Context cx;
    final GmController ctl;
    final GmMotion motion;
    final GmIcons icons;
    final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF r = new RectF();

    GmPart(Context cx, GmController ctl, GmMotion motion, GmIcons icons) {
        this.cx = cx;
        this.ctl = ctl;
        this.motion = motion;
        this.icons = icons;
    }

    final void card(Canvas c, RectF rr, float radius) {
        fill.setShader(null);
        fill.setColor(PANEL);
        fill.setShadowLayer(Theme.Elevation.E40, 0, Theme.Elevation.E20, Theme.Color.BLACK_SHADOW);
        c.drawRoundRect(rr, radius, radius, fill);
        fill.clearShadowLayer();
    }

    /** The glow under a focused tile: the quick menu's shadow accent, its opacity grown with the focus {@code f}. */
    static int glow(float f) {
        int a = Theme.Color.MENU_SHADOW_ACCENT;
        return (Math.round((a >>> 24) * f) << 24) | (a & 0xFFFFFF);
    }

    final void ring(Canvas c, RectF rr, float radius, float width, int colour) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(colour);
        RectF i = new RectF(rr.left + width / 2, rr.top + width / 2, rr.right - width / 2, rr.bottom - width / 2);
        c.drawRoundRect(i, radius - width / 2, radius - width / 2, p);
    }

    final void drawIcon(Canvas c, String id, float x, float y, float size, int colour) {
        Drawable d = icons.get(id);
        if (d == null) return;
        d.setBounds(Math.round(x), Math.round(y), Math.round(x + size), Math.round(y + size));
        d.setTint(colour);
        d.draw(c);
    }

    static StaticLayout wrap(String t, TextPaint p, float w, float spacing) {
        return StaticLayout.Builder.obtain(t, 0, t.length(), p, Math.max(1, Math.round(w)))
                .setLineSpacing(0, spacing).setIncludePad(false).build();
    }
}
