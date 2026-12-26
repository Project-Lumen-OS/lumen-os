// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** The scale of the zoom dial as the stock CompositeDialView draws it: how far a place turns it, its ticks and its ratios. */
public final class ZoomDialTest {
    private static final float NEAR = 1e-3f;

    /** A Z9X (zoom.ini zoomRatio 130, zoomLimitRatio 132): a limit position, twelve steps of the lens, 36 digital ones. */
    private final ZoomDial z9x = new ZoomDial(1, 13, 49, 130, 132);

    private static int count(ZoomDial d, int kind) {
        int n = 0;
        for (float[] t : d.ticks()) if (t[1] == kind) n++;
        return n;
    }

    /** From the place 0 once round the circle, none twice and none back on 0. */
    private static void assertRound(ZoomDial d) {
        float[][] t = d.ticks();
        assertThat(t[0][0]).isWithin(NEAR).of(0);
        for (int i = 1; i < t.length; i++) assertThat(t[i][0]).isGreaterThan(t[i - 1][0]);
        assertThat(t[t.length - 1][0]).isLessThan(360f);
    }

    /** Every 0.05x is a long tick with its ratio beside it. */
    private static void assertLabelsOnLongTicks(ZoomDial d) {
        for (int ratio : d.labels()) {
            boolean there = false;
            for (float[] t : d.ticks()) there |= t[1] == ZoomDial.MAJOR && Math.abs(t[0] - d.labelAngle(ratio)) < 0.01f;
            assertThat(there).isTrue();
        }
    }

    @Test public void eachPartOfTheDialHasItsOwnStep() {
        float[][] want = {{0, 0}, {1, 4.8f}, {2, 10.8f}, {13, 76.8f}, {14, 78.8f}, {49, 148.8f}, {-3, 0}, {60, 148.8f}};
        for (float[] w : want) assertThat(z9x.angle((int) w[0])).isWithin(NEAR).of(w[1]);
        assertThat(z9x.span()).isWithin(NEAR).of(148.8f);
    }

    @Test public void theRatiosStandAlongTheLens() {
        assertThat(z9x.labels()).isEqualTo(new int[] {130, 125, 120, 115, 110, 105, 100});
        assertThat(z9x.labelAngle(130)).isWithin(NEAR).of(4.8f);
        assertThat(z9x.labelAngle(100)).isWithin(NEAR).of(z9x.angle(13));
        assertLabelsOnLongTicks(z9x);
        String[][] texts = {{"130", "1.3x"}, {"125", "1.25x"}, {"100", "1.0x"}, {"105", "1.05x"}, {"200", "2.0x"}};
        for (String[] t : texts) assertThat(ZoomDial.label(Integer.parseInt(t[0]))).isEqualTo(t[1]);
    }

    @Test public void theTicksGoOnceRoundTheCircle() {
        assertThat(count(z9x, ZoomDial.FINE)).isEqualTo(4 + 54);
        assertThat(count(z9x, ZoomDial.MAJOR)).isEqualTo(7);
        assertThat(count(z9x, ZoomDial.DIGITAL)).isEqualTo(36);
        assertThat(count(z9x, ZoomDial.GREY) + count(z9x, ZoomDial.GREY_LONG)).isEqualTo(210);
        assertThat(count(z9x, ZoomDial.GREY_LONG)).isEqualTo(21);
        assertRound(z9x);
        assertThat(ZoomDial.onScale(new float[] {80, ZoomDial.DIGITAL})).isTrue();
        assertThat(ZoomDial.onScale(new float[] {200, ZoomDial.GREY_LONG})).isFalse();
        assertThat(ZoomDial.longTick(new float[] {4.8f, ZoomDial.MAJOR})).isTrue();
        assertThat(ZoomDial.longTick(new float[] {80, ZoomDial.DIGITAL})).isFalse();
    }

