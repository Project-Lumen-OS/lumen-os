// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.function.Consumer;

/**
 * The one worker thread of UpdateService. A new job asks the running one to stop and waits for it on its own
 * thread (up to {@link #JOIN_MS}), then runs. Whoever ends asks {@link #busy} whether the service may end: a job that ends
 * because a newer one replaced it must not stop the service under that newer job. Plain Java.
 */
final class JobRunner {
    static final long JOIN_MS = 10_000;

    private static final class Worker extends Thread {
        /** Its work is done; only the word about it is still on its way. */
        volatile boolean finished;

        Worker(Runnable r) { super(r, "updater"); }
    }

    private final long joinMs;
    private volatile Worker current;
    private volatile ServiceJob job = ServiceJob.OTHER;
    private volatile boolean stop;

    JobRunner() { this(JOIN_MS); }

    JobRunner(long joinMs) { this.joinMs = joinMs; }

    /** The running job was asked to end (Pause, Cancel, a newer job). A job that has been replaced is never let go on, however long its end takes. */
    boolean stopRequested() {
        Thread t = Thread.currentThread();
        return stop || t instanceof Worker && t != current;
    }

    void requestStop() { stop = true; }

    /** A job is started and has not done its work (also in the moment before its thread runs). */
    boolean busy() {
        Worker w = current;
        return w != null && !w.finished;
    }

    /** The request only repeats the job that runs now and is not ending: nothing to start. */
    boolean repeats(ServiceJob requested) {
        return busy() && !stop && requested.repeats(job);
    }

    /** Runs {@code body} on a new thread once the previous job ended, then {@code end}; a Throwable of it goes to {@code crash} there. */
    Thread start(ServiceJob kind, Runnable body, Consumer<Throwable> crash, Runnable end) {
        final Worker prev = current;
        final Worker[] me = new Worker[1];
        Worker w = me[0] = new Worker(() -> {
            if (prev != null && prev.isAlive()) {
                try {
                    prev.join(joinMs);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            if (me[0] == current) stop = false;
            try {
                body.run();
            } catch (Throwable e) {
                crash.accept(e);
            } finally {
                me[0].finished = true;
                end.run();
            }
        });
        job = kind;
        current = w;                                         // first: the replaced job sees a newer one at once
        if (prev != null && prev.isAlive()) stop = true;
        w.start();
        return w;
    }
}
