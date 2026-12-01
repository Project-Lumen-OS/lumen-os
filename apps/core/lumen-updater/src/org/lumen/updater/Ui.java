// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.Icons;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeColor;

/**
 * Small view kit of the update screens on the one theme (tools/theme/tokens.json): the Lumen palette on screen (Песок
 * or dark, {@link LumenTheme}), Inter, D-pad first. One focus language ({@link ButtonLook}): only the focused button or
 * row is filled, with the theme's focus fill; the main button rests as an accent outline. Text follows the user's text
 * size (sp).
 */
final class Ui {
    private Ui() {}

    /** The palette on screen: read by {@link #init} when a screen is built (a theme change rebuilds it). */
    static Palette P = LumenTheme.DARK;
    static int BG, BG_LOW, SURFACE, TEXT, DIM, QUIET, FOCUS, FOCUS_TEXT, ACCENT, WARN, ERROR, OK, PILL, TRACK, PROGRESS;

    static {
        use(LumenTheme.DARK);
    }

    static void init(Context c) {
        use(LumenTheme.palette(c));
    }

    /** Draw in {@code p} (a theme change: ThemeFade hands the palette to show). */
    static void use(Palette p) {
        P = p;
        BG = P.bg;
        BG_LOW = P.bgLow;
        SURFACE = P.surface;
        TEXT = P.text1;
        DIM = P.text2;
        QUIET = P.text3;
        FOCUS = P.focus;
        FOCUS_TEXT = P.onFocus;
        ACCENT = P.accentOnBg;   // the outline and text of the main button, the mark, list dots: all on the field
        WARN = P.warn;
        ERROR = P.error;
        OK = P.ok;
        PILL = P.pill;
        TRACK = P.track;
        PROGRESS = P.progress;
    }

    /**
     * The text roles of the update screens: the brand line, a screen title, body text (one size, also inside the
     * cards: the notes, the notice), a card head, hints, the notice title, button and row texts, the progress figure.
     */
    static final TextStyle BRAND = Theme.Text.LABEL,
            TITLE = Theme.Text.HEADLINE,
            BODY = Theme.Text.BODY_UPDATER,
            HEAD = Theme.Text.SECTION,
            HINT = Theme.Text.HINT,
            NOTICE_TITLE = Theme.Text.TITLE_UPDATER_NOTICE,
            BUTTON = Theme.Text.BUTTON_UPDATER,
            ROW = Theme.Text.LABEL_UPDATER_ROW,
            ROW_VALUE = Theme.Text.VALUE_UPDATER,
            FIGURE = Theme.Text.DISPLAY_UPDATER_PROGRESS;
    /** The most lines a row title takes where it wraps (no value, or stacked). */
    static final int ROW_TITLE_LINES = 3;
    /** The value under a stacked row's title (the narrow side column). */
    static final TextStyle ROW_VALUE_STACKED = Theme.Text.VALUE;

    /**
     * A theme size (design px) in real px ({@link org.lumen.ui.theme.Ui#px}). Not annotated: the scan keys helpers by
     * Class.method, and this class shares its name with the theme's Ui.
     */
    static int px(Context c, float design) {
        return org.lumen.ui.theme.Ui.px(c, design);
    }

    /** A text view at a role, in Inter, sized in sp (it follows the user's text size). */
    static TextView text(Context c, CharSequence s, TextStyle style, @ThemeColor int color) {
        TextView t = new TextView(c);
        t.setText(s);
        org.lumen.ui.theme.Ui.textSp(t, style, color);
        return t;
    }

