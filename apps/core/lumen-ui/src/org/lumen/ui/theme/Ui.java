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

    /** A size in design px (a token, or the geometry of a drawing) in real px, rounded. */
    public static int px(Context c, float design) {
        return Math.round(design * scale(c));
    }

    /** A size in design px (a token, or the geometry of a drawing) in real px. */
    public static float pxf(Context c, float design) {
        return design * scale(c);
    }

    /**
     * Design px per dp of the screens laid out in Android dp before the stock density: they were drawn on the
     * 960x540 dp box of the 1080p UI at density 320, 1 dp = 2 px. The UI runs at the stock 240 since 2026-11-30
     * (devices/_image/first_start_prop.txt), where an Android dp is 1.5 px, so such a size goes through
     * {@link #boxDp} and keeps its pixels: a Lumen screen sizes by the width, never by the density.
     */
    public static final float DESIGN_PX_PER_BOX_DP = 2f;

    /** A size of a screen laid out in the 960x540 dp box ({@link #DESIGN_PX_PER_BOX_DP}) in real px, rounded. */
    public static int boxDp(Context c, float dp) {
        return px(c, dp * DESIGN_PX_PER_BOX_DP);
    }

    /** Inter at a text role: the face of {@link Inter#of} for the role's weight and optical size. */
    public static Typeface font(Context c, TextStyle s) {
        return Inter.of(c, s.weight, s.opticalSize());
    }

    /** A text role's size in real px (a paint, a measure, a text fitted to a box). */
    public static float size(Context c, TextStyle s) {
        return pxf(c, s.size);
    }

    /**
     * A text view in a text role and colour: size in real px, Inter at the role's weight, the role's line height and
     * letter spacing. The size stays as designed whatever the user's text size: menus, cards and panels over the
     * picture, whose boxes are fixed. A full screen page of reading text takes {@link #textSp} (the one font scale
     * rule, DESIGN.md rule 4).
     */
    public static void text(TextView t, TextStyle s, @ThemeColor int color) {
        Context c = t.getContext();
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, pxf(c, s.size));
        t.setTypeface(font(c, s));
        t.setTextColor(color);
        if (s.line != 0f) t.setLineSpacing(0f, s.line);
        if (s.tracking != 0f) t.setLetterSpacing(s.tracking);
    }

    /**
     * A theme size (design px) in sp ({@link TextStyle#sp}): for a text size that follows the user's text size
     * (Android's font scale, non-linear for big text since Android 14). At font scale 1 it gives the real px of
     * {@link #pxf}.
     */
    public static float sp(Context c, @ThemeDimen float design) {
        return TextStyle.sp(design, scale(c), c.getResources().getDisplayMetrics().density);
    }

    /**
     * {@link #text} for a screen whose text follows the user's text size, as a size in sp does: the role's size is
     * handed over in sp ({@link #sp}). At font scale 1 the pixels equal {@link #text}. Use it where the screen sized
     * its text in sp before the theme.
     */
    public static void textSp(TextView t, TextStyle s, @ThemeColor int color) {
        text(t, s, color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(t.getContext(), s.size));
    }

    /**
     * The real px of a text role that follows the user's text size: what a text view sized with {@link #textSp} gets
     * (Android's sp, non-linear for big text since Android 14). For drawn text (a paint) on such a screen.
     */
    public static float sizeSp(Context c, TextStyle s) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp(c, s.size), c.getResources().getDisplayMetrics());
    }

    /** A new text view in a text role and colour that follows the user's text size ({@link #textSp}). */
    public static TextView label(Context c, CharSequence s, TextStyle style, @ThemeColor int color) {
        TextView t = new TextView(c);
        t.setText(s);
        textSp(t, style, color);
        return t;
    }

    /** {@link #label} with a gravity (a centred line). */
    public static TextView label(Context c, CharSequence s, TextStyle style, @ThemeColor int color, int gravity) {
        TextView t = label(c, s, style, color);
        t.setGravity(gravity);
        return t;
    }

    /** A paint for drawn text in a text role and colour (the role's letter spacing too). */
    public static TextPaint paint(Context c, TextStyle s, @ThemeColor int color) {
        TextPaint p = new TextPaint(TextPaint.ANTI_ALIAS_FLAG | TextPaint.SUBPIXEL_TEXT_FLAG);
        style(c, p, s);
        p.setColor(color);
        return p;
    }

    /** An existing paint in a text role: size in real px, Inter at the role's weight, the role's letter spacing. */
    public static void style(Context c, android.graphics.Paint p, TextStyle s) {
        p.setTextSize(pxf(c, s.size));
        p.setTypeface(font(c, s));
        if (s.tracking != 0f) p.setLetterSpacing(s.tracking);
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
