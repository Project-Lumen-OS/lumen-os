// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.setup.R;
import org.lumen.ui.Inter;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeDimen;

/**
 * Lumen 2.0 look of the wizard, a thin facade over the theme (org.lumen.ui.theme, the same
 * tokens as Home). Sizes are design px of a 1920-wide screen, scaled by the theme's scale (1 design px = 1 real px at
 * 1080p, 1.33 at 2K, 2 at 4K), kept for the context-free {@link #px}. Colours are the shared {@link Palette} of the
 * theme on screen ({@link LumenTheme}, light by default); no colour value lives in this app. Text is Inter ({@link
 * Inter#of}) with the optical size equal to the text size.
 */
public final class Ui {
    private Ui() {}

    /** The palette on screen, cached once per process (a theme change restarts the wizard's views). */
    public static Palette P = LumenTheme.LIGHT;
    // the palette roles under the names the steps use
    public static int BG, BG_BOTTOM, SURFACE, TEXT, TEXT_DIM, TEXT3, ACCENT, ERROR, OK, PANEL_LINE, RING, RING_GAP, LINE, FIELD_LINE;

    private static float sScale = 1f;
    private static int sDensityDpi;
    private static Context sApp;

    public static void init(Context c) {
        sApp = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        P = LumenTheme.palette(c);
        BG = P.bg;
        BG_BOTTOM = P.bgLow;
        SURFACE = P.surface;
        TEXT = P.text1;
        TEXT_DIM = P.text2;
        TEXT3 = P.text3;
        ACCENT = P.accent;
        ERROR = P.error;
        OK = P.ok;
        PANEL_LINE = P.panelLine;
        RING = P.ring;
        RING_GAP = P.ringGap;
        LINE = Palette.alpha(P.text1, Theme.Alpha.HAIRLINE_SETUP_LINE);
        // the outline of an empty input field on the light field: at least 3:1 against every part of the field
        // (WCAG 1.4.11; the panel hairline is about 1.1:1, a white box on a white field)
        FIELD_LINE = Palette.alpha(P.text3, Theme.Alpha.HAIRLINE_SETUP_FIELD_LINE);
        sScale = org.lumen.ui.theme.Ui.scale(c);
        sDensityDpi = c.getResources().getDisplayMetrics().densityDpi;
    }


    /**
     * The display's size or density is no longer the one {@link #init} saw (the UI resolution 1080p /
     * 2K / 4K changed while the process runs): every px size made since then is of the old scale.
     */
    public static boolean displayChanged(Context c) {
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        return m.densityDpi != sDensityDpi || Math.abs(org.lumen.ui.theme.Ui.scale(c) - sScale) > 1e-4f;
    }

    public static int px(float design) { return Math.round(design * sScale); }

    public static float pxf(float design) { return design * sScale; }

    /** Inter at a weight and an optical size (design px, the font's 14..32 range): {@link Inter#of}. */
    public static Typeface font(int weight, float designSize) {
        return sApp != null ? Inter.of(sApp, weight, designSize) : Inter.fallback(weight);
    }

    /** The system "remove animations" switch: scales and slides become short fades. */
    public static boolean reduced(Context c) { return org.lumen.ui.theme.Ui.reducedMotion(c); }

    public static boolean isRtl(View v) { return v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL; }

    /** Scales a view on focus (the design notes, 3.5): 160 ms in, 120 ms out; nothing with reduced motion. */
    public static void focusScale(View v, boolean focused, float scale) {
        if (reduced(v.getContext())) return;
        float s = focused ? scale : 1f;
        v.animate().cancel();
        v.animate().scaleX(s).scaleY(s).setDuration(focused ? Theme.Motion.FOCUS_IN : Theme.Motion.FOCUS_OUT)
                .setInterpolator(Curves.EMPHASIZED).start();
    }

    // ------------------------------------------------------------------ text

