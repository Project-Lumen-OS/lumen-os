// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.Arrays;
import java.util.List;

import static org.lumen.updater.ButtonLook.Role.DESTRUCTIVE;
import static org.lumen.updater.ButtonLook.Role.PRIMARY;
import static org.lumen.updater.ButtonLook.Role.SECONDARY;

/**
 * Host check of the update screen's look rules: one focus language for every button (ButtonLook: only the focused one
 * is filled, the main button rests as an outline, the first focus never on a destructive one) and the notes list
 * (Changelog).
 */
public final class UiLookTest {
    private static int fails, runs;

    private static void eq(String what, Object want, Object got) {
        runs++;
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) {
        // 2026-11-30: the blue main button looked focused while the focus sat on white Cancel
        eq("focused main button: the focus fill", ButtonLook.FILL_FOCUS, ButtonLook.fill(PRIMARY, true));
        eq("focused other button: the same focus fill", ButtonLook.FILL_FOCUS, ButtonLook.fill(SECONDARY, true));
        eq("focused destructive button: the same focus fill", ButtonLook.FILL_FOCUS, ButtonLook.fill(DESTRUCTIVE, true));
        eq("main button at rest: no fill (never looks focused)", ButtonLook.FILL_NONE, ButtonLook.fill(PRIMARY, false));
        eq("other button at rest: the quiet pill", ButtonLook.FILL_PILL, ButtonLook.fill(SECONDARY, false));
        eq("destructive at rest: the quiet pill", ButtonLook.FILL_PILL, ButtonLook.fill(DESTRUCTIVE, false));
        for (ButtonLook.Role r : ButtonLook.Role.values()) {
            for (ButtonLook.Role o : ButtonLook.Role.values()) {
                eq("a resting " + r + " never wears the focus fill of a focused " + o, true,
                        ButtonLook.fill(r, false) != ButtonLook.fill(o, true));
            }
        }
        eq("main button at rest: the accent outline", true, ButtonLook.outline(PRIMARY, false));
        eq("main button focused: no outline (the fill says it)", false, ButtonLook.outline(PRIMARY, true));
        eq("other button: never an outline", false, ButtonLook.outline(SECONDARY, false));
        eq("main button text at rest: the accent", ButtonLook.TEXT_ACCENT, ButtonLook.text(PRIMARY, false));
        eq("other text at rest: the ink", ButtonLook.TEXT_INK, ButtonLook.text(SECONDARY, false));
        eq("focused text: on the focus fill", ButtonLook.TEXT_ON_FOCUS, ButtonLook.text(PRIMARY, true));
        eq("focused text of any button: on the focus fill", ButtonLook.TEXT_ON_FOCUS, ButtonLook.text(DESTRUCTIVE, true));
        eq("focused: lifted", true, ButtonLook.lifted(true));
        eq("at rest: flat", false, ButtonLook.lifted(false));

        eq("first focus: the main button", 0, ButtonLook.defaultFocus(PRIMARY, SECONDARY));
        eq("first focus: the main button also when it comes later", 1, ButtonLook.defaultFocus(SECONDARY, PRIMARY));
        eq("Pause / Cancel: Pause", 0, ButtonLook.defaultFocus(SECONDARY, DESTRUCTIVE));
        eq("Cancel first, then Close: Close", 1, ButtonLook.defaultFocus(DESTRUCTIVE, SECONDARY));
        eq("Restart / Later / Cancel the update: Restart", 0, ButtonLook.defaultFocus(PRIMARY, SECONDARY, DESTRUCTIVE));
        eq("only a destructive button: no first focus", -1, ButtonLook.defaultFocus(DESTRUCTIVE));
        eq("no buttons: no first focus", -1, ButtonLook.defaultFocus());

        List<String> none = Arrays.asList();
        eq("no notes", none, Changelog.lines(null));
        eq("blank notes", none, Changelog.lines(" \n\n "));
        eq("one paragraph stays one", Arrays.asList("Faster start."), Changelog.lines("Faster start."));
        eq("list marks dropped", Arrays.asList("Faster start", "New menu", "Fixes"),
                Changelog.lines("- Faster start\n* New menu\n\u2022 Fixes"));
        eq("blank lines and CRLF", Arrays.asList("One", "Two"), Changelog.lines("One\r\n\r\n  Two  \r\n"));
        eq("a dash inside a line stays", Arrays.asList("Wi-Fi - faster"), Changelog.lines("- Wi-Fi - faster"));
        eq("a line of marks only is dropped", Arrays.asList("A"), Changelog.lines("A\n- \n*"));

        System.out.println(fails == 0 ? "ui look tests passed=" + runs + " failed=0" : "ui look tests failed=" + fails);
        if (fails != 0) System.exit(1);
    }
}
