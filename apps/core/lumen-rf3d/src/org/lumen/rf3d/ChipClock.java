// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

/**
 * The clock of the Bluetooth chip against that of Android. The chip cannot capture the moment of a picture itself (no Triggered Clock
 * Capture), but it says its clock when it is asked (HCI Read Clock, steps of 312.5 us). Many answers with a short way give a line. What stays
 * is an error that does not change, and the shift that the user sets takes it in. Plain Java.
 */
final class ChipClock {
    private static final double TICK_US = 312.5;
    private static final long TICKS = 1L << 28;
    /** An answer that took so much longer than the shortest one says less than nothing. */
    private static final double SLACK_US = 400;

    private final Line line = new Line(300);
    private double shortest = Double.MAX_VALUE;
    private long wraps, last = -1;

    /** The chip answered {@code ticks} to a question that went out at {@code sentNs} and came back at {@code gotNs} (CLOCK_MONOTONIC). */
    synchronized void heard(long sentNs, long gotNs, long ticks) {
        double way = (gotNs - sentNs) / 1000.0;
        shortest = Math.min(shortest * 1.0005, way);           // slowly forgets a lucky one
        if (last >= 0 && ticks < last - TICKS / 2) wraps++;
        last = ticks;
        if (way > shortest + SLACK_US) return;
        double t = (sentNs + gotNs) / 2000.0;
        line.add(t, (ticks + wraps * TICKS) * TICK_US);
    }

    /** The chip has started to count anew. */
    synchronized void clear() {
        line.clear();
        shortest = Double.MAX_VALUE;
        wraps = 0;
        last = -1;
    }

    synchronized boolean known() { return line.size() >= 24; }

    /** The Bluetooth clock in microseconds at {@code us} of Android's. */
    synchronized double at(double us) { return line.at(us); }

    /** Microseconds of the chip in one of Android. */
    synchronized double rate() { return line.slope(); }

    synchronized String words() { return String.format("way %.0f us, noise %.0f us, %d answers", shortest, line.noise(), line.size()); }
}
