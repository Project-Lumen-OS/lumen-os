// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * What a short press of the remote power key does (All settings, General, "Short press of the power key"); holding the
 * key does the other one. Stock (a press opens the power menu, held to
 * repeat 20 it sleeps) is {@link #POWER_MENU}:
 * the default of a profile without keys.power_short ({@link MenuProfile#powerShort}). {@link PowerPress} asks it.
 */
public enum PowerKeyChoice {
    /** Short press: the power menu, held: sleep (stock). */
    POWER_MENU("power_menu"),
    /** Short press: sleep, held: the power menu (the Lumen rule up to 2026-11-26). */
    SLEEP("sleep");

    /** The token of the profile (keys.power_short), of the setting's options and of the stored value. */
    public final String token;

    PowerKeyChoice(String token) {
        this.token = token;
    }

    /** The choice of {@code token}, null for an unknown or missing one. */
    public static PowerKeyChoice of(String token) {
        for (PowerKeyChoice c : values()) if (c.token.equals(token)) return c;
        return null;
    }

    /** What a short press does. */
    public PowerAction shortPress() {
        return this == POWER_MENU ? PowerAction.MENU : PowerAction.SLEEP;
    }

    /**
     * What a short press does while the power menu is open or not: open, it is the menu's Sleep, whatever the setting;
     * the hold keeps its action. Stock (PowerUI.dispatchAction): the power key again while PowerDialog
     * shows = PowerUtils.shutDown = shutDownsendKeyCode, the power key, i.e. the projector's standby, which is Lumen's
     * Sleep item (PowerItem.SLEEP); Lumen's Power off item is a real power off, which also holds the HDMI-CEC
     * wake off until the next start (lumen-cec CecWakeFlag.holdOff). A double press that powered off left "Alice, turn
     * on the projector" without effect until the remote started it.
     */
    public PowerAction shortPress(boolean menuOpen) {
        return menuOpen ? PowerAction.MENU_SLEEP : shortPress();
    }

    /** What holding the key does: the other action. */
    public PowerAction hold() {
        return this == POWER_MENU ? PowerAction.SLEEP : PowerAction.MENU;
    }
}
