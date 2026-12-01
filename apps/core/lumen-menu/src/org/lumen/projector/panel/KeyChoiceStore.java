// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.menu.MenuProfile;

import java.util.function.Function;

/**
 * Where the app keeps a remote key's choice of General (PowerKeyPrefs, GearKeyPrefs): its own preferences file, nothing
 * stored until the first change, so the profile's default holds until then. One store per key; any thread.
 */
final class KeyChoiceStore<T> {
    static final String K_SHORT = "short";

    private final String file;
    private final Function<String, T> of;
    private final Function<T, String> token;
    private final Function<MenuProfile, T> profileDefault;
    private final T fallback;
    /** The profile's default, read once (the profile is part of the APK). */
    private volatile T def;

    KeyChoiceStore(String file, Function<String, T> of, Function<T, String> token,
            Function<MenuProfile, T> profileDefault, T fallback) {
        this.file = file;
        this.of = of;
        this.token = token;
        this.profileDefault = profileDefault;
        this.fallback = fallback;
    }

    private SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(file, Context.MODE_PRIVATE);
    }

    /** The stored choice, else the profile's default; the fallback when nothing can be read. */
    T choice(Context c) {
        try {
            T stored = of.apply(prefs(c).getString(K_SHORT, null));
            if (stored != null) return stored;
            T d = def;
            if (d == null) def = d = profileDefault.apply(MenuController.profile(c));
            return d;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** The token of the choice as the menu shows it. */
    String get(Context c) {
        return token.apply(choice(c));
    }

    /** Stores a token; false for a value the setting does not take or a failed write. */
    boolean set(Context c, String t) {
        if (of.apply(t) == null) return false;
        try {
            return prefs(c).edit().putString(K_SHORT, t).commit();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
