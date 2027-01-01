// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.function.Supplier;

/** One broadcast over one {@link Link}: asks the chip for its clock all the time, and tells the glasses four times a second where the beat of the screen is. It starts when both are known. Plain Java. */
final class Broadcast {
    static final long STEP_MS = 40;
    private static final long MESSAGE_NS = 250_000_000;
    /** The glasses count the microseconds of a pair in 15 bits. */
    private static final double LONGEST_US = 32_000;

    private final Host host;
    private final Display display;
    private final Beat beat;
    private final Supplier<Glasses.Wish> wish;
    final ChipClock clock = new ChipClock();
    private final Host.Work pace;
    private volatile boolean again;
    private volatile long startedNs;
    private long toldNs;
    private boolean closed;

    Broadcast(Host host, Display display, Beat beat, Supplier<Glasses.Wish> wish) {
        this.host = host;
        this.display = display;
        this.beat = beat;
        this.wish = wish;
        pace = host.every("rf3d-pace", STEP_MS, this::step);
    }

    private void step() {
        display.clock(clock);
        long now = host.now();
        if (toldNs != 0 && now - toldNs < MESSAGE_NS) return;
        byte[] m = message(now / 1000.0);
        if (m == null) return;
        toldNs = now;
        if (again || !display.on()) {
            again = false;
            startedNs = now;
            display.start(m);
        } else display.beacon(m);
    }

    /** Null: the beat or the clock is not known yet, or the glasses cannot follow so slow a picture. */
    private byte[] message(double nowUs) {
        if (!clock.known() || !beat.known(nowUs) || beat.pairUs() > LONGEST_US) return null;
        Glasses.Wish w = wish.get();
        double pair = beat.pairUs(), sync = beat.pairBefore(nowUs) + w.shiftUs() + (w.swap() ? pair / 2 : 0);
        return Beacon.of(clock.at(sync), pair * clock.rate(), w.guardUs());
    }

    /** The chip has lost it: it gets all the commands once more, when its clock is known anew. */
    void again() {
        startedNs = 0;
        clock.clear();
        again = true;
    }

    /** How long ago the chip was told to start, 0: not yet. */
    long ageNs() {
        long since = startedNs;
        return since == 0 ? 0 : host.now() - since;
    }

    /** No message goes out any more, and the chip ends the broadcast. Any thread, more than once. */
    void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        pace.close();
        display.stop();
    }

    String words() { return beat.words() + " | chip " + clock.words() + String.format(", %+.1f ppm", (clock.rate() - 1) * 1e6); }
}
