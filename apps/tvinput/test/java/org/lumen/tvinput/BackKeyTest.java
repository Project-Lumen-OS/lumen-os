// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * BackKey: BACK on the HDMI viewer leaves the input at the UP of a press the viewer saw (stock), never while the HDMI
 * option "Exit HDMI with the Back button" is off, never for a lone or cancelled UP.
 */
public final class BackKeyTest {
    /** One press: DOWN at {@code t} (plus {@code repeats} repeats), then its UP. */
    private static boolean press(BackKey k, long t, int repeats, boolean canceled, boolean backLeaves) {
        for (int r = 0; r <= repeats; r++) k.down(t, r);
        return k.leaves(t, canceled, backLeaves);
    }

    @Test
    void theOptionDecides() {
        BackKey k = new BackKey();
        assertWithMessage("option on (stock): a press leaves the input").that(press(k, 100, 0, false, true)).isTrue();
        assertWithMessage("option on: a held press leaves at its UP").that(press(k, 200, 5, false, true)).isTrue();
        assertWithMessage("option off: a press does nothing").that(press(k, 300, 0, false, false)).isFalse();
        assertWithMessage("option off: a held press does nothing").that(press(k, 400, 3, false, false)).isFalse();
        assertWithMessage("option off: five presses in a row do nothing").that(!press(k, 500, 0, false, false) && !press(k, 501, 0, false, false)
                && !press(k, 502, 0, false, false) && !press(k, 503, 0, false, false) && !press(k, 504, 0, false, false)).isTrue();
        assertWithMessage("option on again: the next press leaves").that(press(k, 600, 0, false, true)).isTrue();
    }

    @Test
    void aReleaseWithoutItsPress() {
        BackKey lone = new BackKey();
        assertWithMessage("a lone UP (its DOWN went to a menu that closed) never leaves").that(lone.leaves(700, false, true)).isFalse();
        lone.down(800, 0);
        assertWithMessage("an UP of another press than the DOWN seen never leaves").that(lone.leaves(801, false, true)).isFalse();
        assertWithMessage("the press seen still leaves at its own UP").that(lone.leaves(800, false, true)).isTrue();
        assertWithMessage("its UP again (a second delivery) never leaves").that(lone.leaves(800, false, true)).isFalse();
    }

    @Test
    void aCancelledRelease() {
        BackKey cancel = new BackKey();
        assertWithMessage("a cancelled UP never leaves").that(press(cancel, 900, 0, true, true)).isFalse();
        assertWithMessage("after a cancelled UP the next press leaves").that(press(cancel, 901, 0, false, true)).isTrue();
    }

    @Test
    void aPressThatTheSourceTook() {
        BackKey cec = new BackKey();
        cec.down(1000, 0);              // the DOWN went to the source over HDMI-CEC; the source took the UP
        cec.down(1100, 0);              // the next press
        assertWithMessage("CEC: the UP of the next press the source did not take leaves").that(cec.leaves(1100, false, true)).isTrue();
        assertWithMessage("CEC: a late UP of the press the source took never leaves").that(cec.leaves(1000, false, true)).isFalse();
    }
}
