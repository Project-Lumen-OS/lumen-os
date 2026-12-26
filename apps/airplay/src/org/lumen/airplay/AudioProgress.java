/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

/** Where the music of a phone is (plain Java, times of the elapsed clock in ms). A phone tells it now and then, between two of them it goes on. */
final class AudioProgress {
    /** The clock of AirPlay: samples of 44.1 kHz in 32 bits, which run over. */
    private static final long RATE = 44_100;
    /** A position so much past the end is a value around a pause or a resume. */
    private static final long PAST_END_MS = 5_000;

    private long posMs, durMs, at;
    private boolean playing;

    /** False for values that say nothing. */
    boolean told(long start, long current, long end, long now) {
        long pos = ms(current - start), dur = ms(end - start);
        if (dur <= 0 || pos > dur + PAST_END_MS) return false;
        posMs = pos;
        durMs = dur;
        at = now;
        playing = true;
        return true;
    }

    private static long ms(long samples) { return (samples & 0xFFFFFFFFL) * 1000L / RATE; }

    /** The length that comes with the title counts until the phone tells one with the place. */
    void lengthOfTrack(long ms) {
        if (ms > 0 && durMs <= 0) durMs = ms;
    }

    void begins() { playing = true; }

    /** The user pressed play or pause here; the phone follows. */
    void play(boolean on, long now) {
        playing = on;
        if (!on) posMs = positionMs(now);
        at = now;
    }

    void clear() {
        posMs = durMs = at = 0;
        playing = false;
    }

    boolean playing() { return playing; }

    long durationMs() { return durMs; }

    long positionMs(long now) {
        if (at == 0) return 0;
        long p = posMs + (playing ? now - at : 0);
        return durMs > 0 ? Math.min(p, durMs) : p;
    }
}
