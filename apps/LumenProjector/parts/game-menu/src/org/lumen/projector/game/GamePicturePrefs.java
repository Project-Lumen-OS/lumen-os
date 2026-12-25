// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The held latency levels of the removed option Allow picture mode in game mode (core {@link GamePicture}) in the app's
 * own preferences, device protected so they are there from boot; in a second file, where the user's own values of the
 * game picture lead over the game picture style ({@link #installOwn}). Nothing of the vendor is written here; the vendor
 * keeps its own per input picture mode and per mode values. Once {@link GamePicture#restore} gave every level back the
 * held levels' file is empty and nothing reads the vendor for it again.
 */
public final class GamePicturePrefs implements GamePicture.Store {
    private static final String FILE = "lumen_game_picture";
    /** Where the user's own values of the game picture lead (GamePicture.edited / styled), one key per HDMI input and signal kind. */
    private static final String FILE_OWN = "lumen_game_values";
    private final SharedPreferences prefs;

    /** App start, once, every family with a game picture driver: the store of the held levels. */
    public static void install(Context c) {
        GamePicture.install(new GamePicturePrefs(c.getApplicationContext()));
    }

    /** App start, once, the families whose vendor keeps user values of the game picture: the store of the lead. */
    public static void installOwn(Context c) {
        GamePicture.installOwn(new GamePicturePrefs(c.getApplicationContext(), FILE_OWN));
    }

    public GamePicturePrefs(Context c) {
        this(c, FILE);
    }

    private GamePicturePrefs(Context c, String file) {
        prefs = c.getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences(file, Context.MODE_PRIVATE);
    }

    @Override public int get(String key) { return prefs.getInt(key, GamePicture.NONE); }

    @Override public void put(String key, int value) {
        if (value == GamePicture.NONE) prefs.edit().remove(key).apply();
        else prefs.edit().putInt(key, value).apply();
    }

    @Override public java.util.Set<String> keys() { return new java.util.HashSet<>(prefs.getAll().keySet()); }
}
