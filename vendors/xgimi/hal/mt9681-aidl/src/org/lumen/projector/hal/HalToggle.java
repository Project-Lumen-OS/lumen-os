// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/**
 * The switches of the focus and the keystone pages and of the start with the mains, each a getter and a setter of one interface. A model has either
 * smart_auto_focus, which writes the autofocus after a move too, or boot_focus and displacement_focus (MIRA, AURA 3 Max).
 */
public enum HalToggle {
    /**
     * ProjectorFocusManager 86 / 85: newsettings FocusRepository setSmartAutoFocus -> setPowerOnAFUseDistance, then
     * {@link #MOVE_AF} (the second stock call).
     */
    SMART_AF,
    /** ProjectorFocusManager 5 / 4: newsettings FocusRepository.setBootFocus -> powerOnAFEnable. */
    POWER_ON_AF,
    /** MotionDetectionManager 5 / 4: newsettings FocusRepository.setDisplacementFocus -> setAngTriggerAF. */
    MOVE_AF,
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
     * read getPowerOnMode() == 1. Written only when the user flips the row.
     */
    POWER_ON_AC
}
