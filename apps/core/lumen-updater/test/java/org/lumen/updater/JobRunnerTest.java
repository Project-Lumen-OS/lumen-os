// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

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

    /** A job that runs until it is asked to stop, then reports whether it may end the service. */
    private static Runnable untilStopped(JobRunner r, CountDownLatch started, AtomicBoolean mayEnd) {
        return () -> {
            started.countDown();
            while (!r.stopRequested()) sleep(5);
            mayEnd.set(r.mayEnd());
        };
    }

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
        Thread first = r.start(ServiceJob.INSTALL, untilStopped(r, started, mayEnd), e -> { });
        await(started);
        assertWithMessage("second Install now is a repeat").that(r.repeats(ServiceJob.INSTALL)).isTrue();
        assertWithMessage("Pause / Cancel of the service still reach it").that(r.stopRequested()).isFalse();
        assertWithMessage("the callback thread may not end the service under the job").that(r.mayEnd()).isFalse();
        r.requestStop();
        first.join(HANGS_S * 1_000);
        assertWithMessage("the job may end the service once it is the newest").that(mayEnd.get()).isTrue();
        assertWithMessage("idle: anyone may end the service").that(r.mayEnd()).isTrue();
        assertWithMessage("idle: nothing repeats").that(r.repeats(ServiceJob.INSTALL)).isFalse();
    }

    /** A replaced job ends after its replacement started: it must leave the service to the newer job. */
    @Test
    void replacedJobKeepsService() throws InterruptedException {
        JobRunner r = new JobRunner();
        CountDownLatch started = new CountDownLatch(1), second = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicBoolean oldMayEnd = new AtomicBoolean(true), newMayEnd = new AtomicBoolean();
        Thread old = r.start(ServiceJob.DOWNLOAD, untilStopped(r, started, oldMayEnd), e -> { });
        await(started);
        assertWithMessage("adding the install is new work").that(r.repeats(ServiceJob.DOWNLOAD_INSTALL)).isFalse();
        Thread next = r.start(ServiceJob.DOWNLOAD_INSTALL, () -> {
            second.countDown();
            try {
                release.await(HANGS_S, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            newMayEnd.set(r.mayEnd());
        }, e -> { });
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
        }, e -> { });
        await(started);
        r.requestStop();
        assertWithMessage("Resume while the paused download still ends").that(r.repeats(ServiceJob.DOWNLOAD)).isFalse();
        hold.countDown();
        t.join(HANGS_S * 1_000);
        assertWithMessage("ended job: not busy").that(r.busy()).isFalse();
        Thread done = r.start(ServiceJob.INSTALL, () -> { }, e -> { });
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
        }, e -> { });
        await(started);
        Thread second = r.start(ServiceJob.INSTALL, () -> {
            marked.set(Thread.currentThread().isInterrupted());
            ran.countDown();
        }, e -> { });
        second.interrupt();
        await(ran);
        assertWithMessage("the job hears that it was interrupted").that(marked.get()).isTrue();
        assertWithMessage("the one before it still runs").that(first.isAlive()).isTrue();
        hold.countDown();
        first.join(HANGS_S * 1_000);
    }

    @Test
    void crashReported() throws InterruptedException {
        JobRunner r = new JobRunner();
        AtomicReference<Throwable> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        r.start(ServiceJob.OTHER, () -> { throw new IllegalStateException("boom"); }, e -> {
            got.set(e);
            done.countDown();
        });
        await(done);
        assertWithMessage("a crash of the job reaches the handler").that(got.get() instanceof IllegalStateException).isTrue();
    }
}
