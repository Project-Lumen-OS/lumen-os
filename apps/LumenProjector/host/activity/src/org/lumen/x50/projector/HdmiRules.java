// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.projector.game.GameState;

/**
 * The HDMI input and game mode decisions of the MT9681 projectors with their stock values, and the paths the vendor's audio
 * output call takes. Plain Java, no HAL access.
 */
final class HdmiRules {
    private HdmiRules() {}

    /** The values AUDIO 2 setAudioOutput may carry (Gmpf refuses every other byte). */
    static boolean isStockPath(int p) {
        return p == HdmiHal.PATH_SPEAKER || p == HdmiHal.PATH_SPDIF || p == HdmiHal.PATH_ARC || p == HdmiHal.PATH_BT || p == HdmiHal.PATH_WIRED
                || p == HdmiHal.PATH_USB || p == HdmiHal.PATH_SWITCHING;
    }

    // ------------------------------------------------------------------ HDMI
    /** tvinput port (TV input hardware hdmi_port 1..3) -> vendor source of TV 3 / 4; -1 for a port the X50 lacks. */
    static int sourceOfPort(int port) {
        return port >= HdmiHal.SOURCE_HDMI1 && port <= HdmiHal.SOURCE_HDMI3 ? port : -1;
    }

    /** TV 4 reads an HDMI input (1..3): the HDMI-only rows (EDID, range, game mode) may act. */
    static boolean isHdmi(int source) {
        return source >= HdmiHal.SOURCE_HDMI1 && source <= HdmiHal.SOURCE_HDMI3;
    }

    /** The port to show: the latest opened one when tvinput still shows it, else the first; -1 for none. */
    static int pickPort(int[] ports, int last) {
        if (ports == null || ports.length == 0) return -1;
        for (int p : ports) if (p == last) return p;
        return ports[0];
    }

    static int rangeStep(int read, int dir) {
        int r = read < HdmiHal.RANGE_AUTO || read > HdmiHal.RANGE_LIMITED ? HdmiHal.RANGE_AUTO : read;
        return (r + (dir < 0 ? 2 : 1)) % 3;
    }

    /** The next Game mode row (GameState OFF, ON, AUTO) in {@code dir}. */
    static int gameStep(int read, int dir) {
        int r = read < GameState.OFF || read > GameState.AUTO ? GameState.OFF : read;
        return (r + (dir < 0 ? 2 : 1)) % 3;
    }

    /**
     * Whether the ALLM row is on screen for game mode LEVEL: only in Auto. Stock newsettings PictureFactory hides the
     * "switch when" choices (game_enhance_mode_switch_game_content / _device) for game mode 0 and 1, and the vendor's
     * getAllmEnableState (TV 130) answers false for any game type but auto ("gameType:%d(not auto), return false").
     */
    static boolean allmShown(int level) {
        return level == GameState.AUTO;
    }

    /**
     * Whether the game speed row (stock level title, image_mode_game_basic / _low_latency) is on screen for game mode
     * LEVEL: only On. Stock newsettings PictureFactory.handleGameModeState (supportGameModeIndependence) hides the three
     * nodes for game mode 0, shows them for 1, and for 2 (Auto) hides them when FeatureUtils.isGameMode4
     * (display_gamemode_version 3 in the feature.xml of every X50 / TITAN / RS30 / MIRA model of the 1.3.38 image).
     */
    static boolean speedShown(int level) {
        return level == GameState.ON;
    }
}
