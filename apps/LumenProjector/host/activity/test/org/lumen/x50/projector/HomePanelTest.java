// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.Check;

/**
 * Lumen Home's SHOW_PANEL requests on the X50 (HomePanel): Home's Projector tab tiles (apps/home data/InputSource
 * tiles: action autofocus / lamp_standby / sleep_timer, section keystone / picture / sound / eye / general), the
 * header's settings button (no extra) and the other Z9X quick panel section names.
 */
public final class HomePanelTest {
    // lumen-testkit (apps/core/lumen-testkit): the counter, the summary line, exit 1 on a failure or when nothing ran
    private static final Check CHECK = new Check("HomePanelTest");

    static void ok(String what, boolean c) {
        CHECK.ok(what, c);
    }

    static void menu(String what, HomePanel.Target t, MenuRow row) {
        ok(what + " -> menu " + row + " (got " + t + ")", t.kind == HomeTile.MENU && t.row == row);
    }

    public static void main(String[] a) {
        // Home's Projector tab tiles
        ok("autofocus tile = the focus key", HomePanel.of(null, "autofocus").kind == HomeTile.AUTO_FOCUS);
        ok("sleep tile = the power key standby", HomePanel.of(null, "lamp_standby").kind == HomeTile.STANDBY);
        menu("sleep timer tile", HomePanel.of(null, "sleep_timer"), MenuRow.SLEEP_TIMER);
        menu("keystone tile", HomePanel.of("keystone", null), MenuRow.AUTO_KEYSTONE);
        menu("picture tile: the picture mode row first (stock image page, t17)", HomePanel.of("picture", null), MenuRow.PICTURE_MODE);
        menu("sound tile", HomePanel.of("sound", null), MenuRow.SOUND_MODE);
        menu("eye tile", HomePanel.of("eye", null), MenuRow.EYE);
        menu("projector settings tile", HomePanel.of("general", null), null);
        // header settings button: no extra
        menu("no extra", HomePanel.of(null, null), null);
        menu("empty extras", HomePanel.of("", ""), null);
        // other Z9X section names
        menu("focus section", HomePanel.of("focus", null), MenuRow.AUTO_FOCUS);
        menu("projection = keystone page", HomePanel.of("projection", null), MenuRow.AUTO_KEYSTONE);
        menu("manual keystone", HomePanel.of("manual_keystone", null), MenuRow.MANUAL_KEYSTONE);
        menu("projection mode", HomePanel.of("projection_mode", null), MenuRow.PLACEMENT);
        for (String s : new String[] {"lamp", "input", "nonsense"}) menu("section " + s, HomePanel.of(s, null), null);
        // x50-hdmi: the Z9X quick panel's HDMI / game sections open the HDMI rows
        menu("section hdmi", HomePanel.of("hdmi", null), MenuRow.HDMI_VERSION);
        menu("section game: the game rows (quick menu D: its game page)", HomePanel.of("game", null), MenuRow.GAME_MODE);
        menu("unknown action", HomePanel.of("eye", "reboot"), null);
        ok("an action wins over a section", HomePanel.of("eye", "autofocus").kind == HomeTile.AUTO_FOCUS);
        // every menu target is a row of the menu
        for (String s : new String[] {"focus", "keystone", "manual_keystone", "projection_mode", "picture", "sound", "eye"}) {
            HomePanel.Target t = HomePanel.of(s, null);
            ok(s + ": a row of the menu", t.row != null && Menu.rows().contains(t.row) && Menu.focusable(t.row));
        }
        CHECK.done();
    }
}
