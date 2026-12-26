// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.Icons;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

/** The round buttons of Files, an icon and a word: those at the top of the screen, and the lower ones of the bottom line. */
final class Pills {
    private Pills() {}

    /** At the end of the row at the top. */
    static Box top(LinearLayout row, int icon, CharSequence label, Runnable then) {
        Box b = pill(row.getContext(), icon, label, 28, 28, Theme.Space.BUTTON_PAD_H_FILES_PILL, Theme.Space.BUTTON_PAD_H_FILES_PILL_END, Theme.Space.ICON_GAP_FILES_PILL);
        return add(row, b, 56, then);
    }

    /** At the end of the bottom line. */
    static Box bottom(LinearLayout row, int icon, CharSequence label, Runnable then) {
        Box b = pill(row.getContext(), icon, label, 26, 26, Theme.Space.BUTTON_PAD_H_FILES_BAR_PILL, Theme.Space.BUTTON_PAD_H_FILES_BAR_PILL_END,
                Theme.Space.ICON_GAP_FILES_BAR_PILL);
        return add(row, b, 52, then);
    }

    /** The word on a pill. */
    static TextView label(Box pill) {
        return (TextView) pill.getChildAt(1);
    }

    private static Box pill(Context c, int icon, CharSequence label, int radius, int iconSize, int padStart, int padEnd, int gap) {
        Palette p = Ui.P;
        Box b = new Box(c);
        b.radius = radius;
        b.lift = 1.05f;
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(Ui.px(padStart), 0, Ui.px(padEnd), 0);
        b.addView(b.inked(Icons.view(c, icon, 24)), new LinearLayout.LayoutParams(Ui.px(iconSize), Ui.px(iconSize)));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
        l.setMarginStart(Ui.px(gap));
        b.addView(b.inked(Ui.line(c, label, Theme.Text.LABEL, p.text1)), l);
        b.look(p.surface, p.focus, p.text1, p.onFocus);
        return b;
    }

    private static Box add(LinearLayout row, Box b, int height, Runnable then) {
        b.setOnClickListener(v -> then.run());
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, Ui.px(height));
        l.setMarginStart(Ui.px(Theme.Space.ITEM_GAP));
        row.addView(b, l);
        return b;
    }
}
