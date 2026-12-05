// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import android.content.Context;
import android.graphics.Typeface;

/** Host stub of lumen-ui Inter: the Typeface stub (Inter through Java2D), bold from SEMIBOLD up as the device draws it. */
public final class Inter {
    private Inter() {}

    public static Typeface of(Context c, int weight, float designSize) {
        return weight >= 600 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }
}
