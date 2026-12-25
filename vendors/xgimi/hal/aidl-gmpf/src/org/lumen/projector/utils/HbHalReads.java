// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.utils;

import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;

/** HB HAL reads the menu sections check right before a write (HAL thread); a failed read is null or false. */
public final class HbHalReads {
    private HbHalReads() {}

    /** Top-speed game mode running (77 top speed and 148 state on), stock gameModeFast. */
    public static boolean topSpeedGame(GmpfClient g, Gmpf2Client g2) {
        try {
            GameModeOption o = g.getGameModeOption();
            if (o == null || !o.isTopSpeed()) return false;
            GameState now = GameState.of(g2.getGameModeProp(), o.wire);
            return now == null || now.running;
        } catch (Throwable t) {
            return false;
        }
    }

    public static Boolean safeBoost(Gmpf2Client g2) {
        try { return g2.isBoost(); } catch (Throwable t) { return null; }
    }

    /** DISPLAY 174 getDynamicBlackType() == 1, null when unreadable. */
    public static Boolean dynamicBlack(Gmpf2Client g2) {
        try { return g2.getDynamicBlack(); } catch (Throwable t) { return null; }
    }
}
