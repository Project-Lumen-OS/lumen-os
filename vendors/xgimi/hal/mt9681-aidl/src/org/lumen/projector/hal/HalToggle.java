// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/**
 * The stock on/off settings of the X50 focus and keystone pages (settings tree k0.json), each a getter / setter pair
 * of one interface. t17: no power-on AF (ProjectorFocusManager 4 / 5) and no separate "AF when moved"
 * (MotionDetectionManager 4 / 5) switch: the X50 tree focus_tab has only smart_auto_focus, which writes both.
 */
public enum HalToggle {
    /**
     * ProjectorFocusManager 86 / 85: newsettings FocusRepository setSmartAutoFocus -> setPowerOnAFUseDistance, then
     * moveAfSet (the second stock call).
     */
    SMART_AF,
    /** MotionDetectionManager 7 / 6: newsettings FocusFunctionManager / KeyStoneManager setAccTriggerAK. */
    MOVE_AK,
    /** GmFactoryManager 46 / 45: newsettings KeyStoneManager.getBootAk / setBootAk (EXCEPTION rows of banned.tsv). */
    POWER_ON_AK,
    /** ProjectorFocusManager 34 / 33: newsettings KeyStoneManager.isProjScreenAdp / setProjScreenAdp. */
    OBSTACLE,
    /** ProjectorFocusManager 36 / 35: newsettings KeyStoneManager setProjCurtainAdp (fit to the screen frame). */
    SCREEN_ALIGN,
    /**
     * GmFactoryManager 37 / 36: Power On Auto Boot, newsettings HideRepository.setElectrify -> setPowerOnMode(on ? 1 : 0),
     * read getPowerOnMode() == 1 (2026-11-19: written only when the user flips the row).
     */
    POWER_ON_AC
}
