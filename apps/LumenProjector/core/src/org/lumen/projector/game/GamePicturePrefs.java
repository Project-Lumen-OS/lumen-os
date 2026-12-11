// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The game mode's picture mode picks and the held latency levels (core {@link GamePicture}) in the app's own
 * preferences, device protected so they are there from boot. Nothing of the vendor is written here; the vendor keeps
 * its own per input picture mode and per mode values.
 */
public final class GamePicturePrefs implements GamePicture.Store {
    private static final String FILE = "lumen_game_picture";
    private final SharedPreferences prefs;

    /**
     * App start, once, every family with a game picture driver: the store, and the toast that tells a pick costs the
     * vendor's low latency processing (GamePicture.Notice; it fires only where the family proves that).
     */
    public static void install(Context c) {
        final Context app = c.getApplicationContext();
        GamePicture.install(new GamePicturePrefs(app));
        GamePicture.notice(() -> org.lumen.projector.Ui.toastLong(app, org.lumen.projector.R.string.game_picture_lag));
    }

    public GamePicturePrefs(Context c) {
        prefs = c.getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    @Override public int get(String key) { return prefs.getInt(key, GamePicture.NONE); }

    @Override public void put(String key, int value) {
        if (value == GamePicture.NONE) prefs.edit().remove(key).apply();
        else prefs.edit().putInt(key, value).apply();
    }

    @Override public java.util.Set<String> keys() { return new java.util.HashSet<>(prefs.getAll().keySet()); }
}