    static GradientDrawable round(@ThemeColor int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    /** The page: the field, a little deeper at the bottom (as Setup). */
    static Drawable page() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {BG, BG_LOW});
    }

    private static final int[] FOCUSED = {android.R.attr.state_focused}, PRESSED = {android.R.attr.state_pressed},
            REST = {};

    private static int fillColor(int fill) {
        return fill == ButtonLook.FILL_FOCUS ? FOCUS : fill == ButtonLook.FILL_PILL ? PILL : Color.TRANSPARENT;
    }

    private static int textColor(int text) {
        return text == ButtonLook.TEXT_ON_FOCUS ? FOCUS_TEXT : text == ButtonLook.TEXT_ACCENT ? ACCENT : TEXT;
    }

    private static GradientDrawable face(Context c, ButtonLook.Role r, boolean focused, float radius) {
        GradientDrawable g = round(fillColor(ButtonLook.fill(r, focused)), radius);
        if (ButtonLook.outline(r, focused)) g.setStroke(px(c, Theme.Stroke.W3), ACCENT);
        return g;
    }

    /**
     * A button of the update screens ({@link ButtonLook}): the focus fill only while focused, the main button an accent
     * outline at rest, a quiet pill otherwise; {@code icon} (0 = none) a lumen-icons glyph before the label.
     */
    static TextView button(Context c, CharSequence label, ButtonLook.Role role, int icon, View.OnClickListener l) {
        TextView b = text(c, label, BUTTON, TEXT);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        int padH = px(c, Theme.Space.BUTTON_PAD_H_UPDATER_BUTTON), padV = px(c, Theme.Space.BUTTON_PAD_V_UPDATER);
        b.setPaddingRelative(padH, padV, padH, padV);
        b.setMinWidth(px(c, Theme.Size.PAGE_BUTTON_MIN_W_UPDATER));
        float r = px(c, Theme.Radius.BUTTON_UPDATER);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(FOCUSED, face(c, role, true, r));
        sl.addState(PRESSED, face(c, role, true, r));
        sl.addState(REST, face(c, role, false, r));
        b.setBackground(sl);
        ColorStateList ink = new ColorStateList(new int[][] {FOCUSED, PRESSED, REST}, new int[] {
                textColor(ButtonLook.text(role, true)), textColor(ButtonLook.text(role, true)),
                textColor(ButtonLook.text(role, false))});
        b.setTextColor(ink);
        if (icon != 0) {
            Drawable d = c.getDrawable(icon).mutate();
            int s = org.lumen.ui.theme.Ui.boxDp(c, Icons.ROW_DP);   // the width-scaled row, not an Android dp
            d.setBounds(0, 0, s, s);
            d.setTintList(ink);
            b.setCompoundDrawablesRelative(d, null, null, null);
            b.setCompoundDrawablePadding(px(c, Theme.Space.ICON_GAP));
        }
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setOnFocusChangeListener((v, f) -> lift(v, ButtonLook.lifted(f), Theme.Focus.BUTTON));
        return b;
    }

    /** The focus lift: grow to {@code scale} with a shadow (a fade only when animations are off). */
    static void lift(View v, boolean on, float scale) {
        float s = on ? scale : 1f;
        boolean reduced = org.lumen.ui.theme.Ui.reducedMotion(v.getContext());
        v.setElevation(on ? px(v.getContext(), Theme.Elevation.E14) : 0);
        v.animate().cancel();
        v.animate().scaleX(reduced ? 1f : s).scaleY(reduced ? 1f : s)
                .setDuration(on ? Theme.Motion.FOCUS_IN : Theme.Motion.FOCUS_OUT).setInterpolator(Curves.EMPHASIZED).start();
    }

    /** Settings-style row: title + value; focused, the same focus fill as a button. */
    static LinearLayout row(Context c, CharSequence title, CharSequence value, View.OnClickListener l) {
        return row(c, title, value, l, false);
    }

    /** stacked = the value goes under the title (long values in the narrow side column). */
    static LinearLayout row(Context c, CharSequence title, CharSequence value, View.OnClickListener l, boolean stacked) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        r.setGravity(stacked ? Gravity.START : Gravity.CENTER_VERTICAL);
        int ph = px(c, Theme.Space.ROW_PAD_H_UPDATER), pv = px(c, Theme.Space.ROW_PAD_V_UPDATER_ROW);
        r.setPaddingRelative(ph, pv, ph, pv);
        TextView t = text(c, title, ROW, TEXT);
        TextView v = text(c, value, ROW_VALUE, DIM);
        // a title with the row to itself (no value) or over its value (stacked) wraps: a long one is never cut at the
        // card's edge (ru "Установить с USB-накопителя" in the side column at a large text size)
        boolean wraps = stacked || value == null || value.length() == 0;
        t.setSingleLine(!wraps);
        if (wraps) t.setMaxLines(ROW_TITLE_LINES);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        r.addView(t, !wraps ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : stacked ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (stacked) {
            v.setGravity(Gravity.START);
            org.lumen.ui.theme.Ui.textSp(v, ROW_VALUE_STACKED, DIM);
            r.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            vp.setMarginStart(px(c, Theme.Space.ICON_GAP_UPDATER_ROW));
            r.addView(v, vp);
        }
        if (value == null || value.length() == 0) v.setVisibility(View.GONE);
        if (l != null) {
            float rad = px(c, Theme.Radius.ROW_UPDATER);
            StateListDrawable sl = new StateListDrawable();
            sl.addState(FOCUSED, round(FOCUS, rad));
            sl.addState(REST, round(Color.TRANSPARENT, rad));
            r.setBackground(sl);
            r.setFocusable(true);
            r.setClickable(true);
            r.setOnClickListener(l);
            r.setOnFocusChangeListener((view, f) -> {
                t.setTextColor(f ? FOCUS_TEXT : TEXT);
                v.setTextColor(f ? Palette.alpha(FOCUS_TEXT, Theme.Alpha.MUTED) : DIM);
                tintIcons(r, f ? FOCUS_TEXT : DIM);
                lift(view, f, Theme.Focus.ROW);
            });
        }
        r.setTag(v);
        return r;
    }

    private static void tintIcons(ViewGroup g, @ThemeColor int color) {
        for (int i = 0; i < g.getChildCount(); i++) {
            if (g.getChildAt(i) instanceof ImageView) ((ImageView) g.getChildAt(i)).setColorFilter(color);
        }
    }

    /** A row that opens a page: the title and a chevron at the row's end (apps/core/lumen-icons). */
    static LinearLayout link(Context c, CharSequence title, View.OnClickListener l) {
        LinearLayout r = row(c, title, null, l);   // the title takes the free width, the chevron sits at the end
        int s = org.lumen.ui.theme.Ui.boxDp(c, Icons.ROW_DP);   // the width-scaled row, not an Android dp
        ImageView chevron = Icons.view(c, R.drawable.lumen_ic_chevron_right, Icons.ROW_DP, ColorStateList.valueOf(DIM));
        chevron.setColorFilter(DIM);
        r.addView(chevron, new LinearLayout.LayoutParams(s, s));
        return r;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = px(c, Theme.Space.CARD_PAD_H_UPDATER_CARD);
        l.setPadding(p, p, p, p);
        l.setBackground(round(SURFACE, px(c, Theme.Radius.CARD_UPDATER_CARD)));
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    /** The brand line over the title: the Lumen mark and Lumen OS (the brand mark is always mixed case). */
    static LinearLayout brand(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(c);
        mark.setImageResource(R.drawable.lumen_mark_mono);
        mark.setColorFilter(ACCENT);
        int s = org.lumen.ui.theme.Ui.boxDp(c, Icons.ROW_DP);   // the width-scaled row, not an Android dp
        l.addView(mark, new LinearLayout.LayoutParams(s, s));
        TextView t = text(c, "Lumen OS", BRAND, DIM);
        LinearLayout.LayoutParams tp = wrap();
        tp.setMarginStart(px(c, Theme.Space.ICON_GAP));
        l.addView(t, tp);
        return l;
    }

    static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams lp, int l, int t, int r, int b) {
        lp.setMargins(l, t, r, b);
        lp.setMarginStart(l);
        lp.setMarginEnd(r);
        return lp;
    }

    /** Thin progress line: the theme's progress colour on a quiet track; indeterminate = a gliding segment. */
    static final class ProgressLine extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float value = -1f;
        private final RectF rect = new RectF();

        ProgressLine(Context c) {
            super(c);
            bg.setColor(TRACK);
            fg.setColor(PROGRESS);
        }

        void set(float v) {
            value = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float h = getHeight(), w = getWidth(), r = h / 2f;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            rect.set(0, 0, w, h);
            cv.drawRoundRect(rect, r, r, bg);
            if (value >= 0) {
                float f = Math.max(h, w * Math.min(1f, value));
                if (rtl) rect.set(w - f, 0, w, h); else rect.set(0, 0, f, h);
                cv.drawRoundRect(rect, r, r, fg);
            } else {
                float t = (System.currentTimeMillis() % Theme.Motion.MS1600) / (float) Theme.Motion.MS1600;
                float seg = w * 0.25f, x = -seg + (w + seg) * t;
                if (rtl) x = w - x - seg;
                rect.set(Math.max(0, x), 0, Math.min(w, x + seg), h);
                cv.drawRoundRect(rect, r, r, fg);
                postInvalidateOnAnimation();
            }
        }
    }
}
