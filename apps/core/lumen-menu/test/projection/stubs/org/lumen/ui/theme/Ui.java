// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

import android.content.Context;

/** Host stub of the theme's Ui: design px times -Dtip.scale (1 = a 1920 px wide screen). */
public final class Ui {
    static final float SCALE = Float.parseFloat(System.getProperty("tip.scale", "1"));

    private Ui() {}

    public static float scale(Context c) { return SCALE; }

    public static int px(Context c, float design) { return Math.round(design * SCALE); }

    public static float pxf(Context c, float design) { return design * SCALE; }
}
