// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** How often the projector hears of a pick that the arrows make. */
final class ChoiceStepTest {
    /**
     * The iris moves once per sweep, as stock (Lumen's iris clicked on an RS30 Flagship, stock's moved smoothly). Stock sends one SetIrisLevel per pick; every Lumen step that rests its row's delay is sent, and the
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
