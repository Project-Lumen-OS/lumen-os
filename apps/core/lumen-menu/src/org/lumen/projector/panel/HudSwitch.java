// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Where the app keeps "Picture HUD" (professional settings, FeatureId.PICTURE_HUD; 2026-12-15, a tester on
 * beta25): Lumen Core's one line over the picture (signal type, APL, P99.5, light level, the modules' fields;
 * the design notes). Its own preferences, device protected; off until the user turns it
 * on (stock has no HUD). Lumen Core reads it at its start and follows every write of the row (FeatureWatch).
 */
public final class HudSwitch {
    private HudSwitch() {}

    static final String PREFS = "lumen_picture_hud", KEY = "on";

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The stored switch; off when never set (empty settings = off). */
    public static boolean on(Context c) {
        return prefs(c).getBoolean(KEY, false);
    }

    /** The option as the menu shows it: "on" / "off". */
    static String get(Context c) {
        return on(c) ? "on" : "off";
    }

    /** Stores the option; false for a value other than on / off or a failed write. */
    static boolean set(Context c, String token) {
        if (!"on".equals(token) && !"off".equals(token)) return false;
        return prefs(c).edit().putBoolean(KEY, "on".equals(token)).commit();
    }
}
