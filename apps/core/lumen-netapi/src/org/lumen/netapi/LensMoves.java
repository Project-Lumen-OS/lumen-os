// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Http.fields;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.lumen.control.Projector;

/**
 * The lens moves of this API: one at a time, each on its own thread, so a call answers when the lens stopped or,
 * after its wait, with 202 while the move goes on ({@code GET /v1/lens/memory} shows it). Keeps the last move and
 * how it ended.
 */
final class LensMoves {
    /** The 409 reason while a lens move runs (one at a time: this API's or the projector's own list's). */
    static final String BUSY = "lens_moving";
    static final String MOVING = "moving", DONE = "done", REFUSED = "refused", FAILED = "failed";
    private final Projector projector;
    /** The slot of the recall running, -1 for a step move or none. */
    private int slot = -1;
    /** The state of the move running or the last one, null before the first move. */
    private String state;
    /** The last recall: its slot and state (null before the first recall). */
    private int lastSlot;
    private String lastState;
    private Projector.Outcome outcome;

    LensMoves(Projector projector) {
        this.projector = projector;
    }

    synchronized boolean running() { return MOVING.equals(state); }

    /** The last recall as {slot, state}, null before the first one. */
    synchronized Map<String, Object> last() {
        return lastState == null ? null : fields("slot", lastSlot, "state", lastState);
    }

    /**
     * Moves to {@code id} and waits for the answer at most {@code waitMs}: the outcome, null when the move still
     * runs, refused {@link #BUSY} (nothing sent) while another move runs.
     */
    Projector.Outcome move(int id, long waitMs) {
        return run(id, () -> projector.lensRecall(id), waitMs);
    }

    /** A lens step move ({@code job}), one at a time with the recalls; not kept as the last recall. */
    Projector.Outcome step(Supplier<Projector.Outcome> job, long waitMs) {
        return run(-1, job, waitMs);
    }

    private Projector.Outcome run(int id, Supplier<Projector.Outcome> job, long waitMs) {
        CountDownLatch done = new CountDownLatch(1);
        synchronized (this) {
            if (running()) return Projector.Outcome.refused(BUSY);
            if (id >= 0) {
                lastSlot = slot = id;
                lastState = MOVING;
            }
            state = MOVING;
            outcome = null;
        }
        Thread t = new Thread(() -> {
            Projector.Outcome o;
            try {
                o = job.get();
            } catch (RuntimeException e) {
                o = Projector.Outcome.FAILED;
            }
            finish(o);
            done.countDown();
        }, "netapi-lens");
        t.setDaemon(true);
        t.start();
        try {
            if (!done.await(waitMs, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        synchronized (this) {
            return outcome;
        }
    }

    private synchronized void finish(Projector.Outcome o) {
        outcome = o == null ? Projector.Outcome.FAILED : o;
        Projector.Outcome.Kind k = outcome.kind;
        state = k == Projector.Outcome.Kind.DONE ? DONE : k == Projector.Outcome.Kind.REFUSED ? REFUSED : FAILED;
        if (slot >= 0) lastState = state;
        slot = -1;
    }
}
