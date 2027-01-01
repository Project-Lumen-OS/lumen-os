// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The eyes never change sides by themselves: a pair goes on at the same one of two vsyncs when the beat of the screen jumps. */
class EyesTest {
    private static final double PAIR = 16_666.6679;
    private final List<String> said = new ArrayList<>();

    /** A screen whose first vsync is the left eye, and what the glasses would be told. */
    private final class Screen {
        final Frames frames = new Frames(said::add);
        final Random chance;
        double us, left;

        Screen(long seed) {
            chance = new Random(seed);
            us = left = 1e10 + chance.nextInt(1_000_000);
        }

        /** {@code n} vsyncs, two for each pair, with the noise of a projector and a lost one now and then. */
        void at120(int n, double pair) {
            for (int i = 0; i < n; i++) {
                seen();
                us += pair / 2;
                if (us - left > pair * 0.75) left = us;
                told(pair);
            }
        }

        void at60(int n, double pair) {
            us = left;
            for (int i = 0; i < n; i++) {
                seen();
                us += pair;
                left = us;
                told(pair);
            }
        }

        private void seen() { if (chance.nextInt(40) != 0) frames.seen((long) ((us + chance.nextGaussian() * 30) * 1_000)); }

        /** The picture moves against the clock, the eyes go on in their order. */
        void jumps(double by) {
            us += by;
            left += by;
        }

        int asked, wrong;

        private void told(double pair) {
            double now = us + 1_000;
            if (!frames.known(now)) return;
            asked++;
            if (Math.abs(Math.IEEEremainder(frames.pairBefore(now) - left, pair)) > pair / 4) wrong++;
        }
    }

    @FunctionalInterface private interface Scene { void plays(Screen s); }

    /** The count begins at either eye, so the first one that it takes is the right one. */
    private void same(Scene scene) {
        for (int seed = 0; seed < 60; seed++) {
            Screen s = new Screen(seed);
            s.at120(200 + seed, PAIR);
            boolean first = s.wrong > 0;
            assertWithMessage("the beginning of " + seed).that(s.wrong).isEqualTo(first ? s.asked : 0);
            s.asked = s.wrong = 0;
            scene.plays(s);
            assertThat(s.asked).isGreaterThan(200);
            assertWithMessage("seed " + seed + ", told " + s.asked + ": " + said).that(s.wrong).isEqualTo(first ? s.asked : 0);
        }
    }

    @Test void overAJumpOfTheBeat() {
        same(s -> {
            s.jumps(1_500);
            s.at120(400, PAIR);
            s.jumps(-1_700);
            s.at120(400, PAIR);
        });
        assertThat(said).isNotEmpty();
        assertThat(said.stream().filter(line -> line.contains("changed sides")).toList()).isEmpty();
    }

    /** What Android says of a screen on which nothing moves. */
    @Test void overABeatThatIsToldBadly() {
        same(s -> {
            for (int i = 0; i < 4; i++) {
                s.at120(700, 1e6 / 59.99);
                s.at120(700, 1e6 / 60.06);
            }
        });
        assertThat(said).isNotEmpty();
        assertThat(said.stream().filter(line -> line.contains("changed sides")).toList()).isEmpty();
    }

    @Test void overTenSecondsWithoutAVsync() {
        same(s -> {
            s.us += 600 * PAIR;
            s.left += 600 * PAIR;
            s.at120(600, PAIR);
        });
    }

    /** 1 January 2027, RS30 Pro Flagship: the menu has 120 Hz and a picture in 3D 60. The count of the menu had begun at the right eye, and the film had its eyes on the wrong sides until somebody swapped them. */
    @Test void at60HertzTheSidesAreKnown() {
        for (int seed = 0; seed < 60; seed++) {
            Screen s = new Screen(seed);
            s.at120(200 + seed, PAIR);
            boolean first = s.wrong > 0;
            s.at60(70, PAIR);                                   // until it is counted the glasses go on as before
            s.asked = s.wrong = 0;
            s.at60(300, PAIR);
            s.jumps(1_200);
            s.at60(300, PAIR);
            s.at120(400, PAIR);
            assertThat(s.asked).isGreaterThan(900);
            assertWithMessage("seed " + seed + (first ? ", begun at the right eye: " : ": ") + said).that(s.wrong).isEqualTo(0);
        }
        assertThat(said.stream().filter(line -> line.contains("changed sides")).toList()).isEmpty();
    }

    /** In between the glasses go on with the beat that was, but not for ever. */
    @Test void theOldBeatHoldsWhileTheNewOneIsCounted() {
        Screen s = new Screen(1);
        s.at120(300, PAIR);
        double last = s.us;
        s.jumps(1_500);
        s.at120(35, PAIR);
        assertThat(s.frames.words()).contains(" frames");
        assertThat(s.frames.known(s.us)).isTrue();
        assertThat(s.frames.pairUs()).isWithin(1).of(PAIR);
        assertThat(s.frames.known(last + 9_900_000)).isTrue();
        assertThat(s.frames.known(last + 10_100_000)).isFalse();
    }

    @Test void whatNobodyCanKnowIsSaid() {
        Screen s = new Screen(2);
        s.at120(300, PAIR);
        s.jumps(1_200 * PAIR + PAIR / 4);
        s.at120(300, PAIR);
        assertThat(s.frames.known(s.us)).isTrue();
        assertThat(said).hasSize(1);
        assertThat(said.get(0)).contains("the eyes may have changed sides");
    }
}
