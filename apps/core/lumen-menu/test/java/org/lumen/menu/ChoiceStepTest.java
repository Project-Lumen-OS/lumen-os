// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * ChoiceStep: a choice that the device did not take shows the value of the device at once, and one step of a choice. A list with no order of
 * its own goes round, past the last option the first.
 */
final class ChoiceStepTest {
    @Test void aStepThatWasNotTakenIsForgotten() {
        assertWithMessage("refused: the row shows the device value").that(ChoiceStep.forget(ResultKind.REFUSED)).isTrue();
        assertWithMessage("failed: the row shows the device value").that(ChoiceStep.forget(ResultKind.FAILED)).isTrue();
        assertWithMessage("not ready: the row shows the device value").that(ChoiceStep.forget(ResultKind.NOT_READY)).isTrue();
        assertWithMessage("done: the step stays until the read-back").that(ChoiceStep.forget(ResultKind.DONE)).isFalse();
        assertWithMessage("a question: the step stays").that(ChoiceStep.forget(ResultKind.ASK)).isFalse();
        assertWithMessage("no answer kind: nothing forgotten").that(ChoiceStep.forget(null)).isFalse();
    }

    /** -1 towards the first option, 1 towards the last (Row: LEFT / RIGHT, swapped in a right to left language). */
    @Test void aListWithAnOrderStopsAndOneWithoutGoesRound() {
        // an ordered list (levels, numbers, on and off): it stops at both ends, as stock
        assertWithMessage("ordered: a step inside the list").that(ChoiceStep.next(1, 4, 1, false) == 2 && ChoiceStep.next(2, 4, -1, false) == 1).isTrue();
        assertWithMessage("ordered: past the last stays on the last").that(ChoiceStep.next(3, 4, 1, false) == 3).isTrue();
        assertWithMessage("ordered: before the first stays on the first").that(ChoiceStep.next(0, 4, -1, false) == 0).isTrue();
        // a list with no order of its own (colour space, picture mode, gamma presets): it goes round
        assertWithMessage("unordered: a step inside the list").that(ChoiceStep.next(1, 4, 1, true) == 2 && ChoiceStep.next(2, 4, -1, true) == 1).isTrue();
        assertWithMessage("unordered: past the last comes the first").that(ChoiceStep.next(3, 4, 1, true) == 0).isTrue();
        assertWithMessage("unordered: before the first comes the last").that(ChoiceStep.next(0, 4, -1, true) == 3).isTrue();
        int at = 0, seen = 0;
        for (int k = 0; k < 4; k++) { at = ChoiceStep.next(at, 4, 1, true); seen |= 1 << at; }
        assertWithMessage("unordered: four steps visit every option and come back").that(at == 0 && seen == 15).isTrue();
        for (int k = 0; k < 4; k++) { at = ChoiceStep.next(at, 4, -1, true); seen &= ~(1 << at); }
        assertWithMessage("unordered: four steps back the same way").that(at == 0 && seen == 0).isTrue();
        assertWithMessage("two options: either key gives the other one").that(ChoiceStep.next(1, 2, 1, true) == 0 && ChoiceStep.next(0, 2, -1, true) == 1).isTrue();
        assertWithMessage("one option: nothing to go to").that(ChoiceStep.next(0, 1, 1, true) == 0 && ChoiceStep.next(0, 1, -1, true) == 0).isTrue();
        // a value that is none of the options (placeholder): any step starts at the first, as before
        assertWithMessage("unknown value: a step goes to the first")
                .that(ChoiceStep.next(-1, 4, 1, true) == 0 && ChoiceStep.next(-1, 4, -1, true) == 0 && ChoiceStep.next(-1, 4, -1, false) == 0).isTrue();
        assertWithMessage("no options: nothing moves").that(ChoiceStep.next(-1, 0, 1, true) == -1 && ChoiceStep.next(-1, 0, -1, false) == -1).isTrue();
        // the arrows beside the value: full where a key changes it, faint where it does not
        assertWithMessage("arrows: ordered, faint at each end")
                .that(!ChoiceStep.arrow(0, 4, -1, false) && ChoiceStep.arrow(0, 4, 1, false) && ChoiceStep.arrow(3, 4, -1, false)
                        && !ChoiceStep.arrow(3, 4, 1, false)).isTrue();
        assertWithMessage("arrows: unordered, full at both ends").that(ChoiceStep.arrow(0, 4, -1, true) && ChoiceStep.arrow(3, 4, 1, true)).isTrue();
        assertWithMessage("arrows: one option, both faint").that(!ChoiceStep.arrow(0, 1, -1, true) && !ChoiceStep.arrow(0, 1, 1, true)).isTrue();
        assertWithMessage("arrows: an unknown value, both faint as before").that(!ChoiceStep.arrow(-1, 4, 1, true) && !ChoiceStep.arrow(-1, 4, -1, false)).isTrue();
        // a held key (repeats) stops at the end, the next press goes round: no spinning through the list
        assertWithMessage("held key: the first press goes round").that(ChoiceStep.round(true, 0)).isTrue();
        assertWithMessage("held key: a repeat stops at the end").that(!ChoiceStep.round(true, 1) && !ChoiceStep.round(true, 7)).isTrue();
        assertWithMessage("held key: an ordered list never goes round").that(!ChoiceStep.round(false, 0) && !ChoiceStep.round(false, 3)).isTrue();
        int held = 1;
        for (int r = 0; r < 6; r++) held = ChoiceStep.next(held, 4, 1, ChoiceStep.round(true, r));
        assertWithMessage("held key: RIGHT held from the second option rests on the last").that(held == 3).isTrue();
        assertWithMessage("held key: then a press gives the first").that(ChoiceStep.next(held, 4, 1, ChoiceStep.round(true, 0)) == 0).isTrue();
    }

