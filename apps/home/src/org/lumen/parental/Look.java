// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import android.content.Context;
import android.widget.TextView;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Ui;
import org.lumen.ui.theme.Theme;

/**
 * The parental screens' look: Lumen's warm night page of the theme (Theme.Color.PARENTAL_BG, NIGHT_*), cream focus,
 * rows in the Android TV settings shape. Sizes are theme design px ({@link Ui#px}), text a theme size in Inter.
 */
final class Look {
    static final int BG = Color.PARENTAL_BG, CARD = Color.NIGHT_CARD, TEXT = Color.NIGHT_TEXT, SUB = Color.NIGHT_SUB,
            FOCUS = Color.NIGHT_FOCUS;
    /** The page title (PIN), the rest title, the hint and rest lines. */
    static final TextStyle TITLE = Theme.Text.HEADLINE, REST_TITLE = Theme.Text.HEADLINE,
            HINT = Theme.Text.HINT, LINE = Theme.Text.BODY;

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

    /** A button of these pages. */
    static PillButton button(Context c, CharSequence s) {
        return new PillButton(c, LumenTheme.DARK, s, PillButton.Role.SECONDARY, 1.2f); // theme: few buttons on an empty page
    }
}
