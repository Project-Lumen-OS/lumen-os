// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** Which four places on a panel are the corners of a picture. */
public final class CornersTest {
    private static Corners corners(int... xy) {
        Corners c = new Corners(1920, 1080, 1919, 1079);
        for (int i = 0; i < 4; i++) c.set(i, xy[2 * i], xy[2 * i + 1]);
        return c;
    }

    @Test
    void theEdgeOfThePanelIsAPlaceAndNothingBehindIt() {
        Corners c = corners(0, 0, 1920, 0, 1920, 1080, 0, 1080);
        assertThat(c.plausible()).isTrue();
        assertThat(assertThrows(IllegalArgumentException.class, () -> c.set(Corners.TR, 1921, 0))).hasMessageThat().contains("not in 0..1920");
        assertThrows(IllegalArgumentException.class, () -> c.set(Corners.BL, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> c.set(4, 0, 0));
        assertThat(c.x(Corners.TR)).isEqualTo(1920);
    }

    @Test
    void aPictureHasItsCornersInOrderAndBendsInwardsNowhere() {
        assertThat(corners(100, 50, 1800, 10, 1900, 1000, 20, 1070).plausible()).isTrue();
        assertThat(corners(1800, 10, 100, 50, 1900, 1000, 20, 1070).plausible()).isFalse();       // left and right are the other way
        assertThat(corners(0, 0, 0, 1080, 1920, 1080, 1920, 0).plausible()).isFalse();             // another way round
        assertThat(corners(900, 800, 1919, 0, 1919, 1079, 0, 1079).plausible()).isFalse();         // a dent
        assertThat(new Corners(1920, 1080, 1919, 1079).plausible()).isFalse();
    }

    @Test
    void aCopyIsAnotherSet() {
        Corners c = corners(0, 0, 1919, 0, 1919, 1079, 0, 1079), d = c.copy().set(Corners.TL, 8, 8);
        assertThat(c.x(Corners.TL)).isEqualTo(0);
        assertThat(c.near(d, 8)).isTrue();
        assertThat(c.near(d, 7)).isFalse();
        assertThat(c.near(c.copy(), 0)).isTrue();
    }
}
