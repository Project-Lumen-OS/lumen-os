// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/**
 * BackKey: BACK on the HDMI viewer leaves the input at the UP of a press the viewer saw (stock), never while the HDMI
 * option "Exit HDMI with the Back button" is off, never for a lone or cancelled UP.
 */
public final class BackKeyTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** One press: DOWN at {@code t} (plus {@code repeats} repeats), then its UP. */
    private static boolean press(BackKey k, long t, int repeats, boolean canceled, boolean backLeaves) {
        for (int r = 0; r <= repeats; r++) k.down(t, r);
        return k.leaves(t, canceled, backLeaves);
    }

    public static void main(String[] a) {
        BackKey k = new BackKey();
        ok("option on (stock): a press leaves the input", press(k, 100, 0, false, true));
        ok("option on: a held press leaves at its UP", press(k, 200, 5, false, true));
        ok("option off: a press does nothing", !press(k, 300, 0, false, false));
        ok("option off: a held press does nothing", !press(k, 400, 3, false, false));
        ok("option off: five presses in a row do nothing", !press(k, 500, 0, false, false) && !press(k, 501, 0, false, false)
                && !press(k, 502, 0, false, false) && !press(k, 503, 0, false, false) && !press(k, 504, 0, false, false));
        ok("option on again: the next press leaves", press(k, 600, 0, false, true));

        BackKey lone = new BackKey();
        ok("a lone UP (its DOWN went to a menu that closed) never leaves", !lone.leaves(700, false, true));
        lone.down(800, 0);
        ok("an UP of another press than the DOWN seen never leaves", !lone.leaves(801, false, true));
        ok("the press seen still leaves at its own UP", lone.leaves(800, false, true));
        ok("its UP again (a second delivery) never leaves", !lone.leaves(800, false, true));

        BackKey cancel = new BackKey();
        ok("a cancelled UP never leaves", !press(cancel, 900, 0, true, true));
        ok("after a cancelled UP the next press leaves", press(cancel, 901, 0, false, true));

        BackKey cec = new BackKey();
        cec.down(1000, 0);              // the DOWN went to the source over HDMI-CEC; the source took the UP
        cec.down(1100, 0);              // the next press
        ok("CEC: the UP of the next press the source did not take leaves", cec.leaves(1100, false, true));
        ok("CEC: a late UP of the press the source took never leaves", !cec.leaves(1000, false, true));
        System.out.println("BackKeyTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
