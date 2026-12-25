// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/** The game mode Off, On and Auto in the order of the stock (gmuiapi DisplayManager.setGameMode), the same on every projector. */
public final class GameSwitch {
    private GameSwitch() {}

    /**
     * Sets {@code mode} (GameState.OFF .. AUTO) for the input on the window; the caller has checked that it is an HDMI one. Off = type
     * Manual, state off; On = the speed that the vendor has sent again, type Manual, state on; Auto = the type alone. HAL thread.
     * False: the vendor said no to one of them.
     */
    public static boolean set(GameHal h, int mode) throws Exception {
        switch (mode) {
            case GameState.OFF: {
                boolean ok = h.gameTypeSet(false);
                return ok & h.gameStateSet(false);
            }
            case GameState.ON: {
                int speed = h.gameOption();
                if (GameState.isSpeed(speed)) h.gameOptionSet(speed);
                boolean ok = h.gameTypeSet(false);
                return ok & h.gameStateSet(true);
            }
            case GameState.AUTO:
                return h.gameTypeSet(true);
            default:
                throw new IllegalArgumentException("game mode " + mode);
        }
    }
}