    /** An X50 Ultra: 94 steps from 2.07x, which is no mark of the scale itself, and 40 digital ones. */
    @Test public void aLensThatStartsBetweenTwoMarks() {
        ZoomDial d = new ZoomDial(1, 95, 135, 207, 209);
        int[] labels = d.labels();
        assertThat(labels[0]).isEqualTo(205);
        assertThat(labels[labels.length - 1]).isEqualTo(100);
        assertLabelsOnLongTicks(d);
        assertThat(d.labelAngle(100)).isWithin(0.01f).of(d.angle(95));
        assertRound(d);
    }

    /** Two turns of the scale over each other could not be read. */
    @Test public void aLongScaleStaysWithinTheCircle() {
        ZoomDial d = new ZoomDial(0, 100, 200, 300, 300);
        assertThat(d.span()).isWithin(NEAR).of(ZoomDial.LONGEST);
        assertLabelsOnLongTicks(d);
        assertRound(d);
    }

    @Test public void withoutTheRatiosEachPlaceIsALongTick() {
        ZoomDial d = new ZoomDial(13, 49);
        assertThat(d.angle(1)).isWithin(NEAR).of(6);
        assertThat(d.angle(13)).isWithin(NEAR).of(78);
        assertThat(d.labels()).isEmpty();
        assertThat(count(d, ZoomDial.MAJOR)).isEqualTo(14);
        assertThat(count(d, ZoomDial.FINE)).isEqualTo(13 * 4);
        assertRound(d);
        assertThat(new ZoomDial(1, 13, 49, 0, 0).angle(1)).isWithin(NEAR).of(6);
    }

    /** The Play 6: the whole dial is digital. */
    @Test public void aProjectorWithoutALens() {
        ZoomDial d = new ZoomDial(0, 0, 20, 0, 0);
        assertThat(d.span()).isWithin(NEAR).of(40);
        assertThat(count(d, ZoomDial.DIGITAL)).isEqualTo(20);
        assertRound(d);
    }

    /** The Z9X HB, and one whose lens refused its last step: the ratios stay where they are. */
    @Test public void aDialThatLostAPlaceSpansTheSameRatios() {
        assertThat(new ZoomDial(1, 13, 13, 130, 132).span()).isWithin(NEAR).of(76.8f);
        ZoomDial d = new ZoomDial(1, 12, 12, 130, 132);
        assertThat(d.span()).isWithin(NEAR).of(76.8f);
        assertThat(d.angle(2) - d.angle(1)).isWithin(NEAR).of(72f / 11);
        assertThat(d.labels()).hasLength(7);
    }

    @Test public void aRatioIsReadAsTheStockDoes() {
        int[][] want = {{130, 200, 130}, {100, 200, 125}, {-1, 200, 125}, {250, 200, 200}, {250, 400, 250}};
        for (int[] w : want) assertThat(ZoomDial.ratio(w[0], w[1])).isEqualTo(w[2]);
    }

    @Test public void theScaleTurnsUnderTheNeedle() {
        float[][] want = {{78, 78, 0}, {84, 78, 6}, {72, 78, -6}, {10, 300, 70}, {300, 10, -70}};
        for (float[] w : want) assertThat(ZoomDial.screen(w[0], w[1])).isWithin(NEAR).of(w[2]);
        float[][] fade = {{0, 1}, {90, 1}, {-90, 1}, {120, 0.5f}, {180, 0}};
        for (float[] f : fade) assertThat(ZoomDial.fade(f[0])).isWithin(NEAR).of(f[1]);
    }

    @Test public void theTurnEasesAndArrives() {
        assertThat(ZoomDial.ease(0, 10)).isWithin(NEAR).of(1);
        assertThat(ZoomDial.ease(10, 0)).isWithin(NEAR).of(9);
        float at = 0;
        int frames = 0;
        for (; at != 6 && frames < 1_000; frames++) at = ZoomDial.ease(at, 6);
        assertThat(at).isEqualTo(6f);
        assertThat(frames).isLessThan(130);                              // about 1.6 s, as the stock
    }

    @Test public void partsInTheWrongOrderAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new ZoomDial(5, 4));
        assertThrows(IllegalArgumentException.class, () -> new ZoomDial(3, 2, 9, 130, 132));
    }
}
