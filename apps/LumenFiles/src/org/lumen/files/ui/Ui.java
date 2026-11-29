// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.widget.TextView;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.ThemeWeight;

/**
 * The Lumen look of Files, a thin facade over the theme (org.lumen.ui.theme): the shared palette ({@link LumenTheme}:
 * Sand light, dark, auto), Inter at a text role, sizes in px of the 1920x1080 UI ("design px") scaled to the real
 * display by the theme's scale. The colour fields follow the palette on screen.
 */
public final class Ui {
    public static final int SAFE = Theme.Space.SAFE, MARGIN = Theme.Space.PAGE_MARGIN;
    public static Palette P = LumenTheme.DARK;
    public static int TEXT1, TEXT2, TEXT3;
    private static float sScale = 1f;

    private Ui() {}

    public static void init(Activity a) {
        sScale = org.lumen.ui.theme.Ui.scale(a);
        apply(LumenTheme.palette(a));
    }

    public static void apply(Palette p) {
        P = p;
        TEXT1 = p.text1;
        TEXT2 = p.text2;
        TEXT3 = p.text3;
    }

    public static float scale() {
        return sScale;
    }

    public static int px(float design) {
        return Math.round(design * sScale);
    }

    public static float pxf(float design) {
        return design * sScale;
    }

    /** A text in a size and Inter weight of the theme (org.lumen.ui.theme.Ui.text), no font padding. */
    public static void text(TextView t, TextStyle style, int color) {
        org.lumen.ui.theme.Ui.text(t, style, color);
        t.setIncludeFontPadding(false);
    }

    /** One line, cut at the end. */
    public static TextView line(Context c, CharSequence s, TextStyle style, int color) {
        TextView t = new TextView(c);
        text(t, style, color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setText(s);
        return t;
    }

    public static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(pxf(radius));
        return g;
    }
}
