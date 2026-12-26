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
        /** The one before it has ended, or had its time: from now on its own work runs. */
        volatile boolean begun;
        /** Its work is done; only the word about it is still on its way. */
        volatile boolean finished;
        /** It was asked to end, perhaps before it began. */
        volatile boolean stop;

        Worker(Runnable r) { super(r, "updater"); }
    }

    private final long joinMs;
    private volatile Worker current;
    private volatile ServiceJob job = ServiceJob.OTHER;

    JobRunner() { this(JOIN_MS); }

    JobRunner(long joinMs) { this.joinMs = joinMs; }

    /**
     * The job that asks was asked to end (Pause, Cancel, a newer job). A job that has been replaced is never let go on, however long its
     * end takes. A thread that helps a job, as those of a download, helps the replaced one until the new one has begun.
     */
    boolean stopRequested() {
        Thread t = Thread.currentThread();
        Worker w = current;
        if (t instanceof Worker) return t != w || w.stop;
        return w != null && (w.stop || !w.begun);
    }

    /** The newest job ends, also one that still waits for the end of the job before it. */
    void requestStop() {
        Worker w = current;
        if (w != null) w.stop = true;
    }

    /** A job is started and has not done its work (also in the moment before its thread runs). */
    boolean busy() {
        Worker w = current;
        return w != null && !w.finished;
    }

    /** The request only repeats the job that runs or waits now and is not ending: nothing to start. */
    boolean repeats(ServiceJob requested) {
        Worker w = current;
        return w != null && !w.finished && !w.stop && requested.repeats(job);
    }

    /** Runs {@code body} on a new thread once the previous job ended, then {@code end}; a Throwable of it goes to {@code crash} there. */
    Thread start(ServiceJob kind, Runnable body, Consumer<Throwable> crash, Runnable end) {
        final Worker prev = current;
        Worker w = new Worker(() -> {
            Worker me = (Worker) Thread.currentThread();
            if (prev != null) {
                try {
                    prev.join(joinMs);
                } catch (InterruptedException ignored) {
                    me.interrupt();
                }
            }
            me.begun = true;
            try {
                body.run();
            } catch (Throwable e) {
                crash.accept(e);
            } finally {
                me.finished = true;
                end.run();
            }
        });
        job = kind;
        current = w;                                         // first: the replaced job sees a newer one at once
        w.start();
        return w;
    }
}
