// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

import android.content.Context;
import android.graphics.Typeface;
import android.provider.Settings;
import android.text.TextPaint;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.widget.TextView;

import org.lumen.ui.Inter;

/**
 * Applies the {@link Theme} to views and paints: the design px scale (a size of the 1920x1080 interface to real
 * pixels: 1 on the 1080p UI, 2 at the 4K default), Inter at a text role, and the system "remove animations" switch.
 * Every Lumen screen sizes through {@link #px} / {@link #pxf}; never a scale of its own.
 */
public final class Ui {
    /** The width the design px are measured on. */
    public static final float DESIGN_W = 1920f;

    private Ui() {}

    /** Real px per design px: the screen's long side / 1920. */
    public static float scale(Context c) {
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        int w = Math.max(m.widthPixels, m.heightPixels);
        return w <= 0 ? 1f : w / DESIGN_W;
    }

    /** A theme size (design px) in real px, rounded. */
    public static int px(Context c, @ThemeDimen float design) {
        return Math.round(design * scale(c));
    }

    /** A theme size (design px) in real px. */
    public static float pxf(Context c, @ThemeDimen float design) {
        return design * scale(c);
    }

    /** Inter at a text role: the face of {@link Inter#of} for the role's weight and size. */
    public static Typeface font(Context c, TextStyle s) {
        return Inter.of(c, s.weight, s.size);
    }

    /** A text view in a text role and colour: size in real px, Inter at the role's weight. */
    public static void text(TextView t, TextStyle s, @ThemeColor int color) {
        Context c = t.getContext();
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, pxf(c, s.size));
        t.setTypeface(font(c, s));
        t.setTextColor(color);
    }

    /** A paint for drawn text in a text role and colour. */
    public static TextPaint paint(Context c, TextStyle s, @ThemeColor int color) {
        TextPaint p = new TextPaint(TextPaint.ANTI_ALIAS_FLAG | TextPaint.SUBPIXEL_TEXT_FLAG);
        p.setTextSize(pxf(c, s.size));
        p.setTypeface(font(c, s));
        p.setColor(color);
        return p;
    }

    /** True when the user turned animations off (animator scale 0): moves and scales become Motion.REDUCED fades. */
    public static boolean reducedMotion(Context c) {
        try {
            return Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
