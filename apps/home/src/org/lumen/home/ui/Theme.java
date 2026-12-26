// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.Interpolator;
import android.widget.TextView;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme.Motion;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.ThemeAlpha;
import org.lumen.ui.theme.ThemeColor;
import org.lumen.ui.theme.Ui;
import org.lumen.ui.theme.TextStyle;

/**
 * Lumen Home 2.0 look: the shared palette of org.lumen.ui ({@link LumenTheme}: Светлая by default,
 * Тёмная, Авто) and Inter for every text. Every size is in px of the 1920x1080 UI ("design px"), scaled to the real
 * display with {@link #px} ({@link UiScale}). {@link #P} is the palette on
 * screen, so Files, the panels and search follow the theme with Home. Every value comes from the one Lumen theme
 * ({@link org.lumen.ui.theme.Theme}, tools/theme/tokens.json): the helpers below take its tokens, never a number.
 */
public final class Theme {
    private Theme() {}

    // ------------------------------------------------------------------ colours of the palette on screen
    public static Palette P = LumenTheme.LIGHT;
    /** White and black, the same in both themes (over art, the dark field's focus): the theme's own values. */
    public static final int WHITE = org.lumen.ui.theme.Theme.Color.WHITE, BLACK = org.lumen.ui.theme.Theme.Color.BLACK;

    // ------------------------------------------------------------------ geometry (design px)
    public static final int MARGIN = Space.MARGIN, SAFE = Space.SAFE, RADIUS = Radius.CARD;

    // ------------------------------------------------------------------ motion
    public static final Interpolator EMPHASIZED = Curves.EMPHASIZED;
    public static final Interpolator DECEL = Curves.ENTER;
    public static final long FOCUS_IN_MS = Motion.FOCUS_IN, FOCUS_OUT_MS = Motion.FOCUS_OUT,
            ROW_SCROLL_MS = Motion.ROW_SCROLL, PAGE_SCROLL_MS = Motion.PAGE_SCROLL, PANEL_MS = Motion.PANEL,
            BACKDROP_DWELL_MS = Motion.BACKDROP_DWELL;

    private static float sScale = 1f;
    private static boolean sReduced;

    public static void init(Context c) {
        sScale = Ui.scale(c);
        sReduced = Ui.reducedMotion(c);
        apply(LumenTheme.palette(c));
    }

    /** {@code p} is the palette from now on; views read it on their next bind or draw. */
    public static void apply(Palette p) {
        P = p;
    }

    public static boolean dark() {
        return P.dark;
    }

    /** Design px (1920 wide) to real px, at the scale lumen-ui gave {@link #init} ({@link Ui#scale}). */
    public static int px(float design) {
        return UiScale.px(design, sScale);
    }

    public static float pxf(float design) {
        return design * sScale;
    }

    /**
     * A Home text in a role and colour: lumen-ui's {@link Ui#textSp} (Home's pages follow the user's text size, the
     * one font scale rule), without the font's extra top padding, aligned to the reading direction.
     */
    public static void text(TextView t, TextStyle s, @ThemeColor int color) {
        Ui.textSp(t, s, color);
        t.setIncludeFontPadding(false);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
    }

    public static Drawable icon(Context c, int res, @ThemeColor int tint) {
        Drawable d = c.getDrawable(res);
        if (d == null) return null;
        d = d.mutate();
        if (tint != 0) d.setTint(tint);
        return d;
    }

    public static boolean rtl(View v) {
        return v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    public static int alpha(@ThemeColor int color, @ThemeAlpha float a) {
        return Palette.alpha(color, a);
    }

    /** False when the user turned animations off: moves and scales become short fades. */
    public static boolean animations() {
        return !sReduced;
    }
}
