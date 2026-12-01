// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.MenuProfile;
import org.lumen.menu.PowerKeyChoice;

/**
 * Where the app keeps "Short press of the power key" (General, FeatureId.SETTINGS_POWER_KEY): its own preferences,
 * nothing stored until the first change, so the profile's keys.power_short (the stock power menu) holds until then.
 * The power key of every family reads {@link #choice} at each press (lumen-menu PowerPress, the gmpf and Play 6
 * PowerKey).
 */
public final class PowerKeyPrefs {
    private PowerKeyPrefs() {}

    static final String PREFS = "lumen_power_key";
    private static final KeyChoiceStore<PowerKeyChoice> STORE = new KeyChoiceStore<>(PREFS, PowerKeyChoice::of,
            c -> c.token, MenuProfile::powerShort, PowerKeyChoice.POWER_MENU);

    /** What a short press does now: the stored choice, else the profile's default. Any thread. */
    public static PowerKeyChoice choice(Context c) {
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
