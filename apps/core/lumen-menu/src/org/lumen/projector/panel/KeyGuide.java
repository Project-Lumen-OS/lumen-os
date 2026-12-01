// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.projector.ui.Theme;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Ui;

/**
 * One row of key hints in the stock zoom screen's look (newsettings GuideZoomMoveView: per key a 48 px round cap, 8 px,
 * a short word in 28 px at 50 % white, 48 px between the hints). The row follows the reading order: in Arabic the
 * first hint stands on the right and each word on the left of its cap.
 */
public final class KeyGuide extends LinearLayout {
    static final float CAP = 48f, GAP = Space.ICON_GAP_KEY_GUIDE, BETWEEN = Space.ITEM_GAP_KEY_GUIDE;
    static final TextStyle TEXT = org.lumen.ui.theme.Theme.Text.HINT_KEY_GUIDE;
    static final int COLOUR = Theme.TEXT_FAINT;

    private final StringBuilder said = new StringBuilder();

    public KeyGuide(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(false);
    }

    /** The hints, each a key ({@link KeyCap} OK, HOLD_OK, LEFT_RIGHT, ARROWS, MENU) and its word. */
    public void set(int[] keys, CharSequence[] words) {
        removeAllViews();
        said.setLength(0);
        Context c = getContext();
        for (int i = 0; i < keys.length; i++) {
            LinearLayout item = new LinearLayout(c);
            item.setOrientation(HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            ImageView cap = new ImageView(c);
            cap.setImageDrawable(new KeyCap(c, keys[i], COLOUR));
            int side = Theme.px(c, CAP);
            item.addView(cap, new LayoutParams(side, side));
            TextView word = new TextView(c);
            word.setText(words[i]);
            Ui.text(word, TEXT, COLOUR);
            word.setSingleLine(true);
            word.setIncludeFontPadding(false);
            LayoutParams wl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            wl.setMarginStart(Theme.px(c, GAP));
            item.addView(word, wl);
            LayoutParams il = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            if (i > 0) il.setMarginStart(Theme.px(c, BETWEEN));
            addView(item, il);
            said.append(i > 0 ? " | " : "").append(KeyCap.name(keys[i])).append(' ').append(words[i]);
        }
    }

    /** The row as text (\"HOLD_OK Position | LEFT_RIGHT Zoom | ...\"), for logs and the emulator walk. */
    public String said() { return said.toString(); }
}
