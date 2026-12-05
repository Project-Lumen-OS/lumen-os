// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The key DOWNs waiting for a serial HAL thread (MoveActivity): every first DOWN goes in, a repeat only when nothing
 * waits. A slow HAL call then never builds a backlog of repeats, so the stop of a key UP runs right after the one press
 * in front of it. Plain Java, any thread.
 */
final class RepeatGate {
    private final AtomicInteger waiting = new AtomicInteger();

    /** The UI thread got a DOWN: true when it must be posted. */
    boolean offer(int repeatCount) {
        if (repeatCount == 0) {
            waiting.incrementAndGet();
            return true;
        }
        return waiting.compareAndSet(0, 1);
    }

    /** The HAL thread starts one posted DOWN. */
    void taken() {
        waiting.decrementAndGet();
    }

    int waiting() { return waiting.get(); }
}
