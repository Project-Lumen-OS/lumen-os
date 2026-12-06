// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * ChoiceStep: a stepped choice the device did not take shows the device's value at once (HB rig 2026-11-14: the output
 * row kept "Bluetooth" after the HB refused it and sent back Headphones, the stored choice); one step of a choice row
 * (TITAN user 2026-12-01: a list with no order of its own goes round, past the last option the first).
 */
public final class ChoiceStepTest {
    private static int passed, failed;

    private static void ok(String what, boolean cond) {
        if (cond) passed++;
        else { failed++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        ok("refused: the row shows the device value", ChoiceStep.forget(ResultKind.REFUSED));
        ok("failed: the row shows the device value", ChoiceStep.forget(ResultKind.FAILED));
        ok("not ready: the row shows the device value", ChoiceStep.forget(ResultKind.NOT_READY));
        ok("done: the step stays until the read-back", !ChoiceStep.forget(ResultKind.DONE));
        ok("a question: the step stays", !ChoiceStep.forget(ResultKind.ASK));
        ok("no answer kind: nothing forgotten", !ChoiceStep.forget(null));
        steps();
        rests();
        System.out.println("ChoiceStepTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    /** -1 towards the first option, 1 towards the last (Row: LEFT / RIGHT, swapped in a right to left language). */
    static void steps() {
        // an ordered list (levels, numbers, on and off): it stops at both ends, as stock
        ok("ordered: a step inside the list", ChoiceStep.next(1, 4, 1, false) == 2 && ChoiceStep.next(2, 4, -1, false) == 1);
        ok("ordered: past the last stays on the last", ChoiceStep.next(3, 4, 1, false) == 3);
        ok("ordered: before the first stays on the first", ChoiceStep.next(0, 4, -1, false) == 0);
        // a list with no order of its own (colour space, picture mode, gamma presets): it goes round
        ok("unordered: a step inside the list", ChoiceStep.next(1, 4, 1, true) == 2 && ChoiceStep.next(2, 4, -1, true) == 1);
        ok("unordered: past the last comes the first", ChoiceStep.next(3, 4, 1, true) == 0);
        ok("unordered: before the first comes the last", ChoiceStep.next(0, 4, -1, true) == 3);
        int at = 0, seen = 0;
        for (int k = 0; k < 4; k++) { at = ChoiceStep.next(at, 4, 1, true); seen |= 1 << at; }
        ok("unordered: four steps visit every option and come back", at == 0 && seen == 15);
        for (int k = 0; k < 4; k++) { at = ChoiceStep.next(at, 4, -1, true); seen &= ~(1 << at); }
        ok("unordered: four steps back the same way", at == 0 && seen == 0);
        ok("two options: either key gives the other one", ChoiceStep.next(1, 2, 1, true) == 0 && ChoiceStep.next(0, 2, -1, true) == 1);
        ok("one option: nothing to go to", ChoiceStep.next(0, 1, 1, true) == 0 && ChoiceStep.next(0, 1, -1, true) == 0);
        // a value that is none of the options (placeholder): any step starts at the first, as before
        ok("unknown value: a step goes to the first", ChoiceStep.next(-1, 4, 1, true) == 0 && ChoiceStep.next(-1, 4, -1, true) == 0
                && ChoiceStep.next(-1, 4, -1, false) == 0);
        ok("no options: nothing moves", ChoiceStep.next(-1, 0, 1, true) == -1 && ChoiceStep.next(-1, 0, -1, false) == -1);
        // the arrows beside the value: full where a key changes it, faint where it does not
        ok("arrows: ordered, faint at each end", !ChoiceStep.arrow(0, 4, -1, false) && ChoiceStep.arrow(0, 4, 1, false)
                && ChoiceStep.arrow(3, 4, -1, false) && !ChoiceStep.arrow(3, 4, 1, false));
        ok("arrows: unordered, full at both ends", ChoiceStep.arrow(0, 4, -1, true) && ChoiceStep.arrow(3, 4, 1, true));
        ok("arrows: one option, both faint", !ChoiceStep.arrow(0, 1, -1, true) && !ChoiceStep.arrow(0, 1, 1, true));
        ok("arrows: an unknown value, both faint as before", !ChoiceStep.arrow(-1, 4, 1, true) && !ChoiceStep.arrow(-1, 4, -1, false));
        // a held key (repeats) stops at the end, the next press goes round: no spinning through the list
        ok("held key: the first press goes round", ChoiceStep.round(true, 0));
        ok("held key: a repeat stops at the end", !ChoiceStep.round(true, 1) && !ChoiceStep.round(true, 7));
        ok("held key: an ordered list never goes round", !ChoiceStep.round(false, 0) && !ChoiceStep.round(false, 3));
        int held = 1;
        for (int r = 0; r < 6; r++) held = ChoiceStep.next(held, 4, 1, ChoiceStep.round(true, r));
        ok("held key: RIGHT held from the second option rests on the last", held == 3);
        ok("held key: then a press gives the first", ChoiceStep.next(held, 4, 1, ChoiceStep.round(true, 0)) == 0);
    }

    /**
     * The iris moves once per sweep, as stock (owner's RS30 Flagship 2026-12-06: Lumen's iris clicked, stock's moved
     * smoothly). Stock sends one SetIrisLevel per pick; every Lumen step that rests its row's delay is sent, and the
     * vendor drives each one at the motor's full speed right away (setApertureMode 0 puts MotorRunPPS back, the move
     * does not wait), so a calm sweep F2 -> F7 started and stopped the motor at every stop.
     */
    static void rests() {
        long card = 200, page = 500;                        // SliderRow's own rest, MenuController.CHOICE_COMMIT_MS
        long iCard = ChoiceStep.commitMs(FeatureId.PICTURE_IRIS, card), iPage = ChoiceStep.commitMs(FeatureId.PICTURE_IRIS, page);
        long[] calm = {0, 600, 1200, 1800};                 // F2 -> F7: four presses 0.6 s apart, the label read
        long[] quick = {0, 150, 300, 450};                  // the same with quick presses
        ok("iris card: a calm sweep moves the iris once", sends(calm, iCard) == 1);
        ok("iris page: a calm sweep moves the iris once", sends(calm, iPage) == 1);
        ok("iris card: a quick sweep moves the iris once", sends(quick, iCard) == 1);
        ok("iris: a pause on a stop still sends that stop", sends(new long[] {0, 1500}, iCard) == 2
                && sends(new long[] {0, 1500}, iPage) == 2);
        ok("iris: the rest stays short (under a second)", iCard < 1000 && iPage < 1000);
        ok("iris: the same rest on the card and the page", iCard == iPage);
        ok("picture mode: its long rest kept", ChoiceStep.commitMs(FeatureId.PICTURE_MODE, page) == 700);
        ok("other rows: their own rest", ChoiceStep.commitMs(FeatureId.PICTURE_COLOR_TEMP, page) == page
                && ChoiceStep.commitMs(FeatureId.PICTURE_COLOR_TEMP, card) == card && ChoiceStep.commitMs(null, card) == card);
    }

    /** The sends of a row whose every step starts its rest again (ChoiceRow.changeTo, SliderRow): one per rest kept. */
    static int sends(long[] presses, long rest) {
        int n = 0;
        for (int i = 0; i < presses.length; i++) {
            if (i == presses.length - 1 || presses[i + 1] - presses[i] >= rest) n++;
        }
        return n;
    }
}
