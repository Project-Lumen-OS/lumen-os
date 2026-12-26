// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.lumen.menu.PictureSpot;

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

    /** Each of these four bends inwards nowhere, and two corners stand above or beside each other that may not. */
    @Test
    void twoCornersOfOneSideAreNeverInLineTheOtherWay() {
        assertThat(corners(100, 50, 100, 0, 1000, 900, 200, 900).plausible()).isFalse();
        assertThat(corners(200, 0, 1000, 0, 100, 900, 100, 850).plausible()).isFalse();
        assertThat(corners(50, 100, 900, 200, 900, 1000, 0, 100).plausible()).isFalse();
        assertThat(corners(0, 200, 850, 100, 900, 100, 0, 1000).plausible()).isFalse();
    }

    @Test
    void aCornerInTheMiddleOfASideMakesATriangle() {
        assertThat(corners(0, 0, 1000, 0, 1000, 1000, 500, 500).plausible()).isFalse();
    }

    /** The screen that moves the picture draws it where the vendor has it. */
    @Test
    void thePictureInItsPanel() {
        PictureSpot s = Corners.spot(corners(192, 108, 1728, 0, 1920, 1080, 0, 864), new int[] {0, -1, 0, -1});
        assertThat(s.x(PictureSpot.TL)).isWithin(1e-4f).of(0.1f);
        assertThat(s.y(PictureSpot.TL)).isWithin(1e-4f).of(0.1f);
        assertThat(s.x(PictureSpot.TR)).isWithin(1e-4f).of(0.9f);
        assertThat(s.y(PictureSpot.BR)).isWithin(1e-4f).of(1f);
        assertThat(s.y(PictureSpot.BL)).isWithin(1e-4f).of(0.8f);
        assertThat(s.ways()).isEqualTo(PictureSpot.UP | PictureSpot.LEFT);
    }

    @Test
    void cornersThatWereNotReadHaveNoPlaceAndStillHaveWays() {
        PictureSpot s = Corners.spot(null, new int[] {-1, 0, -1, 0});
        assertThat(s.known()).isFalse();
        assertThat(s.ways()).isEqualTo(PictureSpot.DOWN | PictureSpot.RIGHT);
    }

    /** A report of a user is read by these words. */
    @Test
    void theLogSaysWhereTheyAre() {
        Corners c = corners(1, 2, 3, 4, 5, 6, 7, 8);
        assertThat(c.toString()).isEqualTo("Corners{TL 1,2 TR 3,4 BR 5,6 BL 7,8}");
        assertThat(c.raw()).isEqualTo("-");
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
