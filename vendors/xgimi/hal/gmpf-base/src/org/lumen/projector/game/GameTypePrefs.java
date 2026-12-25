// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The per input flag of core {@link GameTypeAuto} in the app's own preferences, device protected so it is there from
 * boot: per HDMI input whether its one-time move to Auto is behind it, and its refused tries. Missing = the move still
 * waits (the first start of a build that has it, an update and a fresh install alike). Nothing of the vendor is here.
 */
public final class GameTypePrefs implements GameTypeAuto.Store {
    private static final String FILE = "lumen_game_type", DONE = "auto_done_", TRIES = "auto_tries_";
    private final SharedPreferences prefs;

    public GameTypePrefs(Context c) {
        prefs = c.getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    @Override public boolean done(int port) { return prefs.getBoolean(DONE + port, false); }

    @Override public int tries(int port) { return prefs.getInt(TRIES + port, 0); }

    @Override public void save(int port, boolean done, int tries) {
        prefs.edit().putBoolean(DONE + port, done).putInt(TRIES + port, tries).apply();
    }
}
