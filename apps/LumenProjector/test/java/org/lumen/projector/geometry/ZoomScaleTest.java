// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The one zoom dial with the numbers of real units: the Z9X HB, the Z9X with its digital steps, the X50. */
public final class ZoomScaleTest {
    private static final ZoomScale.Bounds SMALL = new ZoomScale.Bounds(64, 4, 200), BIG = new ZoomScale.Bounds(200, 16, 400);

    private static ZoomScale hb() { return new ZoomScale(SMALL, 12, 1, 0, 0); }

    private static ZoomScale z9x() { return new ZoomScale(SMALL, 12, 1, 0, 36); }

    private static String move(ZoomScale s, int progress, int dir) { return String.valueOf(s.move(progress, dir)); }

    /** optical step, limit read, digital step, position, size */
    @ParameterizedTest
    @CsvSource({"0, -1, 0, 0, 50", "0, 0, 0, 1, 49", "7, 0, 0, 8, 42", "12, 0, 0, 13, 37", "12, 0, 1, 14, 36", "12, 0, 36, 49, 1"})
    public void everyReadHasOnePosition(int optical, int limit, int digital, int position, int size) {
        assertThat(z9x().progress(optical, limit, digital)).isEqualTo(position);
        assertThat(z9x().stockProgress(optical, limit, digital)).isEqualTo(position);
        assertThat(z9x().sizeNumber(position)).isEqualTo(size);
    }

    @ParameterizedTest
    @CsvSource({"13, 0, 0", "-1, 0, 0", "0, -2, 0", "0, 1, 0", "3, -1, 0", "11, 0, 1", "12, -1, 1", "12, 0, 37", "12, 0, -1"})
    public void readsThatDoNotAgreeHaveNone(int optical, int limit, int digital) {
        assertThat(z9x().progress(optical, limit, digital)).isEqualTo(-1);
    }

    /** From a position with one press smaller (+1) or bigger (-1): the call of that part. */
    @ParameterizedTest
    @CsvSource({"0, 1, LIMIT(0)", "1, -1, LIMIT(-1)", "1, 1, OPTICAL(1)", "2, -1, OPTICAL(0)", "12, 1, OPTICAL(12)", "13, -1, OPTICAL(11)",
        "13, 1, DIGITAL(1)", "14, -1, DIGITAL(0)", "48, 1, DIGITAL(36)", "49, -1, DIGITAL(35)", "0, -1, null", "49, 1, null",
        "-1, 1, null", "50, -1, null"})
    public void aPressIsTheOneCallOfItsPart(int position, int dir, String step) {
        assertThat(move(z9x(), position, dir)).isEqualTo(step);
    }

    /** Whoever follows the calls comes through every position, both ways. */
    @Test
    public void theCallsLeadThroughTheWholeDial() {
        for (ZoomScale s : new ZoomScale[] {hb(), z9x(), new ZoomScale(BIG, 94, 1, 0, 40), new ZoomScale(BIG, 94, 3, -5, 40), new ZoomScale(BIG, 10, 0, 0, 0)}) {
            for (int dir : new int[] {1, -1}) {
                int at = dir > 0 ? 0 : s.last();
                int[] read = {at < s.limit() ? 0 : dir > 0 ? 0 : s.max(), dir > 0 ? -s.limit() : 0, dir > 0 ? digital(s, 0) : digital(s, s.digital())};
                for (ZoomScale.Step step; (step = s.move(at, dir)) != null; at += dir) {
                    read[step.part == ZoomScale.Part.OPTICAL ? 0 : step.part == ZoomScale.Part.LIMIT ? 1 : 2] = step.value;
                    assertThat(s.progress(read[0], read[1], read[2])).isEqualTo(at + dir);
                }
                assertThat(at).isEqualTo(dir > 0 ? s.last() : 0);
            }
        }
    }

    /** The digital value after {@code steps} steps, asked from the dial itself. */
    private static int digital(ZoomScale s, int steps) {
        if (s.digital() == 0) return 0;
        return s.move(s.opticalLast() + 1, -1).value + steps;
    }

