// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.widget.FrameLayout;

import org.lumen.home.ui.Theme;

/** Where the parts of the start page stand, in design px of the 1920x1080 screen. */
final class Place {
    private Place() {}

    /** All of the parent. */
    static FrameLayout.LayoutParams all() {
        return new FrameLayout.LayoutParams(-1, -1);
    }

    /** At {@code x} from the start and {@code y} from the top; the sizes are real px, or -1 (all) and -2 (what it needs). */
    static FrameLayout.LayoutParams at(int w, int h, int x, int y) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.setMarginStart(Theme.px(x));
        lp.topMargin = Theme.px(y);
        return lp;
    }
}
