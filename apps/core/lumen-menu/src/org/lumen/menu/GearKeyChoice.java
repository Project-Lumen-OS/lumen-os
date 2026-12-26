// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * What a short press of the remote's settings button (the gear) opens (All settings, General, "Short press of the
 * settings button"); holding it keeps its own action (the game menu, else Android settings). Stock differs per model: most
 * open the quick menu, some the full settings window on its first section, the picture. The default is the profile's
 * keys.gear_short ({@link MenuProfile#gearShortChoice}): {@link #QUICK_MENU} on every model, the same press everywhere;
 * {@link #PICTURE} is the user's choice for the look of the other stock.
 */
public enum GearKeyChoice {
    /** The quick menu (Lumen's quick settings card). */
    QUICK_MENU("quick_menu"),
    /** All settings on its Picture page (as the stock settings window opened on a section). */
    PICTURE("picture");

    /** The token of the profile (keys.gear_short), of the setting's options and of the stored value. */
    public final String token;

    GearKeyChoice(String token) {
        this.token = token;
    }

    /** The choice of {@code token}, null for an unknown or missing one. */
    public static GearKeyChoice of(String token) {
        for (GearKeyChoice c : values()) if (c.token.equals(token)) return c;
        return null;
    }
}
