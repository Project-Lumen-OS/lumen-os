// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import android.content.Context;
import android.graphics.Typeface;

import org.lumen.ui.Inter;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;

/**
 * Lumen type for the screensaver: Inter, the one face of the theme. The big clock is thin like Home's calm clock
 * (Weight.CLOCK), the date and caption regular. (Prata and Onest are no longer shipped: the clock fell back to the
 * system serif.)
 */
final class SkyFonts {
    private SkyFonts() {}

    static Typeface display(Context c) {
        return Inter.of(c, Weight.CLOCK, Type.CLOCK);
    }

    static Typeface ui(Context c) {
        return Inter.of(c, Weight.REGULAR, Type.T28);
    }
}
