// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * Lumen lowers the light for a screensaver and before the end of the sleep timer, and gives the level of the user back only over a level of
 * its own. Over any other it would undo what the user or the vendor has set in the meantime.
 */
public final class LampRulesTest {
    @Test void aScreensaverOwnsWhatIsAsLowAsItsOwnLight() {
        for (int level = -1; level <= 10; level++) {
            assertWithMessage("" + level).that(LampRules.dreamOwns(level, 3)).isEqualTo(level == 1 || level == 2 || level == 3);
        }
    }

    /** The steps of the timer go down from the level of the user, which is not one of them. */
    @Test void theTimerOwnsItsStepsAndNotTheLevelOfTheUser() {
        for (int level = -1; level <= 10; level++) {
            assertWithMessage("" + level).that(LampRules.fadeOwns(level, 1, 6)).isEqualTo(level >= 1 && level <= 5);
        }
    }
}
