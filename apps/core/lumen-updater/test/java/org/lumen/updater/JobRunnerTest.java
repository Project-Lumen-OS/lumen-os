// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/**
 * The worker of UpdateService (JobRunner, ServiceJob). On a Z9X a second "Install now" once replaced the first install
 * job, that job ended and stopped the service while the second one installed, so the screen stayed at 0 % until it was
 * opened again.
 */
public final class JobRunnerTest {
    /** Real time: only something that hangs takes so long. */
    private static final long HANGS_S = 60;

    private static void await(CountDownLatch l) throws InterruptedException {
        if (!l.await(HANGS_S, TimeUnit.SECONDS)) throw new AssertionError("timeout");
    }

    /** A job that runs until it is asked to stop. */
    private static Runnable untilStopped(JobRunner r, CountDownLatch started) {
        return () -> {
            started.countDown();
            while (!r.stopRequested()) sleep(5);
        };
    }

    private static final Runnable NOTHING = () -> { };

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void repeatsTable() {
        ServiceJob D = ServiceJob.DOWNLOAD, DI = ServiceJob.DOWNLOAD_INSTALL, I = ServiceJob.INSTALL, O = ServiceJob.OTHER;
        assertWithMessage("second Install now while it installs").that(I.repeats(I)).isTrue();
        assertWithMessage("Install now while download-and-install runs").that(I.repeats(DI)).isTrue();
        assertWithMessage("Install now after a plain download: new work").that(I.repeats(D)).isFalse();
        assertWithMessage("download and install again").that(DI.repeats(DI)).isTrue();
        assertWithMessage("download and install while it installs").that(DI.repeats(I)).isTrue();
        assertWithMessage("download and install over a plain download: new work").that(DI.repeats(D)).isFalse();
        assertWithMessage("automatic download next to the user's install").that(D.repeats(I)).isTrue();
        assertWithMessage("automatic download next to download-and-install").that(D.repeats(DI)).isTrue();
        assertWithMessage("download twice").that(D.repeats(D)).isTrue();
        assertWithMessage("watch / cancel never repeat").that(O.repeats(I)).isFalse();
        assertWithMessage("nothing running").that(I.repeats(O)).isFalse();
        assertWithMessage("no job").that(I.repeats(null)).isFalse();
    }

    /** The incident: the second press is dropped, the first install job goes on and alone ends the service. */
    @Test
    void secondPressDropped() throws InterruptedException {
        JobRunner r = new JobRunner();
        CountDownLatch started = new CountDownLatch(1);
        AtomicBoolean mayEnd = new AtomicBoolean();
        Thread first = r.start(ServiceJob.INSTALL, untilStopped(r, started), e -> { }, () -> mayEnd.set(!r.busy()));
        await(started);
        assertWithMessage("second Install now is a repeat").that(r.repeats(ServiceJob.INSTALL)).isTrue();
        assertWithMessage("Pause / Cancel of the service still reach it").that(r.stopRequested()).isFalse();
        assertWithMessage("the callback thread may not end the service under the job").that(r.busy()).isTrue();
        r.requestStop();
        first.join(HANGS_S * 1_000);
        assertWithMessage("the job may end the service once it is the newest").that(mayEnd.get()).isTrue();
        assertWithMessage("idle: anyone may end the service").that(r.busy()).isFalse();
        assertWithMessage("idle: nothing repeats").that(r.repeats(ServiceJob.INSTALL)).isFalse();
    }

