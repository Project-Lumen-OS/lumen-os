// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import org.lumen.projector.hal.PowerGmpf;
/**
 * The stock light sequences of the shared "Turn off screen" on the MT9681 family (org.lumen.menu.LampOff, through
 * {@link Mt9681LampOff}). Plain Java, HAL thread, host-tested (ScreenCallsTest).
 */
final class LightSequences {
    private LightSequences() {}

    /**
     * Light off as stock PowerUtils.shutScreen: setScreenOnOffWithAction(false, 1), setScreenOnOff(false) only when the
     * vendor says no (GmDisplayManager.setScreenOnOffWithAction), then the read-back: true when the light reads off.
     */
    static boolean off(PowerGmpf h) throws Exception {
        if (!h.shutScreen()) h.setScreen(false);
        return !h.screenOn();
    }

    /**
     * Light on as stock kPPowerPress with the light off, read back first: nothing when it reads on; the eye-protection
     * blank's light first where it holds it off (66 with true only), then setScreenOnOff(true).
     */
    static void on(PowerGmpf h) throws Exception {
        if (h.screenOn()) return;
        if (!h.eyeScreenOn()) h.eyeScreenBack();
        h.setScreen(true);
    }
}
