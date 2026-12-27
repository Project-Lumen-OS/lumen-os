// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Http.fields;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
    private final Projector projector;
    /** The move that runs or ran last, and the last one of them that was a recall, with its slot; null before the first. */
    private CompletableFuture<Projector.Outcome> move, recall;
    private int lastSlot;

    LensMoves(Projector projector) {
        this.projector = projector;
    }

    synchronized boolean running() { return move != null && !move.isDone(); }

    /** The last recall as {slot, state}, null before the first one. */
    synchronized Map<String, Object> last() {
        String lastState = recall == null ? null : state(recall);
        return lastState == null ? null : fields("slot", lastSlot, "state", lastState);
    }

    private static String state(CompletableFuture<Projector.Outcome> move) {
        if (!move.isDone()) return "moving";
        return switch (move.join().kind) {
            case DONE -> "done";
            case REFUSED -> "refused";
            default -> "failed";
        };
    }

    /**
     * Moves to {@code id} and waits for the answer at most {@code waitMs}: the outcome, null when the move still
     * runs, refused {@link #BUSY} (nothing sent) while another move runs.
     */
    Projector.Outcome move(int id, long waitMs) {
        CompletableFuture<Projector.Outcome> mine;
        synchronized (this) {
            mine = start(() -> projector.lensRecall(id));
            if (mine == null) return Projector.Outcome.refused(BUSY);
            recall = mine;
            lastSlot = id;
        }
        return await(mine, waitMs);
    }

    /** A lens step move ({@code job}), one at a time with the recalls; not kept as the last recall. */
    Projector.Outcome step(Supplier<Projector.Outcome> job, long waitMs) {
        CompletableFuture<Projector.Outcome> mine = start(job);
        return mine == null ? Projector.Outcome.refused(BUSY) : await(mine, waitMs);
    }

    /** {@code job} on a thread of its own, null while another move runs. */
    private synchronized CompletableFuture<Projector.Outcome> start(Supplier<Projector.Outcome> job) {
        if (running()) return null;
        move = CompletableFuture.supplyAsync(job, LensMoves::thread).handle((outcome, fault) -> outcome == null ? Projector.Outcome.FAILED : outcome);
        return move;
    }

    private static void thread(Runnable work) {
        Thread t = new Thread(work, "netapi-lens");
        t.setDaemon(true);
        t.start();
    }

    private static Projector.Outcome await(CompletableFuture<Projector.Outcome> move, long waitMs) {
        try {
            return move.get(waitMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            // it still moves
        }
        return null;
    }
}
