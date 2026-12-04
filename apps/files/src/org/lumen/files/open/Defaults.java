// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.open;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The app the user picked with "Always" in Files' "Open with" list, one per group (OpenWith.group: videos, music,
 * photos, or a file type). Only Files reads it: the system's own default apps stay untouched.
 */
public final class Defaults {
    private final SharedPreferences mPrefs;

    public Defaults(Context c) {
        mPrefs = c.getSharedPreferences("open_with", Context.MODE_PRIVATE);
    }

    /** package/activity of the remembered app, or null. */
    public String get(String group) {
        return group == null ? null : mPrefs.getString(group, null);
    }

    public void put(String group, String id) {
        if (group != null) mPrefs.edit().putString(group, id).apply();
    }

    public void forget(String group) {
        if (group != null) mPrefs.edit().remove(group).apply();
    }
}
