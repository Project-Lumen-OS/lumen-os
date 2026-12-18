// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

/**
 * The preferences file of the removed Lumen option Allow picture mode in game mode (row game.picture_free): on every
 * family the vendor runs its low latency game processing only in its own game picture, so a picture mode picked in game
 * mode left the game processing (LumenProjector core game/GamePicture). {@link #forget} at the app's start deletes the
 * old value, so nothing of the option stays on the unit; the held latency levels come back through core GamePicture.
 */
public final class GamePictureFreePrefs {
    private GamePictureFreePrefs() {}

    static final String PREFS = "lumen_game_picture_free";

    /** App start, once: the old option's file goes (device protected storage, as it was written). */
    public static void forget(Context c) {
        c.getApplicationContext().createDeviceProtectedStorageContext().deleteSharedPreferences(PREFS);
    }
}
