// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** For which corners the vendor's check has to be asked while a key moves one of them, and for which it has said yes already. */
public final class AcceptedLineTest {
    private static final int RIGHT = 1800;
    private final AcceptedLine line = new AcceptedLine();

    /** The picture with its top left corner there, and the top right one at {@code right}. */
    private static Corners corners(int x, int y, int right) {
        return new Corners(1920, 1080, 1919, 1079).set(Corners.TL, x, y).set(Corners.TR, right, 0).set(Corners.BR, 1900, 1000).set(Corners.BL, 0, 1000);
    }

    private static Corners at(int x, int y) { return corners(x, y, RIGHT); }

    private boolean asks(int x, int y) { return line.asks(at(x, y)); }

    @Test void nothingIsKnownBeforeTheFirstMove() {
        assertThat(asks(100, 50)).isTrue();
        line.took(at(100, 50), at(100, 50));                             // no corner has moved
        assertThat(asks(100, 50)).isTrue();
    }

    @Test void betweenTwoPlacesThatItTookThereIsNoQuestion() {
        line.took(at(100, 50), at(140, 50));
        for (int x : new int[] {100, 120, 140}) assertThat(asks(x, 50)).isFalse();
        for (int x : new int[] {99, 141}) assertThat(asks(x, 50)).isTrue();
        assertThat(asks(120, 51)).isTrue();                              // beside the line
    }

    @Test void theSameUpAndDown() {
        line.took(at(100, 90), at(100, 50));
        for (int y : new int[] {50, 70, 90}) assertThat(asks(100, y)).isFalse();
        for (int y : new int[] {49, 91}) assertThat(asks(100, y)).isTrue();
        assertThat(asks(101, 70)).isTrue();
    }

    @Test void theLineGrowsWithEveryPlaceOnIt() {
        line.took(at(100, 50), at(140, 50));
        line.took(at(140, 50), at(180, 50));
        line.took(at(180, 50), at(60, 50));
        for (int x : new int[] {60, 110, 150, 180}) assertThat(asks(x, 50)).isFalse();
        assertThat(asks(59, 50)).isTrue();
        assertThat(asks(181, 50)).isTrue();
    }

    @Test void aTurnOfTheKeyBeginsAnotherLine() {
        line.took(at(100, 50), at(140, 50));
        line.took(at(140, 50), at(140, 80));
        assertThat(asks(140, 65)).isFalse();
        assertThat(asks(120, 50)).isTrue();                              // the vendor said yes to it, for another line
    }

    @Test void whatItTookForOtherCornersSaysNothing() {
        line.took(at(100, 50), at(140, 50));
        assertThat(line.asks(corners(120, 50, 1700))).isTrue();
        line.took(corners(140, 50, 1700), corners(180, 50, 1700));        // the top right corner stands elsewhere since
        assertThat(line.asks(corners(150, 50, 1700))).isFalse();
        assertThat(line.asks(corners(110, 50, 1700))).isTrue();
        assertThat(asks(150, 50)).isTrue();
    }

    @Test void twoCornersOrBothDirectionsAtOnceAreNoLine() {
        line.took(at(100, 50), corners(140, 50, 1700));
        assertThat(line.asks(corners(140, 50, 1700))).isTrue();
        line.took(at(100, 50), at(140, 90));
        assertThat(asks(140, 90)).isTrue();
    }

    @Test void afterANoEveryPlaceIsAskedForUntilTheNextYes() {
        line.took(at(100, 50), at(140, 50));
        line.refused();
        assertThat(asks(120, 50)).isTrue();
        line.took(at(140, 50), at(130, 50));
        assertThat(asks(120, 50)).isFalse();
    }

    @Test void aResetForgetsTheLine() {
        line.took(at(100, 50), at(140, 50));
        line.refused();
        line.forget();
        assertThat(asks(120, 50)).isTrue();
        line.took(at(100, 50), at(140, 50));
        assertThat(asks(120, 50)).isFalse();
    }
}
