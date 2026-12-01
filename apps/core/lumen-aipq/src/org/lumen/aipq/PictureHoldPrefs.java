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

    @Override public boolean put(String key, int value) {
        return prefs.edit().putInt(key, value).commit();
    }
}
