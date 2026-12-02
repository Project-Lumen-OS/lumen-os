// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.function.BooleanSupplier;

/**
 * The Lumen option "Allow picture mode in game mode" (row game.picture_free, the menu's own setting; off = stock): with it
 * on, the picture mode list opens while the game mode runs ({@link PictureSettingsRule#gamePictureMode}) and the
 * family's game driver keeps the pick for the game mode with the settings that add frames of delay off (LumenProjector
 * core game/GamePicture). The app installs where the value lives (GamePictureFreePrefs) at its start; before that, and
 * in plain host code, it reads off. Any thread.
 */
public final class GamePictureOption {
    private GamePictureOption() {}

    private static volatile BooleanSupplier sOn;

    /** App start: where the option is read (null: off). */
    public static void install(BooleanSupplier on) { sOn = on; }

    /** True when the user turned the option on. */
    public static boolean on() {
        BooleanSupplier s = sOn;
        return s != null && s.getAsBoolean();
    }
}
