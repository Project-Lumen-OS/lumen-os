// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/**
 * Stock "gameModeFast" lock of the keystone (common.json manualKeystone and autoKeystone, the same on the Z9X and the Z9X HB; condition
 * DisplayHelper / KeyStoneManager.isGameKeystoneMutex): refused only while a game really runs (IGmpf2 55 state
 * on, or the vendor's game picture 666 == 4) AND 647 is top speed (2 / 3). Basic (0 / 1) is never locked
 * (support_Trapezoid_GAME=true). Plain Java, no Android, no HAL: KeystoneRule and the family (Family.kstGameLocked) read the
 * values, this class only decides.
 */
public final class KstGameLock {
    /** IGmpf 666 value of the vendor's game picture mode (stock getPictureMode() == 4). */
    static final int PICTURE_MODE_GAME = 4;

    private KstGameLock() {}

    /** 647 wire value is top speed: 2 (top speed + HFR) or 3 (top speed). */
    static boolean isTopSpeed(int opt647) { return opt647 == 2 || opt647 == 3; }

    /**
     * True = refuse the manual keystone.
     * opt647: 647 wire value. hdmi: HDMI on screen (696 1 / 2 or a tvinput HDMI session; off HDMI the vendor's
     * 55 says off anyway). game55: 55 state on (field 0 == 0) when the reply fits 647
     * (game/GameState.of), null = unknown. pic666: 666 raw, null = not read.
     * 55 unknown: the option alone, as 1.0.7 and Snapshot.isTopSpeedGame.
     */
    public static boolean refuse(int opt647, boolean hdmi, Boolean game55, Integer pic666) {
        if (!isTopSpeed(opt647) || !hdmi) return false;
        if (pic666 != null && pic666 == PICTURE_MODE_GAME) return true;
        return !Boolean.FALSE.equals(game55);
    }

    /** What the stock's list says before a keystone: the game at top speed first, then 3D. A value that was not read refuses nothing. */
    static RefusalReason keystone(Integer opt647, boolean hdmi, Boolean game55, Integer pic666, boolean threeD) {
        if (opt647 != null && refuse(opt647, hdmi, game55, pic666)) return RefusalReason.TOP_SPEED;
        return threeD ? RefusalReason.THREE_D : RefusalReason.NONE;
    }
}
