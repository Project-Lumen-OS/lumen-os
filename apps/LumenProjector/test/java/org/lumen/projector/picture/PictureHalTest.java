// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;

import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

/** The numbers that the picture page of an MT9681 may send. */
class PictureHalTest {
    @Test void theLightHasTenLevels() { assertThat(IntStream.range(-1, 13).filter(PictureHal::isLight).toArray()).isEqualTo(IntStream.rangeClosed(1, 10).toArray()); }

    @Test void aPictureItemGoesFromZeroToAHundred() {
        assertThat(IntStream.range(-2, 103).filter(PictureHal::isPicture).toArray()).isEqualTo(IntStream.rangeClosed(0, 100).toArray());
    }
}
