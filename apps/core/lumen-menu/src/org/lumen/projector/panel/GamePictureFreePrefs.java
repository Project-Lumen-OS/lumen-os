// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.menu.GamePictureOption;

/**
 * Where the app keeps "Allow picture mode in game mode" (Game, FeatureId.GAME_PICTURE_FREE): its own preferences, device
 * protected so the game drivers read it from boot; off until the user turns it on (stock). {@link #install} at the app's
 * start hands the value to the shared rule (GamePictureOption) on every family.
 */
public final class GamePictureFreePrefs {
    private GamePictureFreePrefs() {}

    static final String PREFS = "lumen_game_picture_free", KEY = "on";

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** App start, once: the shared rule reads the option from here. */
    public static void install(Context c) {
        final SharedPreferences p = prefs(c);
        GamePictureOption.install(() -> p.getBoolean(KEY, false));
    }

    /** The option as the menu shows it: "on" / "off". */
    static String get(Context c) {
        return prefs(c).getBoolean(KEY, false) ? "on" : "off";
    }

    /** Stores the option; false for a value other than on / off or a failed write. */
    static boolean set(Context c, String token) {
        if (!"on".equals(token) && !"off".equals(token)) return false;
        return prefs(c).edit().putBoolean(KEY, "on".equals(token)).commit();
    }
}
