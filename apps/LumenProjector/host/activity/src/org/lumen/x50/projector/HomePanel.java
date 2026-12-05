// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * Lumen Home's Projector tab and header on the X50 (plain Java, host-tested by HomePanelTest): what one SHOW_PANEL
 * request does. Lumen Home sends the Z9X contract (apps/home proj/ProjectorBridge, org.lumen.projector quick panel
 * section names): extra "section" (focus, keystone, projection, manual_keystone, projection_mode, picture, sound, eye,
 * general, ...), or extra "action" (autofocus, lamp_standby, sleep_timer), or neither (the panel itself).
 * The X50 answer: "autofocus" = the remote's focus key, "lamp_standby" (Home's "Sleep" tile) = the projector's normal
 * standby as its power key (the X50 has no lamp-only standby), every other request = this app's menu opened on the
 * matching row; an unknown or missing name opens the menu at the top.
 */
final class HomePanel {
    private HomePanel() {}

    static final class Target {
        final HomeTile kind;
        final MenuRow row;   // MENU only: the row to open on, null = the top

        Target(HomeTile kind, MenuRow row) {
            this.kind = kind;
            this.row = row;
        }

        @Override public String toString() {
            return kind == HomeTile.MENU ? "menu " + (row == null ? "top" : row.name()) : kind.name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    static Target of(String section, String action) {
        if (action != null && !action.isEmpty()) {
            switch (action) {
                case "autofocus": return new Target(HomeTile.AUTO_FOCUS, null);
                case "lamp_standby": return new Target(HomeTile.STANDBY, null);
                case "sleep_timer": return menu(MenuRow.SLEEP_TIMER);
                default: return menu(null);
            }
        }
        if (section == null) return menu(null);
        switch (section) {
            case "focus": return menu(MenuRow.AUTO_FOCUS);
            case "keystone":
            case "projection": return menu(MenuRow.AUTO_KEYSTONE);   // Z9X: "projection" = its keystone page
            case "manual_keystone": return menu(MenuRow.MANUAL_KEYSTONE);
            case "projection_mode": return menu(MenuRow.PLACEMENT);
            case "picture": return menu(MenuRow.PICTURE_MODE);      // stock image page: picture mode first
            case "sound": return menu(MenuRow.SOUND_MODE);
            case "eye": return menu(MenuRow.EYE);
            case "hdmi": return menu(MenuRow.HDMI_VERSION);          // x50-hdmi: the HDMI rows
            case "game": return menu(MenuRow.GAME_MODE);             // the game rows (quick menu D: its game page)
            default: return menu(null);                               // general, lamp, input, unknown
        }
    }

    private static Target menu(MenuRow r) {
        return new Target(HomeTile.MENU, r);
    }
}
