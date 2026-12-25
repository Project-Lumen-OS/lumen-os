// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.model;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Host tests of Customize Home's side panel (owner report 2026-11-23: a new look closed the panel, it opened again by
 * itself with the check mark on the old look, the switches did not move): whose key press it is (KeyPress), where the
 * focus goes when a page is filled again (PanelFocus). The key walk on an emulator is test/ui.
 */
public final class PanelTest {
    @Test
    void keyPress() {
        final int ok = 23, back = 4;
        KeyPress p = new KeyPress();
        p.down(ok, 100, KeyPress.PANEL);                     // a confirm row (Restore, Reset) takes OK and closes the panel
        assertWithMessage("a press the panel took and closed it on: its release is no one's").that(p.upActs(ok, 100, KeyPress.HOME)).isFalse();
        p.down(ok, 200, KeyPress.HOME);
        assertWithMessage("Home's own press: Home acts on the release").that(p.upActs(ok, 200, KeyPress.HOME)).isTrue();
        assertWithMessage("the press is over after its release").that(p.upActs(ok, 200, KeyPress.HOME)).isFalse();
        assertWithMessage("a release without its press (another window, a Home built anew) is no one's")
                .that(p.upActs(ok, 300, KeyPress.HOME)).isFalse();
        assertWithMessage("a release without its press does not reach an open panel either").that(p.upActs(ok, 300, KeyPress.PANEL)).isFalse();
        p.down(ok, 400, KeyPress.SOURCE);
        assertWithMessage("the release of another press (other down time) is no one's").that(p.upActs(ok, 401, KeyPress.SOURCE)).isFalse();
        p.down(ok, 500, KeyPress.HOME);                      // a held OK on a tile opens its menu over Home
        assertWithMessage("Home's press that opened the panel: the panel takes nothing from its release")
                .that(p.upActs(ok, 500, KeyPress.PANEL)).isFalse();
        p.down(ok, 600, KeyPress.SOURCE);
        assertWithMessage("the source list's own press: it picks on the release").that(p.upActs(ok, 600, KeyPress.SOURCE)).isTrue();
        p.down(ok, 700, KeyPress.HOME);
        assertWithMessage("repeats count only for the press this window saw").that(p.held(ok, 700) && !p.held(ok, 650) && !p.held(back, 700)).isTrue();
        p.down(back, 800, KeyPress.HOME);
        assertWithMessage("two keys at once keep their own presses")
                .that(p.upActs(ok, 700, KeyPress.HOME) && p.upActs(back, 800, KeyPress.HOME)).isTrue();
        KeyPress fresh = new KeyPress();                     // Home built anew while OK was down
        assertWithMessage("a new Home owns no press of the old one").that(!fresh.held(ok, 900) && !fresh.upActs(ok, 900, KeyPress.HOME)).isTrue();
    }

    @Test
    void panelFocus() {
        List<Object> before = Arrays.asList(null, "look:classic", "look:compact", "clock", "cont");
        List<Object> custom = Arrays.asList(null, "look:classic", "look:compact", null, "clock", "cont");
        assertWithMessage("a row inserted above (Custom look): the focus stays on Big clock").that(PanelFocus.keep(before, custom, 3)).isEqualTo(4);
        assertWithMessage("the row above goes away: the focus stays on Big clock").that(PanelFocus.keep(custom, before, 4)).isEqualTo(3);
        assertWithMessage("same page: same row").that(PanelFocus.keep(before, before, 2)).isEqualTo(2);
        assertWithMessage("the tag is gone: the nearest place").that(PanelFocus.keep(before, Arrays.asList(null, "a"), 4)).isEqualTo(1);
        assertWithMessage("the text field keeps the focus").that(PanelFocus.keep(before, custom, -1)).isEqualTo(-1);
        assertWithMessage("same rows").that(PanelFocus.sameRows(before, Arrays.asList(5, 2, 2, 1, 1), before, Arrays.asList(5, 2, 2, 1, 1))).isTrue();
        assertWithMessage("a row more")
                .that(!PanelFocus.sameRows(before, Arrays.asList(5, 2, 2, 1, 1), custom, Arrays.asList(5, 2, 2, 3, 1, 1))).isTrue();
    }
}
