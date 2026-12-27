// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** One step of a choice: a list with no order of its own goes round, past the last option the first. */
final class ListStepTest {
    /** -1 towards the first option, 1 towards the last (Row: LEFT / RIGHT, swapped in a right to left language). */
    @Test void aListWithAnOrderStopsAndOneWithoutGoesRound() {
        // an ordered list (levels, numbers, on and off): it stops at both ends, as stock
        assertWithMessage("ordered: a step inside the list").that(ListStep.next(1, 4, 1, false) == 2 && ListStep.next(2, 4, -1, false) == 1).isTrue();
        assertWithMessage("ordered: past the last stays on the last").that(ListStep.next(3, 4, 1, false) == 3).isTrue();
        assertWithMessage("ordered: before the first stays on the first").that(ListStep.next(0, 4, -1, false) == 0).isTrue();
        // a list with no order of its own (colour space, picture mode, gamma presets): it goes round
        assertWithMessage("unordered: a step inside the list").that(ListStep.next(1, 4, 1, true) == 2 && ListStep.next(2, 4, -1, true) == 1).isTrue();
        assertWithMessage("unordered: past the last comes the first").that(ListStep.next(3, 4, 1, true) == 0).isTrue();
        assertWithMessage("unordered: before the first comes the last").that(ListStep.next(0, 4, -1, true) == 3).isTrue();
        int at = 0, seen = 0;
        for (int k = 0; k < 4; k++) { at = ListStep.next(at, 4, 1, true); seen |= 1 << at; }
        assertWithMessage("unordered: four steps visit every option and come back").that(at == 0 && seen == 15).isTrue();
        for (int k = 0; k < 4; k++) { at = ListStep.next(at, 4, -1, true); seen &= ~(1 << at); }
        assertWithMessage("unordered: four steps back the same way").that(at == 0 && seen == 0).isTrue();
        assertWithMessage("two options: either key gives the other one").that(ListStep.next(1, 2, 1, true) == 0 && ListStep.next(0, 2, -1, true) == 1).isTrue();
        assertWithMessage("one option: nothing to go to").that(ListStep.next(0, 1, 1, true) == 0 && ListStep.next(0, 1, -1, true) == 0).isTrue();
        // a value that is none of the options (placeholder): any step starts at the first, as before
        assertWithMessage("unknown value: a step goes to the first")
                .that(ListStep.next(-1, 4, 1, true) == 0 && ListStep.next(-1, 4, -1, true) == 0 && ListStep.next(-1, 4, -1, false) == 0).isTrue();
        assertWithMessage("no options: nothing moves").that(ListStep.next(-1, 0, 1, true) == -1 && ListStep.next(-1, 0, -1, false) == -1).isTrue();
        // the arrows beside the value: full where a key changes it, faint where it does not
        assertWithMessage("arrows: ordered, faint at each end")
                .that(!ListStep.arrow(0, 4, -1, false) && ListStep.arrow(0, 4, 1, false) && ListStep.arrow(3, 4, -1, false)
                        && !ListStep.arrow(3, 4, 1, false)).isTrue();
        assertWithMessage("arrows: unordered, full at both ends").that(ListStep.arrow(0, 4, -1, true) && ListStep.arrow(3, 4, 1, true)).isTrue();
        assertWithMessage("arrows: one option, both faint").that(!ListStep.arrow(0, 1, -1, true) && !ListStep.arrow(0, 1, 1, true)).isTrue();
        assertWithMessage("arrows: an unknown value, both faint as before").that(!ListStep.arrow(-1, 4, 1, true) && !ListStep.arrow(-1, 4, -1, false)).isTrue();
        // a held key (repeats) stops at the end, the next press goes round: no spinning through the list
        assertWithMessage("held key: the first press goes round").that(ListStep.round(true, 0)).isTrue();
        assertWithMessage("held key: a repeat stops at the end").that(!ListStep.round(true, 1) && !ListStep.round(true, 7)).isTrue();
        assertWithMessage("held key: an ordered list never goes round").that(!ListStep.round(false, 0) && !ListStep.round(false, 3)).isTrue();
        int held = 1;
        for (int r = 0; r < 6; r++) held = ListStep.next(held, 4, 1, ListStep.round(true, r));
        assertWithMessage("held key: RIGHT held from the second option rests on the last").that(held == 3).isTrue();
        assertWithMessage("held key: then a press gives the first").that(ListStep.next(held, 4, 1, ListStep.round(true, 0)) == 0).isTrue();
    }
}
