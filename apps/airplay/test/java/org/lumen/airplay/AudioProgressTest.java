/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** Where the music is between two words of the phone, which come at its start and at a jump and not each second. */
final class AudioProgressTest {
    private static final long SECOND = 44_100, T = 1_000_000;

    private final AudioProgress p = new AudioProgress();

    /** Ten seconds into a piece of three minutes. */
    private void tenSecondsIn() { assertThat(p.told(5 * SECOND, 15 * SECOND, 185 * SECOND, T)).isTrue(); }

    @Test void itGoesOnByItself() {
        assertThat(p.positionMs(T)).isEqualTo(0);
        tenSecondsIn();
        assertThat(p.durationMs()).isEqualTo(180_000);
        assertThat(p.positionMs(T)).isEqualTo(10_000);
        assertThat(p.positionMs(T + 30_000)).isEqualTo(40_000);
        assertThat(p.positionMs(T + 999_000)).isEqualTo(180_000);
    }

    /** A pause stays where the music is, not where the phone last told it. */
    @Test void aPauseStaysWhereTheMusicIs() {
        tenSecondsIn();
        p.play(false, T + 30_000);
        assertThat(p.playing()).isFalse();
        assertThat(p.positionMs(T + 30_000)).isEqualTo(40_000);
        assertThat(p.positionMs(T + 90_000)).isEqualTo(40_000);
        p.play(true, T + 90_000);
        assertThat(p.positionMs(T + 95_000)).isEqualTo(45_000);
        p.play(true, T + 95_000);                                // the key Play while it plays
        assertThat(p.positionMs(T + 96_000)).isEqualTo(46_000);
    }

    /** The clock of a phone has 32 bits and runs over in the middle of a piece. */
    @Test void theClockOfThePhoneRunsOver() {
        long start = 0xFFFFFFFFL - SECOND;
        assertThat(p.told(start, (start + 3 * SECOND) & 0xFFFFFFFFL, (start + 60 * SECOND) & 0xFFFFFFFFL, T)).isTrue();
        assertThat(p.positionMs(T)).isEqualTo(3_000);
        assertThat(p.durationMs()).isEqualTo(60_000);
    }

    @Test void valuesAroundAPauseSayNothing() {
        tenSecondsIn();
        assertThat(p.told(SECOND, SECOND, SECOND, T + 1_000)).isFalse();
        assertThat(p.told(10 * SECOND, 5 * SECOND, 100 * SECOND, T + 1_000)).isFalse();
        assertThat(p.positionMs(T + 1_000)).isEqualTo(11_000);
        assertThat(p.told(0, 65 * SECOND, 60 * SECOND, T)).isTrue();         // up to five seconds late is the end
        assertThat(p.positionMs(T)).isEqualTo(60_000);
    }

    @Test void theLengthOfTheTitleIsForWantOfABetterOne() {
        p.lengthOfTrack(0);
        assertThat(p.durationMs()).isEqualTo(0);
        p.lengthOfTrack(200_000);
        assertThat(p.durationMs()).isEqualTo(200_000);
        tenSecondsIn();
        p.lengthOfTrack(200_000);
        assertThat(p.durationMs()).isEqualTo(180_000);
        p.clear();
        assertThat(p.durationMs()).isEqualTo(0);
        assertThat(p.positionMs(T)).isEqualTo(0);
        assertThat(p.playing()).isFalse();
    }
}
