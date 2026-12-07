// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.function.Consumer;

/**
 * Cancel pressed during an install. update_engine's cancel is a binder call that blocks while update_engine writes
 * the payload (seconds), so it never runs on the main thread, where UpdateService.onStartCommand runs: there it froze
 * the update screen and ended in an ANR (problem reports of HB beta35 and Z9X 1.1.0-beta5). It starts at once on its
 * own thread, beside the jobs, so it reaches update_engine while the install job still runs; the clean-up job waits
 * for it before it reads the engine state, the same order as when the cancel ran inline. Plain Java.
 */
final class CancelFlow {
    /** The clean-up waits at most this long for the engine's cancel, then goes on (a hung binder must not hold it). */
    static final long AWAIT_MS = 60_000;

    private CancelFlow() {}

    /**
     * Starts {@code engineCancel} on its own thread when an install runs; returns that thread, or null when there is
     * nothing to cancel. A Throwable of the cancel goes to {@code failed} on that thread.
     */
    static Thread start(boolean installing, Runnable engineCancel, Consumer<Throwable> failed) {
        if (!installing) return null;
        Thread t = new Thread(() -> {
            try {
                engineCancel.run();
            } catch (Throwable e) {
                failed.accept(e);
            }
        }, "updater-cancel");
        t.start();
        return t;
    }

    /** The clean-up job: waits for the engine's cancel started by {@link #start} (null: returns at once). */
    static void await(Thread cancel) {
        await(cancel, AWAIT_MS);
    }

    static void await(Thread cancel, long ms) {
        if (cancel == null) return;
        try {
            cancel.join(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
