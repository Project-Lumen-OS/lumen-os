// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * What a short press of the remote's settings button (the gear) opens (All settings, General, "Short press of the
 * settings button"); holding it keeps its own action (the game menu, else Android settings). Stock differs per model
 * (vendor/etc/xgimi_action_config.xml keycode 122 has two entries, picked by persist.vendor.xgimi.keyaction.version,
 * default 2 in XgimiWindowManager.parseKeyCodeActionMode): version 2 = com.android.newsettings.MISCKEY, the quick menu
 * (Z9X, Z9X HB, X50 Ultra and Max, RS30, RS 20: no version in their xgimimodelname build.prop; the Play 6 file has
 * that entry alone); version 1 = com.xgimi.settings.SETTINGS, the full settings window on its first section (TITAN
 * H0061 / H0062 / H0063 set version 1; their 1.3.38 tree starts with the signal section, picture mode included). The
 * default is the profile's keys.gear_short ({@link MenuProfile#gearShortChoice}): {@link #QUICK_MENU} on every model,
 * the same press on every family (2026-12-03, a TITAN Noir Max user: the button went straight into Picture >
 * Brightness); {@link #PICTURE} is the user's choice for the look of the TITAN stock window.
 */
public enum GearKeyChoice {
    /** The quick menu (Lumen's quick settings card). */
    QUICK_MENU("quick_menu"),
    /** All settings on its Picture page (the stock settings window opened on a section, TITAN stock). */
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
