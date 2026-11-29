// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;
import org.lumen.ui.theme.Ui;
import org.lumen.ui.theme.Theme;

/**
 * The parental screens' look: Lumen's warm night page of the theme (Theme.Color.PARENTAL_BG, NIGHT_*), cream focus,
 * rows in the Android TV settings shape. Sizes are theme design px ({@link Ui#px}), text a theme size in Inter.
 */
final class Look {
    static final int BG = Color.PARENTAL_BG, CARD = Color.NIGHT_CARD, TEXT = Color.NIGHT_TEXT, SUB = Color.NIGHT_SUB,
            FOCUS = Color.NIGHT_FOCUS, FOCUS_TEXT = Color.NIGHT_ON_FOCUS;
    /** The page title (PIN), the rest title, the hint and rest lines, a button. */
    static final TextStyle TITLE = Theme.Text.HEADLINE, REST_TITLE = Theme.Text.HEADLINE,
            HINT = Theme.Text.HINT, LINE = Theme.Text.BODY, BUTTON = Theme.Text.BUTTON;

    private Look() {}

    /**
     * A text in a theme text role and colour. The size is handed to Android in sp (the role's real px over the density),
     * so the user's text size scales it as before, non-linearly for big text since Android 14.
     */
    static TextView text(Context c, CharSequence s, TextStyle style, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        Ui.textSp(t, style, color);
        return t;
    }

    /** A pill button of a dialog screen. */
    static TextView button(Context c, CharSequence s) {
        TextView b = text(c, s, BUTTON, TEXT);
        b.setFocusable(true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.px(c, Space.BUTTON_PAD_H_PARENTAL), Ui.px(c, Space.BUTTON_PAD_V_PARENTAL), Ui.px(c, Space.BUTTON_PAD_H_PARENTAL), Ui.px(c, Space.BUTTON_PAD_V_PARENTAL));
        View.OnFocusChangeListener l = (v, f) -> {
            b.setBackground(TvFocus.card(f ? FOCUS : CARD, Ui.px(c, Radius.BUTTON_PARENTAL), 0));
            b.setTextColor(f ? FOCUS_TEXT : TEXT);
        };
        b.setOnFocusChangeListener(l);
        l.onFocusChange(b, false);
        return b;
    }
}
