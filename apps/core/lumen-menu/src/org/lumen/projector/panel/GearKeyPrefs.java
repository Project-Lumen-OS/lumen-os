// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.GearKeyChoice;
import org.lumen.menu.MenuProfile;

/**
 * Where the app keeps "Short press of the settings button" (General, FeatureId.SETTINGS_GEAR_KEY): its own preferences,
 * nothing stored until the first change, so the profile's keys.gear_short (the model's stock: Picture on TITAN, else
 * the quick menu) holds until then. The menu reads {@link #choice} at each short press (MenuController.onGearShort), on every family.
 */
public final class GearKeyPrefs {
    private GearKeyPrefs() {}

    static final String PREFS = "lumen_gear_key";
    private static final KeyChoiceStore<GearKeyChoice> STORE = new KeyChoiceStore<>(PREFS, GearKeyChoice::of,
            c -> c.token, MenuProfile::gearShortChoice, GearKeyChoice.QUICK_MENU);

    /** What a short press opens now: the stored choice, else the profile's default. Any thread. */
    public static GearKeyChoice choice(Context c) {
        return STORE.choice(c);
    }

    /** The token of the setting as the menu shows it. */
    static String get(Context c) {
        return STORE.get(c);
    }

    /** Stores a token; false for a value the setting does not take or a failed write. */
    static boolean set(Context c, String token) {
        return STORE.set(c, token);
    }
}
