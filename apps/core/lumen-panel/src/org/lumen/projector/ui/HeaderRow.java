// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.content.Context;
import android.view.View;

/**
 * Section header inside a page, with an optional state text on the right (stock SubTitleWithStateCellView). Not focusable. The menu draws it
 * (MenuRowFrame).
 */
public class HeaderRow extends View {
    private final CharSequence text;
    private CharSequence state = "";

    public HeaderRow(Context c, CharSequence text) {
        super(c);
        this.text = text == null ? "" : text;
        setFocusable(false);
        setWillNotDraw(false);
    }

    public CharSequence getText() { return text; }

    /** The text on the right (the picture page's signal format), "" for none. */
    public void setState(CharSequence s) {
        CharSequence n = s == null ? "" : s;
        if (n.toString().equals(state.toString())) return;
        state = n;
        invalidate();
    }

    public CharSequence getState() { return state; }
}
