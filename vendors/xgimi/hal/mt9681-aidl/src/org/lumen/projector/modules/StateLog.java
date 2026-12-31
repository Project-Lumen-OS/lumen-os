// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The lines of the log about one thing that changes: a line for each change, and at most {@link #LINES} in {@link #SPAN_MS}. Changes beyond that are counted, and the
 * next line that may be written has the newest state and their number. Plain Java, any thread.
 */
final class StateLog {
    static final int LINES = 6;
    static final long SPAN_MS = 60_000L;

    private final LongSupplier clock;
    private final Consumer<String> log;
    private final long[] written = new long[LINES];
    private int lines, changes;
    private String state;

    StateLog(LongSupplier clock, Consumer<String> log) {
        this.clock = clock;
        this.log = log;
    }

    /** It is {@code now} now. The same as before is no change. */
    synchronized void is(String now) {
        if (now.equals(state)) look();
        else happened(now);
    }

    /** {@code what} happened, perhaps once more. */
    synchronized void happened(String what) {
        state = what;
        changes++;
        look();
    }

    /** Writes a change that had to wait, once it may be written. */
    synchronized void look() {
        long t = clock.getAsLong();
        if (changes == 0 || lines >= LINES && t - written[lines % LINES] < SPAN_MS) return;
        written[lines++ % LINES] = t;
        log.accept(changes == 1 ? state : state + " [" + (changes - 1) + " changes before it left out]");
        changes = 0;
    }
}