    public static TextView text(Context c, TextStyle s, int color) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, pxf(s.size));
        t.setTextColor(color);
        t.setTypeface(font(s.weight, s.size));
        if (s.tracking != 0f) t.setLetterSpacing(s.tracking);
        t.setIncludeFontPadding(false);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return t;
    }

    /**
     * Line heights of the type scale in the spec's CSS sense: the distance from one baseline to the
     * next is the text size times this. Android's spacing multiplier scales Inter's 1.21 em font box instead (1.45 gave
     * 1.76 em, the text ran 20 % taller than the spec), so {@link #lineHeight} sets the distance in px.
     */
    public static final float LH_TITLE = 1.08f, LH_BODY = 1.45f;

    /** Baseline to baseline = text size x {@code cssLineHeight}; call after the text size is final. */
    public static void lineHeight(TextView t, float cssLineHeight) {
        t.setLineHeight(Math.round(t.getTextSize() * cssLineHeight));
    }

    /** Step title: 56 px, weight 680, line height 1.08, tracking -1.2 px, up to 3 lines. */
    public static TextView title(Context c) {
        TextView t = text(c, Theme.Text.HEADLINE, TEXT);
        t.setMaxLines(3);
        t.setEllipsize(TextUtils.TruncateAt.END);
        lineHeight(t, LH_TITLE);
        return t;
    }

    /**
     * A word (a Wi-Fi name) cut with an ellipsis to one title line of the left column, so a title such as "Password
     * for &lt;name&gt;" breaks before the name instead of inside it.
     */
    public static CharSequence fitTitleWord(CharSequence word, float widthDesign) {
        if (word == null) return null;
        android.text.TextPaint p = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        TextStyle s = Theme.Text.HEADLINE;
        p.setTextSize(pxf(s.size));
        p.setTypeface(font(s.weight, s.size));
        p.setLetterSpacing(s.tracking);
        return TextUtils.ellipsize(word, p, pxf(widthDesign), TextUtils.TruncateAt.END);
    }

    /** Step explanation: 26 px, weight 420, text2, line height 1.45. */
    public static TextView subtitle(Context c) {
        TextView t = text(c, Theme.Text.BODY, TEXT_DIM);
        t.setMaxLines(5);
        t.setEllipsize(TextUtils.TruncateAt.END);
        lineHeight(t, LH_BODY);
        return t;
    }

    public static TextView body(Context c, CharSequence s) {
        return body(c, s, Theme.Text.BODY);
    }

    /** Body text at a size of the scale (26 setup subtitles, 24 descriptions), text2, line height 1.45. */
    public static TextView body(Context c, CharSequence s, TextStyle st) {
        TextView t = text(c, st, TEXT_DIM);
        t.setText(s);
        lineHeight(t, LH_BODY);
        return t;
    }

    /** A short list header ("Wi-Fi networks nearby"): 22 px, weight 600, text3. */
    public static TextView header(Context c, CharSequence s) {
        TextView t = text(c, Theme.Text.SECTION, TEXT3);
        t.setText(s);
        t.setPaddingRelative(px(Theme.Space.INSET_SETUP_HEADER), 0, px(Theme.Space.INSET_SETUP_HEADER), px(Theme.Space.TITLE_GAP_SETUP_HEADER));
        return t;
    }

    /** A note with the info icon (left column): 22 px, weight 500, text3. */
    public static View note(Context c, CharSequence s) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        StateIcon i = new StateIcon(c, R.drawable.lumen_ic_info, TEXT3);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(px(28), px(28));
        ip.topMargin = px(Theme.Space.OFFSET);
        l.addView(i, ip);
        TextView t = text(c, Theme.Text.CAPTION, TEXT3);
        t.setText(s);
        lineHeight(t, LH_BODY);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMarginStart(px(Theme.Space.ICON_GAP_SETUP_PASSWORD));
        l.addView(t, tp);
        return l;
    }

    /** A button of the wizard, the main one of its page or another. */
    public static PillButton button(Context c, CharSequence label, boolean main) {
        return new PillButton(c, P, label, main ? PillButton.Role.PRIMARY : PillButton.Role.SECONDARY);
    }

    /** A row of a list: an icon (0 = none), what it does and a second line (null = none). */
    public static PaneRow row(Context c, int icon, CharSequence title, CharSequence second) {
        return new PaneRow(c, P, PaneRow.Kind.LIST, icon == 0 ? null : c.getDrawable(icon), title, second);
    }

    /** A line of the summary: what it is and its value. */
    public static PaneRow fact(Context c, CharSequence name, CharSequence value) {
        return new PaneRow(c, P, PaneRow.Kind.FACT, null, name, value);
    }

    /** The radio button at the end of a choice. */
    public static Drawable radio(Context c, boolean on) {
        return c.getDrawable(on ? R.drawable.lumen_ic_radio_on : R.drawable.lumen_ic_radio_off);
    }

    /** The arrow at the end of a row that opens something. */
    public static Drawable chevron(Context c) {
        return c.getDrawable(R.drawable.lumen_ic_chevron_right);
    }

    /** The separator line of a list (text1 at 14 %, 28 px in from both sides). */
    public static View separator(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, px(1)));
        lp.setMargins(px(Theme.Space.ITEM_GAP_SETUP_SEPARATOR), px(Theme.Space.SECTION_GAP), px(Theme.Space.ITEM_GAP_SETUP_SEPARATOR), px(Theme.Space.SECTION_GAP));
        v.setLayoutParams(lp);
        return v;
    }

    // ------------------------------------------------------------------ backgrounds

    private static GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(pxf(radius));
        return d;
    }

    public static Drawable roundRect(int color, @ThemeDimen float radius) { return round(color, radius); }

    /** A tile on the field (surface, the light theme's hairline). */
    public static Drawable card(@ThemeDimen float radius) {
        GradientDrawable d = round(SURFACE, radius);
        if (!P.dark) d.setStroke(Math.max(1, px(1)), PANEL_LINE);
        return d;
    }

    // ------------------------------------------------------------------ layout helpers

    public static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    public static LinearLayout.LayoutParams lpTop(int w, int h, @ThemeDimen float topMargin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = px(topMargin);
        return p;
    }

    public static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    public static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }
}