    /**
     * The iris moves once per sweep, as stock (a test RS30 Flagship 2026-12-06: Lumen's iris clicked, stock's moved
     * smoothly). Stock sends one SetIrisLevel per pick; every Lumen step that rests its row's delay is sent, and the
     * vendor drives each one at the motor's full speed right away (setApertureMode 0 puts MotorRunPPS back, the move
     * does not wait), so a calm sweep F2 -> F7 started and stopped the motor at every stop.
     */
    @Test void theIrisMovesOncePerSweep() {
        long card = 200, page = 500;                        // SliderRow's own rest, MenuController.CHOICE_COMMIT_MS
        long iCard = ChoiceStep.commitMs(FeatureId.PICTURE_IRIS, card), iPage = ChoiceStep.commitMs(FeatureId.PICTURE_IRIS, page);
        long[] calm = {0, 600, 1200, 1800};                 // F2 -> F7: four presses 0.6 s apart, the label read
        long[] quick = {0, 150, 300, 450};                  // the same with quick presses
        assertWithMessage("iris card: a calm sweep moves the iris once").that(sends(calm, iCard) == 1).isTrue();
        assertWithMessage("iris page: a calm sweep moves the iris once").that(sends(calm, iPage) == 1).isTrue();
        assertWithMessage("iris card: a quick sweep moves the iris once").that(sends(quick, iCard) == 1).isTrue();
        assertWithMessage("iris: a pause on a stop still sends that stop")
                .that(sends(new long[] {0, 1500}, iCard) == 2 && sends(new long[] {0, 1500}, iPage) == 2).isTrue();
        assertWithMessage("iris: the rest stays short (under a second)").that(iCard < 1000 && iPage < 1000).isTrue();
        assertWithMessage("iris: the same rest on the card and the page").that(iCard == iPage).isTrue();
        assertWithMessage("picture mode: its long rest kept").that(ChoiceStep.commitMs(FeatureId.PICTURE_MODE, page) == 700).isTrue();
        assertWithMessage("other rows: their own rest")
                .that(ChoiceStep.commitMs(FeatureId.PICTURE_COLOR_TEMP, page) == page && ChoiceStep.commitMs(FeatureId.PICTURE_COLOR_TEMP, card) == card
                        && ChoiceStep.commitMs(null, card) == card).isTrue();
    }

    /** The sends of a row whose every step starts its rest again (ChoiceRow.changeTo, SliderRow): one per rest kept. */
    private static int sends(long[] presses, long rest) {
        int n = 0;
        for (int i = 0; i < presses.length; i++) {
            if (i == presses.length - 1 || presses[i + 1] - presses[i] >= rest) n++;
        }
        return n;
    }
}
