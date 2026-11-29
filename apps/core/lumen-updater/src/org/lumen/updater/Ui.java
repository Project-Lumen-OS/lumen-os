// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.Icons;
import org.lumen.ui.Inter;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeColor;

/**
 * Small view kit of the update screens on the one theme (tools/theme/tokens.json): the 1.x dark page, D-pad first
 * (white pill = focus). Text is the system sans ({@link Theme.Type#SYSTEM}): the updater carries no Inter file.
 */
final class Ui {
    private Ui() {}

    static final int BG = Theme.Color.BG_1X, SURFACE = Theme.Color.SURFACE_1X, SURFACE2 = Theme.Color.SURFACE2_1X,
            TEXT = Theme.Color.TEXT_1X, DIM = Theme.Color.TEXT_DIM_1X, FOCUS_TEXT = Theme.Color.FOCUS_TEXT_1X,
            ACCENT = Theme.Color.ACCENT_1X, ACCENT_STRONG = Theme.Color.LUMEN_BLUE, WARN = Theme.Color.UPDATE_WARN,
            ERROR = Theme.Color.ERROR_1X, OK = Theme.Color.OK_1X;

    /**
     * The text roles of the update screens: the brand mark, a screen title, body text, a card head and its text,
     * hints, the notice card, button and row texts.
     */
    static final TextStyle BRAND = Theme.Text.LABEL,
            TITLE = Theme.Text.HEADLINE,
            BODY = Theme.Text.BODY_UPDATER,
            HEAD = Theme.Text.SECTION,
            CARD_TEXT = Theme.Text.BODY,
            HINT = Theme.Text.HINT,
            NOTICE_TITLE = Theme.Text.TITLE_UPDATER_NOTICE,
            BUTTON = Theme.Text.BUTTON_UPDATER,
            ROW = Theme.Text.LABEL_UPDATER_ROW,
            ROW_VALUE = Theme.Text.VALUE_UPDATER;
    /** The most lines a row title takes where it wraps (no value, or stacked). */
    static final int ROW_TITLE_LINES = 3;
    /** The value under a stacked row's title (the narrow side column). */
    static final int ROW_VALUE_STACKED = Theme.Text.VALUE.size;

    /**
     * A theme size (design px) in real px ({@link org.lumen.ui.theme.Ui#px}). Not annotated: the scan keys helpers by
     * Class.method, and this class shares its name with the theme's Ui.
     */
    static int px(Context c, float design) {
        return org.lumen.ui.theme.Ui.px(c, design);
    }

    static TextView text(Context c, CharSequence s, TextStyle style, @ThemeColor int color) {
        TextView t = new TextView(c);
        t.setText(s);
        size(t, style.size);
        t.setTextColor(color);
        t.setTypeface(Inter.face(Theme.Type.SYSTEM, style.weight));
        t.setLineSpacing(0, style.lineSpacing());
        return t;
    }