    /** A replaced job ends after its replacement started: it must leave the service to the newer job. */
    @Test
    void replacedJobKeepsService() throws InterruptedException {
        JobRunner r = new JobRunner();
        CountDownLatch started = new CountDownLatch(1), second = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicBoolean oldMayEnd = new AtomicBoolean(true), newMayEnd = new AtomicBoolean();
        Thread old = r.start(ServiceJob.DOWNLOAD, untilStopped(r, started), e -> { }, () -> oldMayEnd.set(!r.busy()));
        await(started);
        assertWithMessage("adding the install is new work").that(r.repeats(ServiceJob.DOWNLOAD_INSTALL)).isFalse();
        Thread next = r.start(ServiceJob.DOWNLOAD_INSTALL, () -> {
            second.countDown();
            try {
                release.await(HANGS_S, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }, e -> { }, () -> newMayEnd.set(!r.busy()));
        old.join(HANGS_S * 1_000);
        assertWithMessage("the replaced job must not end the service").that(oldMayEnd.get()).isFalse();
        await(second);
        assertWithMessage("the new job starts with the stop cleared").that(r.stopRequested()).isFalse();
        assertWithMessage("the new job repeats a second press").that(r.repeats(ServiceJob.INSTALL)).isTrue();
        release.countDown();
        next.join(HANGS_S * 1_000);
        assertWithMessage("the newest job ends the service").that(newMayEnd.get()).isTrue();
    }

    /** Resume right after Pause: the ending job is no repeat, so the new download is not dropped. */
    @Test
    void endingJobIsNoRepeat() throws InterruptedException {
        JobRunner r = new JobRunner();
        CountDownLatch started = new CountDownLatch(1), hold = new CountDownLatch(1);
        Thread t = r.start(ServiceJob.DOWNLOAD, () -> {
            started.countDown();
            try {
                hold.await(HANGS_S, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }, e -> { }, NOTHING);
        await(started);
        r.requestStop();
        assertWithMessage("Resume while the paused download still ends").that(r.repeats(ServiceJob.DOWNLOAD)).isFalse();
        hold.countDown();
        t.join(HANGS_S * 1_000);
        assertWithMessage("ended job: not busy").that(r.busy()).isFalse();
        Thread done = r.start(ServiceJob.INSTALL, NOTHING, e -> { }, NOTHING);
        done.join(HANGS_S * 1_000);
        assertWithMessage("a job that ended by itself is no repeat").that(r.repeats(ServiceJob.INSTALL)).isFalse();
    }

    /** A job that is told to stop before it began runs with that mark, and only when the one before it has ended or it is told so. */
    @Test
    void interruptedBeforeItBegan() throws InterruptedException {
        JobRunner r = new JobRunner();
        CountDownLatch started = new CountDownLatch(1), hold = new CountDownLatch(1), ran = new CountDownLatch(1);
        AtomicBoolean marked = new AtomicBoolean();
        Thread first = r.start(ServiceJob.DOWNLOAD, () -> {
            started.countDown();
            try {
                hold.await(HANGS_S, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }, e -> { }, NOTHING);
        await(started);
        Thread second = r.start(ServiceJob.INSTALL, () -> {
            marked.set(Thread.currentThread().isInterrupted());
            ran.countDown();
        }, e -> { }, NOTHING);
        second.interrupt();
        await(ran);
        assertWithMessage("the job hears that it was interrupted").that(marked.get()).isTrue();
        assertWithMessage("the one before it still runs").that(first.isAlive()).isTrue();
        hold.countDown();
        first.join(HANGS_S * 1_000);
    }

    @Test
    void withoutAJobNothingIsAskedToStop() {
        JobRunner r = new JobRunner();
        r.requestStop();
        assertThat(r.stopRequested()).isFalse();
        assertThat(r.busy()).isFalse();
        assertThat(r.repeats(ServiceJob.INSTALL)).isFalse();
    }

    /** The next job in line begins only when the one before it has ended: both write to the same files. */
    @Test
    void aJobWaitsForTheOneBeforeIt() throws InterruptedException {
        JobRunner r = new JobRunner();
        CountDownLatch started = new CountDownLatch(1), hold = new CountDownLatch(1);
        AtomicBoolean together = new AtomicBoolean();
        Thread first = r.start(ServiceJob.DOWNLOAD, holding(started, hold), e -> { }, NOTHING);
        await(started);
        Thread second = r.start(ServiceJob.INSTALL, () -> together.set(first.isAlive()), e -> { }, NOTHING);
        untilItWaits(second);
        hold.countDown();
        second.join(HANGS_S * 1_000);
        assertWithMessage("two jobs at once").that(together.get()).isFalse();
    }

    /** Pause while the job still waits for the one before it: it is not forgotten when the job begins. */
    @Test
    void aStopWhileTheJobWaitsIsKept() throws InterruptedException {
        JobRunner r = new JobRunner();
        CountDownLatch started = new CountDownLatch(1), hold = new CountDownLatch(1);
        AtomicBoolean stopped = new AtomicBoolean();
        r.start(ServiceJob.DOWNLOAD, holding(started, hold), e -> { }, NOTHING);
        await(started);
        Thread second = r.start(ServiceJob.INSTALL, () -> stopped.set(r.stopRequested()), e -> { }, NOTHING);
        untilItWaits(second);
        assertWithMessage("the same press again, while it waits").that(r.repeats(ServiceJob.INSTALL)).isTrue();
        assertWithMessage("a thread that helps the job before it").that(r.stopRequested()).isTrue();
        r.requestStop();
        assertWithMessage("a press after the stop is new work").that(r.repeats(ServiceJob.INSTALL)).isFalse();
        hold.countDown();
        second.join(HANGS_S * 1_000);
        assertWithMessage("the job hears of the stop").that(stopped.get()).isTrue();
    }

    private static Runnable holding(CountDownLatch started, CountDownLatch hold) {
        return () -> {
            started.countDown();
            try {
                hold.await(HANGS_S, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        };
    }

    /** Until the thread stands before the end of another one, or has gone past it. */
    private static void untilItWaits(Thread t) {
        while (t.isAlive() && t.getState() != Thread.State.TIMED_WAITING) Thread.onSpinWait();
    }

    /** A press that comes in when the work is done, but the word about it is still on its way, is new work and not a repeat. */
    @Test
    void aPressAtTheEndIsNotLost() throws InterruptedException {
        JobRunner r = new JobRunner();
        CountDownLatch done = new CountDownLatch(1), hold = new CountDownLatch(1);
        Thread t = r.start(ServiceJob.DOWNLOAD, NOTHING, e -> { }, () -> {
            done.countDown();
            try {
                hold.await(HANGS_S, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        });
        await(done);
        assertWithMessage("the thread still lives").that(t.isAlive()).isTrue();
        assertWithMessage("its work is done").that(r.busy()).isFalse();
        assertWithMessage("the press starts a job").that(r.repeats(ServiceJob.DOWNLOAD)).isFalse();
        hold.countDown();
        t.join(HANGS_S * 1_000);
    }

    /** A job that does not end in time gets company, but is never let go on: its stop stays when the new job begins without one. */
    @Test
    void aReplacedJobStaysStopped() throws InterruptedException {
        JobRunner r = new JobRunner(20);
        CountDownLatch started = new CountDownLatch(1), second = new CountDownLatch(1), end = new CountDownLatch(1);
        AtomicBoolean stopped = new AtomicBoolean(), free = new AtomicBoolean();
        Thread slow = r.start(ServiceJob.DOWNLOAD, () -> {
            started.countDown();
            try {
                await(second);                                // longer than the new job waits
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            stopped.set(r.stopRequested());
        }, e -> { }, end::countDown);
        await(started);
        Thread next = r.start(ServiceJob.INSTALL, () -> {
            free.set(!r.stopRequested());
            second.countDown();
            try {
                await(end);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }, e -> { }, NOTHING);
        slow.join(HANGS_S * 1_000);
        next.join(HANGS_S * 1_000);
        assertWithMessage("the new job runs").that(free.get()).isTrue();
        assertWithMessage("the old one is still asked to stop").that(stopped.get()).isTrue();
    }

    @Test
    void crashReported() throws InterruptedException {
        JobRunner r = new JobRunner();
        AtomicReference<Throwable> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        r.start(ServiceJob.OTHER, () -> { throw new IllegalStateException("boom"); }, e -> {
            got.set(e);
        }, done::countDown);
        await(done);
        assertWithMessage("a crash of the job reaches the handler").that(got.get() instanceof IllegalStateException).isTrue();
    }
}
