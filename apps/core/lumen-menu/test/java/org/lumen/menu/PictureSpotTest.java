// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** Where the picture stands in the panel: the vendor's corners and its four checks, and corners that make no picture are none. */
public final class PictureSpotTest {
    private static final int W = 3840, H = 2160;

    private static PictureSpot of(int ways, int... corners) { return PictureSpot.of(corners, W, H, ways); }

    @Test public void theWholePictureFillsThePanel() {
        PictureSpot s = of(0, 0, 0, 3839, 0, 3839, 2159, 0, 2159);       // as the vendor reports it: the last pixels, not the edge
        assertThat(s.known()).isTrue();
        assertThat(s.full()).isTrue();
        assertThat(s.x(PictureSpot.TL)).isEqualTo(0f);
        assertThat(s.y(PictureSpot.BR)).isWithin(1e-3f).of(2159f / H);
    }

    @Test public void aSmallerPictureAtTheRightEdgeCanGoTheOtherWays() {
        PictureSpot s = of(PictureSpot.ways(0, 0, 0, -1), 700, 216, 3772, 216, 3772, 1944, 700, 1944);
        assertThat(s.x(PictureSpot.TL)).isWithin(1e-3f).of(700f / W);
        assertThat(s.fill()).isWithin(1e-3f).of(0.8f * 0.8f);
        assertThat(s.full()).isFalse();
        assertThat(s.ways()).isEqualTo(PictureSpot.UP | PictureSpot.DOWN | PictureSpot.LEFT);
        assertThat(s.can(PictureSpot.RIGHT)).isFalse();
        assertThat(s.withWays(PictureSpot.ALL).samePlace(s)).isTrue();
        assertThat(s.withWays(PictureSpot.ALL).ways()).isEqualTo(PictureSpot.ALL);
    }

    /** From the log of a Z9X. */
    @Test public void theFormOfAKeystoneIsAPicture() {
        PictureSpot s = of(PictureSpot.ALL, 200, 300, 3594, 14, 3798, 1968, 86, 2108);
        assertThat(s.known()).isTrue();
        assertThat(s.full()).isFalse();
    }

    @Test public void cornersThatMakeNoPictureAreUnknownAndTheWaysStay() {
        int[][] bad = {null, new int[7], new int[8], {0, 0, 3841, 0, 3839, 2159, 0, 2159}, {-1, 0, 3839, 0, 3839, 2159, 0, 2159},
                {0, 0, 3839, 2159, 3839, 0, 0, 2159}, {0, 0, 3839, 0, 1200, 700, 0, 2159}, {1900, 1000, 2000, 1000, 2000, 1060, 1900, 1060}};
        for (int[] corners : bad) {
            PictureSpot s = PictureSpot.of(corners, W, H, 3);
            assertThat(s.known()).isFalse();
            assertThat(s.ways()).isEqualTo(3);
        }
        assertThat(PictureSpot.of(new int[] {0, 0, 1, 0, 1, 1, 0, 1}, 0, H, 0).known()).isFalse();
        assertThat(PictureSpot.UNKNOWN.full()).isTrue();                  // nothing is shown as free
        assertThat(Float.isNaN(PictureSpot.UNKNOWN.x(PictureSpot.TL))).isTrue();
    }

    @Test public void onlyAZeroOfTheVendorIsAWay() {
        assertThat(PictureSpot.ways(0, 0, 0, 0)).isEqualTo(PictureSpot.ALL);
        assertThat(PictureSpot.ways(-1, -1, -1, -1)).isEqualTo(0);
        assertThat(PictureSpot.ways(5, 0, 0, 0)).isEqualTo(PictureSpot.ALL & ~PictureSpot.UP);
        assertThat(PictureSpot.UNKNOWN.withWays(0xFF).ways()).isEqualTo(PictureSpot.ALL);
    }
}
