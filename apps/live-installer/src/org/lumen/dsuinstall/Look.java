// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.ui.Inter;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeColor;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.Ui;

/**
 * The look of this app on the one theme (tools/theme/tokens.json, tools/theme/DESIGN.md): the 1.x dark page, rounded
 * cards, the Lumen blue accent; buttons and dialogs are lumen-ui {@link TvFocus}. Text is the system sans
 * ({@link Theme.Type#SYSTEM}): the APK carries no Inter file. Sizes are design px ({@link Ui#px}).
 */
final class Look {
    static final int BG = Theme.Color.BG_1X, CARD = Theme.Color.SURFACE_1X, CARD2 = Theme.Color.SURFACE2_1X,
            CARD3 = Theme.Color.SURFACE3_1X, TEXT = Theme.Color.TEXT_1X, DIM = Theme.Color.TEXT_DIM_1X,
            ACC = Theme.Color.LUMEN_BLUE, ACC_SOFT = Theme.Color.ACCENT_1X, OK = Theme.Color.OK_1X,
            BAD = Theme.Color.ERROR_1X, WARN = Theme.Color.CAUTION_1X;

    /** The text roles of the pages: a screen title, a card or row title, a step line, body text, lists, notes. */
    static final TextStyle TITLE = Theme.Text.HEADLINE,
            CARD_TITLE = Theme.Text.TITLE_LIVE_CARD,
            STEP = Theme.Text.TITLE_LIVE_STEP,
            BODY = Theme.Text.BODY_LIVE,
            LINE = Theme.Text.BODY_LIVE_LINE,
            LINE_TITLE = Theme.Text.BODY_STRONG_LIVE_LINE,
            ITEM = Theme.Text.LABEL_LIVE_ITEM,
            SUB = Theme.Text.CAPTION_LIVE,
            NOTE = Theme.Text.CAPTION,
            PILL = Theme.Text.BUTTON_LIVE_PILL,
            INFO = Theme.Text.BUTTON_LIVE_INFO;
    /** The text size of a page button (TvFocus draws the rest). */
    static final int BUTTON_TEXT = Theme.Text.BUTTON_LIVE.size;

    private Look() {}

    static int px(Context c, @ThemeDimen float design) { return Ui.px(c, design); }

    static GradientDrawable round(@ThemeColor int color, int radius, int stroke, @ThemeColor int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (stroke > 0) g.setStroke(stroke, strokeColor);
        return g;
    }

    static TextView text(Context c, CharSequence s, TextStyle style, @ThemeColor int color) {
        TextView t = new TextView(c);
        t.setText(s);
        style(t, style, color);
        t.setLineSpacing(0, style.lineSpacing());
        t.setIncludeFontPadding(false);
        return t;
    }

    /** A text view in a role of this app: its size, the system sans at the role's weight, its colour. */
    static void style(TextView t, TextStyle style, @ThemeColor int color) {
        size(t, style.size);
        t.setTypeface(Inter.face(Theme.Type.SYSTEM, style.weight));
        t.setTextColor(color);
    }

    /** A theme text size (design px) handed to Android in sp ({@link Ui#sp}): it follows the user's text size. */
    static void size(TextView t, @ThemeDimen int design) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(t.getContext(), design));
    }

    /** A dark rounded card, content column inside. */
    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(CARD, px(c, Theme.Radius.CARD_LIVE_FOCUS_ROW), 0, 0));
        int p = px(c, Theme.Space.CARD_PAD_H_LIVE_CARD);
        l.setPadding(p, px(c, Theme.Space.CARD_PAD_V_LIVE), p, px(c, Theme.Space.CARD_PAD_V_LIVE));
        return l;
    }

    /** A focusable row (the Google services switch): card look, accent outline and fill while focused. */
    static void focusRow(View v) {
        Context c = v.getContext();
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused},
                round(CARD2, px(c, Theme.Radius.CARD_LIVE_FOCUS_ROW), px(c, Theme.Stroke.W4), ACC));
        bg.addState(new int[0], round(CARD, px(c, Theme.Radius.CARD_LIVE_FOCUS_ROW), 0, 0));
        v.setBackground(bg);
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnFocusChangeListener((x, has) -> grow(x, has ? Theme.Focus.ROW : 1f));
    }

    /** The yes / no pill at the end of a switch row. */
    static TextView pill(Context c, String s, boolean on) {
        TextView t = text(c, s, PILL, on ? Theme.Color.WHITE : TEXT);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(on ? ACC : CARD3, px(c, Theme.Radius.BUTTON_LIVE_PILL), 0, 0));
        t.setPadding(px(c, Theme.Space.BUTTON_PAD_H_LIVE_PILL), px(c, Theme.Space.BUTTON_PAD_V), px(c, Theme.Space.BUTTON_PAD_H_LIVE_PILL), px(c, Theme.Space.BUTTON_PAD_V));
        t.setMinWidth(px(c, Theme.Size.BUTTON_MIN_W_LIVE_PILL));
        return t;
    }

    /** The round "i" (About) of the header. */
    static TextView infoButton(Context c) {
        TextView t = text(c, "i", INFO, TEXT);
        t.setGravity(Gravity.CENTER);
        StateListDrawable bg = new StateListDrawable();
        GradientDrawable f = round(ACC, px(c, Theme.Radius.BUTTON_LIVE_INFO_BUTTON), px(c, Theme.Stroke.W4), Theme.Color.WHITE);
        f.setShape(GradientDrawable.OVAL);
        GradientDrawable n = round(CARD2, px(c, Theme.Radius.BUTTON_LIVE_INFO_BUTTON), 0, 0);
        n.setShape(GradientDrawable.OVAL);
        bg.addState(new int[] {android.R.attr.state_focused}, f);
        bg.addState(new int[0], n);
        t.setBackground(bg);
        t.setFocusable(true);
        t.setClickable(true);
        t.setOnFocusChangeListener((x, has) -> grow(x, has ? Theme.Focus.INFO_BUTTON : 1f));
        return t;
    }

    private static void grow(View v, float s) {
        v.animate().scaleX(s).scaleY(s).setDuration(Theme.Motion.MS90).start();
    }
}
