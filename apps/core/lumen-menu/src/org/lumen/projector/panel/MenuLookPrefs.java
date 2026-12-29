// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuLook;

/** Where the app keeps the menu's look (MenuLook): its own preferences, nothing stored until the first change. */
final class MenuLookPrefs {
    private MenuLookPrefs() {}

    static final String PREFS = "lumen_menu_look", K_SIDE = "side", K_DENSITY = "density", K_ARROWS = "arrows";

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String key(FeatureId f) {
        return f == FeatureId.SETTINGS_MENU_SIDE ? K_SIDE : f == FeatureId.SETTINGS_MENU_ARROWS ? K_ARROWS : K_DENSITY;
    }

    /** The token of settings.menu_side, settings.menu_density or settings.menu_arrows as stored, the default when nothing is or it cannot be read. */
    static String get(Context c, FeatureId f) {
        String stored = null;
        try {
            stored = prefs(c).getString(key(f), null);
        } catch (RuntimeException e) {
            Log.w(MenuController.TAG, "the look of the menu: " + e);
        }
        if (f == FeatureId.SETTINGS_MENU_ARROWS) return MenuLook.arrows(stored);
        return f == FeatureId.SETTINGS_MENU_SIDE ? MenuLook.side(stored, rtl(c)) : MenuLook.density(stored);
    }

    /** True in a right-to-left language (Arabic, Hebrew, Persian): the default side is then the right one. */
    private static boolean rtl(Context c) {
        return c.getResources().getConfiguration().getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_RTL;
    }

    /** Stores a token of {@code f}; false for a value the setting does not take or a failed write. */
    static boolean set(Context c, FeatureId f, String value) {
        if (!f.choices.has(value)) return false;
        try {
            return prefs(c).edit().putString(key(f), value).commit();
        } catch (RuntimeException e) {
            return false;
        }
    }

    static boolean right(Context c) { return MenuLook.right(get(c, FeatureId.SETTINGS_MENU_SIDE)); }

    /** LEFT and RIGHT change a value only once OK has taken its row. */
    static boolean afterOk(Context c) { return MenuLook.AFTER_OK.equals(get(c, FeatureId.SETTINGS_MENU_ARROWS)); }

    static float scale(Context c) { return MenuLook.scale(get(c, FeatureId.SETTINGS_MENU_DENSITY)); }
}
