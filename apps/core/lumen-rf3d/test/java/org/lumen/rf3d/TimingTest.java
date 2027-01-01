// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The beat of the screen on the clock of the chip, with the noise that a projector has. */
class TimingTest {
    private static final double TICK = 312.5, FILM = 16666.6679;
    private final Random chance = new Random(3);
    private final List<String> said = new ArrayList<>();

    private static int u16(byte[] m, int at) { return (m[at] & 255) | (m[at + 1] & 255) << 8; }

    @Test
    void theBeaconHasTheInstantTheWindowsAndThePeriod() {
        byte[] m = Beacon.of(625 * 1000 + 37.4, FILM, 500);
        assertThat(m).hasLength(17);
        assertThat(u16(m, 0)).isEqualTo(1000);
        assertThat(u16(m, 4)).isEqualTo(37);
        assertThat(new int[] {u16(m, 6), u16(m, 8), u16(m, 10), u16(m, 12)}).isEqualTo(new int[] {500, 7833, 8833, 16167});
        assertThat(u16(m, 14)).isEqualTo(16666);
        assertThat((double) (m[16] & 255)).isWithin(1).of(171);
    }

    @Test
    void theClockOfTheChipComesRoundAfter27Bits() {
        assertThat(Beacon.of((1L << 27) * 625.0 + 1, FILM, 500)[3] & 0xf8).isEqualTo(0);
    }

    @Test
    void theClockIsFoundThroughSlowAnswers() {
        double offset = 7.3e8, rate = 1 + 12e-6, at = 5e10, round = (1L << 28) * TICK;
        ChipClock c = new ChipClock();
        for (int i = 0; i < 400; i++) {
            at += 40_000 + chance.nextInt(2_000);
            double way = 1_200 + chance.nextInt(chance.nextInt(4) == 0 ? 3_000 : 120);
            c.heard((long) (at * 1000), (long) ((at + way) * 1000), (long) Math.floor((offset + (at + way / 2) * rate) / TICK) & (1L << 28) - 1);
        }
        assertThat(c.known()).isTrue();
        // half a tick is always missing: the chip counts whole ones
        assertThat(c.at(at) % round).isWithin(60).of((offset + at * rate) % round - TICK / 2);
    }

    @Test
    void theBeatIsFoundThroughLostFramesAndFollowsAnotherMode() {
        Frames f = new Frames(said::add);
        for (int i = 0; i < 2_000; i++) if (chance.nextInt(9) != 0) f.seen((long) ((1e10 + i * FILM + chance.nextGaussian() * 30) * 1000));
        assertThat(f.periodUs()).isWithin(0.2).of(FILM);
        assertThat(f.pairBefore(1e10 + 2005.5 * FILM)).isWithin(40).of(1e10 + 2005 * FILM);
        for (int i = 0; i < 400; i++) f.seen((long) ((5e10 + i * 20_000.0) * 1000));
        assertThat(f.periodUs()).isWithin(0.5).of(20_000);
    }

    /** The vsyncs of the new screen may lie on the line of the old one, all of them or every second one. */
    @Test
    void anotherRateOnTheSameLineIsNoticed() {
        for (double[] change : new double[][] {{120, 24}, {24, 120}, {60, 30}, {30, 60}, {120, 60}, {60, 120}, {24, 60}}) {
            Frames f = new Frames(said::add);
            double us = 1e10;
            for (double hertz : change) for (int i = 0; i < 300; i++) f.seen((long) ((us += 1e6 / hertz) * 1000));
            assertWithMessage(change[0] + " to " + change[1]).that(f.periodUs()).isWithin(1).of(1e6 / change[1]);
            assertThat(f.known(us)).isTrue();
        }
    }

    /** At 120 Hz a pair has two vsyncs, and it has to be the same one of them each time. */
    @Test
    void theEyesDoNotChangeWithTheBeacon() {
        Frames f = new Frames(said::add);
        double each = FILM / 2;
        for (int i = 0; i < 1_000; i++) f.seen((long) ((1e10 + i * each) * 1000));
        double first = f.pairBefore(1e10 + 999.2 * each);
        assertThat(f.pairUs()).isWithin(0.1).of(FILM);
        for (int i = 1; i < 40; i++) assertThat(((f.pairBefore(1e10 + (999.2 + i) * each) - first) / FILM + 0.01) % 1).isWithin(0.02).of(0.01);
    }
}
