// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The game mode's HDR pick (core {@link GameHdr}) in the app's own preferences, device protected so it is there from
 * boot: one value (off, tone mapping, HGiG), none until the user picks one in a game. Nothing of the vendor is written
 * here; the vendor keeps its own per picture mode values.
 */
public final class GameHdrPrefs implements GameHdr.Store {
    private static final String FILE = "lumen_game_hdr", KEY = "pick";
    private final SharedPreferences prefs;

    public GameHdrPrefs(Context c) {
        prefs = c.getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    @Override public int load() { return prefs.getInt(KEY, GameHdr.NONE); }

    @Override public void save(int mode) { prefs.edit().putInt(KEY, mode).apply(); }
}
