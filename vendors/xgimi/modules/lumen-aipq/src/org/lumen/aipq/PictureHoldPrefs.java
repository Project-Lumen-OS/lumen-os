// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The app's own preferences behind PictureHold (the user's option Same contrast and DBLE everywhere and its held
 * values; nothing stored = off): one file for every projector family, nothing written outside the app.
 */
public class PictureHoldPrefs implements PictureHold.Store {
    /** The preference file of the option and its held values. */
    public static final String FILE = "lumen_picture_hold";
    protected final SharedPreferences prefs;

    public PictureHoldPrefs(Context c) {
        prefs = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    @Override public int get(String key, int none) {
        try {
            return prefs.getInt(key, none);
        } catch (ClassCastException e) {
            return none;
        }
    }

    /** A value that did not reach the disk is taken back here too, or it would be owed without having been taken. One that is taken away stays away. */
    @Override public boolean put(String key, int value) {
        boolean had = prefs.contains(key);
        int before = get(key, PictureHold.NONE);
        if (prefs.edit().putInt(key, value).commit()) return true;
        if (value != PictureHold.NONE) (had ? prefs.edit().putInt(key, before) : prefs.edit().remove(key)).apply();
        return false;
    }
}