    /** The X50 vendor may leave a digital step while the lens is not at its end: the stock dial still has a place for it. */
    @ParameterizedTest
    @CsvSource({"3, 0, 6, 6", "9, 0, 6, 19", "10, 0, 6, 19", "7, 0, 3, 10", "5, -2, 0, 8", "0, -3, 0, 0", "0, -4, 0, 3"})
    public void theStockDialPlacesReadsThatDoNotAgree(int optical, int limit, int digital, int position) {
        assertThat(new ZoomScale(BIG, 10, 3, 0, 6).stockProgress(optical, limit, digital)).isEqualTo(position);
        assertThat(new ZoomScale(BIG, 10, 3, -5, 1).stockProgress(optical, limit, digital - 5)).isEqualTo(position);
    }

    /** A tester's HB said "of 15" and never reached 1. */
    @Test
    public void anEndTheLensRefusesIsNoPosition() {
        ZoomScale small = new ZoomScale(SMALL, 13, 1, 0, 0);
        assertThat(small.refusedAtEnd(13, 1)).isTrue();
        assertThat(small.positions()).isEqualTo(14);
        assertThat(small.max()).isEqualTo(12);
        assertThat(small.digital()).isEqualTo(0);
        assertThat(small.sizeNumber(13)).isEqualTo(1);
        ZoomScale big = new ZoomScale(SMALL, 12, 2, 0, 0);
        assertThat(big.refusedAtEnd(1, -1)).isTrue();
        assertThat(big.progress(0, -1, 0)).isEqualTo(0);
        ZoomScale tail = z9x();
        assertThat(tail.refusedAtEnd(48, 1)).isTrue();
        assertThat(tail.digital()).isEqualTo(35);
        assertThat(tail.max()).isEqualTo(12);
        assertThat(tail.refusedAtEnd(30, 1)).isFalse();
        assertThat(tail.refusedAtEnd(11, 1)).isFalse();
        assertThat(tail.refusedAtEnd(12, 1)).isTrue();                        // the lens ends one step earlier, and the digital steps begin there
        assertThat(tail.max()).isEqualTo(11);
        assertThat(tail.digital()).isEqualTo(35);
        assertThat(tail.progress(11, 0, 1)).isEqualTo(13);
        assertThat(hb().refusedAtEnd(5, -1)).isFalse();
        assertThat(hb().refusedAtEnd(12, 0)).isFalse();                       // no press, no end
        assertThat(z9x().refusedAtEnd(48, 0)).isFalse();
        assertThat(hb().refusedAtEnd(1, 0)).isFalse();
    }

    /** What is left of a dial stays one: two steps of the lens, and no position before the first. */
    @Test
    public void theLastStepsOfALensAreNotDropped() {
        ZoomScale two = new ZoomScale(SMALL, 1, 0, 0, 0);
        assertThat(two.refusedAtEnd(0, 1)).isFalse();
        assertThat(two.positions()).isEqualTo(2);
        ZoomScale noLimit = new ZoomScale(SMALL, 12, 0, 0, 0);
        assertThat(noLimit.refusedAtEnd(1, -1)).isFalse();
        assertThat(noLimit.positions()).isEqualTo(13);
    }

    @Test
    public void valuesAtTheBoundsAreADial() {
        ZoomScale most = new ZoomScale(SMALL, 64, 4, 0, 200);
        assertThat(most.max()).isEqualTo(64);
        assertThat(most.limit()).isEqualTo(4);
        assertThat(most.digital()).isEqualTo(200);
        ZoomScale digitalAlone = new ZoomScale(SMALL, 0, 0, 0, 8);
        assertThat(digitalAlone.positions()).isEqualTo(9);
    }

    @Test
    public void valuesPastTheBoundsAreNoDial() {
        assertThat(new ZoomScale(SMALL, 12, 9, 0, 0).limit()).isEqualTo(0);
        assertThat(new ZoomScale(SMALL, 12, -1, 0, 0).limit()).isEqualTo(0);
        assertThat(new ZoomScale(SMALL, 12, 1, 0, 201).digital()).isEqualTo(0);
        assertThat(new ZoomScale(BIG, 10, 1, 6, 0).digital()).isEqualTo(0);      // a range the wrong way round
        assertThrows(IllegalArgumentException.class, () -> new ZoomScale(SMALL, 65, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new ZoomScale(SMALL, -1, 1, 0, 0));
        assertThat(z9x().isDigital(13)).isFalse();
        assertThat(z9x().isDigital(14)).isTrue();
        assertThat(z9x().isDigital(49)).isTrue();
        assertThat(z9x().isDigital(50)).isFalse();
    }
}
