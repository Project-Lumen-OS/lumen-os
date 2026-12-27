// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

/**
 * What Core has lent to a module and did not get back: the vendor refused, threw or said nothing. The holder is out all the same, and the
 * way back is tried again, less and less often, until it is confirmed, the user has chosen otherwise, or a new holder has it now. A try
 * asks the capability what is owed at that moment, and one that finds nothing is the last; {@link #paid} calls the next one off. One for every capability whose way back can fail (3D, the EDID copies, the black of Dolby Vision, kernel
 * modules). The light has its own watchdog, since the lease of its holders needs one anyway ({@link LightGovernor#tick}).
 *
 * <p>This is only the memory of the Core that runs. What has to outlive it (a mark in a property, a file, the layer itself) belongs to the
 * capability, which takes it away after the way back and never before it. Any thread, and nothing waits here.
 */
public final class Debt {
    /** The capability's own thread, for what takes the vendor's seconds. */
    public interface Worker {
        void post(Runnable job, long afterMs);
    }

    /** One more try of the way back. */
    interface Try {
        /** {@code next}: the pause to the try after this one, for {@link #owe} if this one fails too. */
        void again(long next);
    }

    /** The first pause, and the longest: each one is twice as long as the one before. */
    static final long FIRST_MS = 5_000L, MAX_MS = 300_000L;
    /** What is due now runs on the thread that asks, and nothing is tried again (a test of one module). */
    static final Worker ONCE = (job, afterMs) -> { if (afterMs == 0) job.run(); };

    private final Worker worker;
    private final Try way;
    /** The try that comes next, null when nothing is owed. */
    private Object open;

    Debt(Worker worker, Try way) {
        this.worker = worker;
        this.way = way;
    }

    /** It is owed, and tried again in {@code afterMs}. A try that was on its way before is none any more. */
    void owe(long afterMs) {
        Object mine = new Object();
        synchronized (this) {
            open = mine;
        }
        worker.post(() -> due(mine, Math.min(2 * afterMs, MAX_MS)), afterMs);
    }

    synchronized void paid() { open = null; }

    synchronized boolean open() { return open != null; }

    private void due(Object mine, long next) {
        synchronized (this) {
            if (open != mine) return;
        }
        way.again(next);
    }
}
