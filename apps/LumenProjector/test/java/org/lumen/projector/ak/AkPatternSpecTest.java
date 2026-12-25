// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** The corners that the vendor reports for the auto keystone (109), as the view draws them. */
final class AkPatternSpecTest {
    /** One run of a Z9X, whose interface has 1920 x 1080: the corners in the units of the stock, and those of the panel, twice as large. */
    private static final float[] STOCK = {86, 180, 1800, 52, 11, 1016, 1899, 1034}, PANEL = {172, 360, 3600, 104, 22, 2032, 3798, 2068};

    private static void factor(float want, float[] corners, int width, int height) {
        float[] f = AkPatternSpec.cornerScale(corners, width, height);
        assertThat(f).usingTolerance(0.001).containsExactly(new float[] {want, want}).inOrder();
    }

    @Test void theUnitsOfTheStockGrowWithTheView() {
        factor(1, STOCK, 1920, 1080);
        factor(4 / 3f, STOCK, 2560, 1440);
        factor(2, STOCK, 3840, 2160);
        factor(2, new float[] {0, 0, 1920, 0, 0, 1080, 1920, 1080}, 3840, 2160);
        factor(2, new float[] {0, 0, 2100, 0, 0, 1180, 2100, 1180}, 3840, 2160);         // a little beyond the frame is still in it
    }

    @Test void cornersFarBeyondTheFrameOfTheStockArePixelsOfTheView() {
        factor(1, PANEL, 3840, 2160);
        factor(1, new float[] {115, 240, 2400, 69, 15, 1355, 2532, 1379}, 2560, 1440);
        factor(1, new float[] {900, 500, 2950, 520, 1000, 1700, 2850, 1650}, 3840, 2160);
        factor(1, new float[] {300, 200, 1800, 150, 250, 1900, 1850, 1950}, 3840, 2160); // only the height
    }

    @Test void aViewAsLargeAsTheStockNeverAsks() { factor(1, PANEL, 1920, 1080); }

    @Test void withoutFourCornersTheViewAloneCounts() {
        factor(2, null, 3840, 2160);
        factor(2, new float[] {1, 2, 3}, 3840, 2160);
    }
}
