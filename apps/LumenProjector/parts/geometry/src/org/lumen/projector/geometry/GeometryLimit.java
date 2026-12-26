// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.projector.game.GameState;

import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * What the hardware does not correct, and so what keeps the picture where it is: the one rule before an auto keystone, the four corners, the
 * zoom, the shift and the rotation, on every projector and for whoever asks (the menu, a key, the voice, the network). It is the list that the
 * stock of every XGIMI projector has for these five (common.json autoKeystone, manualKeystone, pictureZoom, zoomDisplacement, screenRotation):
 * a game at top speed first, where the picture goes past the engine that bends it, then 3D. The stock has no rule for the reset of the
 * keystone, nor for "Fit to screen now".
 *
 * <p>An adapter says what its vendor answers now ({@link Vendor}) and has the words of the refusal. Plain Java, the vendor's thread.
 */
public enum GeometryLimit {
    NONE, TOP_SPEED, THREE_D;

    /** getPictureMode: the picture that the vendor's own game mode sets. */
    public static final int PICTURE_GAME = 4;

    /** The vendor's values of this moment. What it does not answer is null. */
    public interface Vendor {
        /** getGameModeOption. */
        Integer speed();

        /** HDMI is on screen. The speed keeps its last value on every other source, where no game runs. */
        default boolean hdmi() { return true; }

        /** getGameModeProp: the game mode runs. Null, nobody knows, counts as a game. */
        Boolean game(int speed);

        /** getPictureMode, asked where the game mode says that it is off. */
        Integer picture();

        /** The picture is a 3D one, and this projector does not correct such a picture. */
        default boolean threeD() { return false; }
    }

    /** The first that holds. A speed that was not read refuses nothing. */
    public static GeometryLimit now(Vendor v) {
        Integer speed = v.speed();
        if (speed != null && GameState.topSpeed(speed) && v.hdmi() && holds(v.game(speed), v::picture)) return TOP_SPEED;
        return v.threeD() ? THREE_D : NONE;
    }

    /** The stock's isGameKeystoneMutex over values that are read already. */
    public static boolean topSpeed(Integer speed, boolean hdmi, Boolean game, Integer picture) {
        return speed != null && GameState.topSpeed(speed) && hdmi && holds(game, () -> picture);
    }

    private static boolean holds(Boolean game, Supplier<Integer> picture) {
        if (!Boolean.FALSE.equals(game)) return true;
        Integer mode = picture.get();
        return mode != null && mode == PICTURE_GAME;
    }

    /** One answer of the vendor, null when it gives none. */
    public static <T> T read(Callable<T> call) {
        try {
            return call.call();
        } catch (Exception e) {
            return null;
        }
    }
}