    /** A theme text size (design px) handed to Android in sp (lumen-ui Ui.sp): it follows the user's text size. */
    static void size(TextView t, int design) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, org.lumen.ui.theme.Ui.sp(t.getContext(), design));
    }

    static GradientDrawable round(@ThemeColor int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    /** Pill button: surface2 at rest, white pill with dark text when focused. */
    static TextView button(Context c, CharSequence label, boolean primary, View.OnClickListener l) {
        TextView b = text(c, label, BUTTON, TEXT);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        int padH = px(c, Theme.Space.BUTTON_PAD_H_UPDATER_BUTTON), padV = px(c, Theme.Space.BUTTON_PAD_V_UPDATER);
        b.setPadding(padH, padV, padH, padV);
        b.setMinWidth(px(c, Theme.Size.PAGE_BUTTON_MIN_W_UPDATER));
        StateListDrawable sl = new StateListDrawable();
        float r = px(c, Theme.Radius.BUTTON_UPDATER);
        sl.addState(new int[] {android.R.attr.state_focused}, round(TEXT, r));
        sl.addState(new int[] {android.R.attr.state_pressed}, round(TEXT, r));
        sl.addState(new int[0], round(primary ? ACCENT_STRONG : SURFACE2, r));
        b.setBackground(sl);
        b.setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[] {FOCUS_TEXT, FOCUS_TEXT, TEXT}));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setOnFocusChangeListener((v, f) -> {
            float s = f ? Theme.Focus.TV_BUTTON : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(Theme.Motion.MS120).start();
        });
        return b;
    }

    /** Settings-style row: title + value, white pill when focused. */
    static LinearLayout row(Context c, CharSequence title, CharSequence value, View.OnClickListener l) {
        return row(c, title, value, l, false);
    }

    /** stacked = the value goes under the title (long values in the narrow side column). */
    static LinearLayout row(Context c, CharSequence title, CharSequence value, View.OnClickListener l, boolean stacked) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        r.setGravity(stacked ? Gravity.START : Gravity.CENTER_VERTICAL);
        int ph = px(c, Theme.Space.ROW_PAD_H_UPDATER), pv = px(c, Theme.Space.ROW_PAD_V_UPDATER_ROW);
        r.setPadding(ph, pv, ph, pv);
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
            size(v, ROW_VALUE_STACKED);
            r.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            vp.setMarginStart(px(c, Theme.Space.ICON_GAP_UPDATER_ROW));
            r.addView(v, vp);
        }
        if (value == null || value.length() == 0) v.setVisibility(View.GONE);
        StateListDrawable sl = new StateListDrawable();
        float rad = px(c, Theme.Radius.ROW_UPDATER);
        sl.addState(new int[] {android.R.attr.state_focused}, round(TEXT, rad));
        sl.addState(new int[0], round(Color.TRANSPARENT, rad));
        r.setBackground(sl);
        if (l != null) {
            r.setFocusable(true);
            r.setClickable(true);
            r.setOnClickListener(l);
            r.setOnFocusChangeListener((view, f) -> {
                t.setTextColor(f ? FOCUS_TEXT : TEXT);
                v.setTextColor(f ? FOCUS_TEXT : DIM);
            });
        }
        r.setTag(v);
        return r;
    }

    /** A row that opens a page: the title and a chevron at the row's end (apps/core/lumen-icons). */
    static LinearLayout link(Context c, CharSequence title, View.OnClickListener l) {
        LinearLayout r = row(c, title, null, l);   // the title takes the free width, the chevron sits at the end
        int s = Icons.px(c, Icons.ROW_DP);
        r.addView(Icons.view(c, R.drawable.lumen_ic_chevron_right, Icons.ROW_DP, Icons.tint(DIM, FOCUS_TEXT, DIM)),
                new LinearLayout.LayoutParams(s, s));
        return r;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = px(c, Theme.Space.CARD_PAD_H_UPDATER_CARD);
        l.setPadding(p, p, p, p);
        l.setBackground(round(SURFACE, px(c, Theme.Radius.CARD_UPDATER_CARD)));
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
        return lp;
    }

    /** Thin progress line: accent on surface2; indeterminate = a gliding segment. */
    static final class ProgressLine extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float value = -1f;
        private final RectF rect = new RectF();

        ProgressLine(Context c) {
            super(c);
            bg.setColor(SURFACE2);
            fg.setColor(ACCENT);
        }

        void set(float v) {
            value = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float h = getHeight(), w = getWidth(), r = h / 2f;
            rect.set(0, 0, w, h);
            cv.drawRoundRect(rect, r, r, bg);
            if (value >= 0) {
                rect.set(0, 0, Math.max(h, w * Math.min(1f, value)), h);
                cv.drawRoundRect(rect, r, r, fg);
            } else {
                float t = (System.currentTimeMillis() % Theme.Motion.MS1600) / (float) Theme.Motion.MS1600;
                float seg = w * 0.25f, x = -seg + (w + seg) * t;
                rect.set(Math.max(0, x), 0, Math.min(w, x + seg), h);
                cv.drawRoundRect(rect, r, r, fg);
                postInvalidateOnAnimation();
            }
        }
    }
}
