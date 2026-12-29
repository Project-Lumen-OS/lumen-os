// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/** The projector behind one card, as its adapter gives it: whether it is there, and the one thread that talks to it. */
public interface CardVendor<I extends CardIo> {
    /** The longest wait of {@link #ask}. */
    long CALL_MS = 10_000;

    /** A step of the card on the vendor's thread. What it throws is logged there. */
    interface Job<I> {
        void run(I io) throws Exception;
    }

    /** A question on the vendor's thread, for a caller that waits. */
    interface Ask<I, T> {
        T of(I io) throws Exception;
    }

    /** The vendor can be asked now. */
    boolean ready();

    /** In the order of the calls. False: it was not queued. A job that waits while the vendor goes away never runs. */
    boolean run(Job<I> job);

    /** For who has no card, never on the main thread: the answer, after every job that waits. Throws what the question threw, or that nobody answered. */
    default <T> T ask(Ask<I, T> a) throws Exception {
        CompletableFuture<T> got = new CompletableFuture<>();
        boolean queued = run(io -> {
            try {
                got.complete(a.of(io));
            } catch (Exception e) {
                got.completeExceptionally(e);
            }
        });
        if (!queued) throw new IllegalStateException("the projector does not answer");
        try {
            return got.get(CALL_MS, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
    }

    /** This stock closes its cards after a while without a key (ui.Stay). */
    default boolean closesIdle() { return true; }
}
