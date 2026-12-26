// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The levels of the dynamic black, and the slider that tunes them. */
final class DynamicBlackTest {
    @Test
    void everyLevelHasItsWord() {
        String[] words = {null, "low", "medium", "high", null};
        for (int level = 0; level < words.length; level++) {
            assertWithMessage("" + level).that(DynamicBlack.token(level)).isEqualTo(words[level]);
            assertWithMessage("" + level).that(DynamicBlack.isLevel(level)).isEqualTo(words[level] != null);
            if (words[level] != null) assertThat(DynamicBlack.level(words[level])).isEqualTo(level);
        }
        for (String none : new String[] {null, "off", "on"}) assertThat(DynamicBlack.level(none)).isEqualTo(-1);
    }

    @Test
    void everyPlaceOfTheSliderIsAShareOfTwoThousand() {
        for (int at = -45; at <= 45; at++) {
            boolean on = at >= -40 && at <= 40;
            double number = DynamicBlack.vendor(at);
            assertThat(number).isWithin(1e-12).of(at / 2000.0);
            assertWithMessage("" + at).that(DynamicBlack.isTuning(at)).isEqualTo(on);
            assertWithMessage("" + at).that(DynamicBlack.isVendor(number)).isEqualTo(on);
            assertWithMessage("" + at).that(DynamicBlack.tuning(number)).isEqualTo(on ? (Integer) at : null);
        }
        assertThat(DynamicBlack.tuning(-0.020249)).isEqualTo(-40);
        assertThat(DynamicBlack.tuning(0.020249)).isEqualTo(40);
        for (double none : new double[] {-0.02025, 0.02025, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertWithMessage("" + none).that(DynamicBlack.tuning(none)).isNull();
            assertWithMessage("" + none).that(DynamicBlack.isVendor(none)).isFalse();
        }
    }
}
