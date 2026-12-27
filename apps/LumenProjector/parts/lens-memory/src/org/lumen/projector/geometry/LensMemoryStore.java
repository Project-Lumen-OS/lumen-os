// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.content.Context;
import android.content.SharedPreferences;

/** Lumen's own copies of the stored lens positions and their option "restore without autofocus", in one file of the app. The list itself stays the vendor's. */
public final class LensMemoryStore implements LensMemory.Store {
    /** Projectors have it: the name never changes. */
    private static final String FILE = "lumen_lens_memory";

    private final SharedPreferences values;

    public LensMemoryStore(Context app) { this.values = app.getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    @Override public String get(String key) { return values.getString(key, null); }

    @Override public void put(String key, String value) {
        if (value == null) values.edit().remove(key).apply();
        else values.edit().putString(key, value).apply();
    }
}
