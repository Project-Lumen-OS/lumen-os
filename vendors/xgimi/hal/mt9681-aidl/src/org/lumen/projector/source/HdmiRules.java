// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.HdmiGmpf;

/**
 * The HDMI input and game mode decisions of the MT9681 projectors with their stock values. Plain Java, no HAL access.
 */
public final class HdmiRules {
    private HdmiRules() {}

    /** tvinput port (TV input hardware hdmi_port 1..3) -> vendor source of TV 3 / 4; -1 for a port that no model has. */
    static int sourceOfPort(int port) {
        return port >= HdmiGmpf.SOURCE_HDMI1 && port <= HdmiGmpf.SOURCE_HDMI3 ? port : -1;
    }

    /** TV 4 reads an HDMI input (1..3): the HDMI-only rows (EDID, range, game mode) may act. */
    public static boolean isHdmi(int source) {
        return source >= HdmiGmpf.SOURCE_HDMI1 && source <= HdmiGmpf.SOURCE_HDMI3;
    }

    /**
     * Whether the ALLM row is on screen for game mode LEVEL: only in Auto. Stock newsettings PictureFactory hides the
     * "switch when" choices (game_enhance_mode_switch_game_content / _device) for game mode 0 and 1, and the vendor's
     * getAllmEnableState (TV 130) answers false for any game type but auto ("gameType:%d(not auto), return false").
     */
    public static boolean allmShown(int level) {
        return level == GameState.AUTO;
    }

    /**
     * Whether the game speed row (stock level title, image_mode_game_basic / _low_latency) is on screen for game mode
     * LEVEL: only On. Stock newsettings PictureFactory.handleGameModeState (supportGameModeIndependence) hides the three
     * nodes for game mode 0, shows them for 1, and for 2 (Auto) hides them when FeatureUtils.isGameMode4
     * (display_gamemode_version 3 in the feature.xml of every X50 / TITAN / RS30 / MIRA model of the 1.3.38 image).
     */
    public static boolean speedShown(int level) {
        return level == GameState.ON;
    }
}
