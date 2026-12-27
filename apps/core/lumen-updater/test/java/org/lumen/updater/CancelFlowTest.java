// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/**
 * Cancel during an install (CancelFlow; the service around it: UpdateServiceTest of the updater app). On an HB and a Z9X
 * the update screen froze 5 s after Cancel and Android reported that the app does not answer: the main thread waited in
 * UpdateEngine.cancel while update_engine wrote the payload.
 */
public final class CancelFlowTest {
    /** Real time: only something that hangs takes so long. */
    private static final long HANGS_S = 60;

    /** The engine works until the test lets it go. */
    private static void hold(CountDownLatch engine) {
        try {
            engine.await(2 * HANGS_S, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
    }

    /** The press returns at once while the engine's cancel still blocks, and the cancel runs on another thread. */
    @Test
    void pressReturnsAtOnce() throws InterruptedException {
        CountDownLatch engine = new CountDownLatch(1), inside = new CountDownLatch(1);
        AtomicReference<Thread> ranOn = new AtomicReference<>();
        Thread t = CancelFlow.start(true, () -> {
            ranOn.set(Thread.currentThread());
            inside.countDown();
            hold(engine);
        }, e -> { });
        assertWithMessage("a thread is started").that(t != null).isTrue();
        assertWithMessage("the engine is asked").that(inside.await(HANGS_S, TimeUnit.SECONDS)).isTrue();
        assertWithMessage("the cancel still runs (not waited for by the press)").that(t.isAlive()).isTrue();
        assertWithMessage("the cancel runs off the calling thread").that(ranOn.get()).isNotSameInstanceAs(Thread.currentThread());
        engine.countDown();
        t.join(HANGS_S * 1_000);
        assertWithMessage("the cancel thread ends once the engine answers").that(t.isAlive()).isFalse();
    }

    /** No install running: nothing is cancelled, no thread. */
    @Test
    void nothingToCancel() {
        boolean[] ran = {false};
        Thread t = CancelFlow.start(false, () -> ran[0] = true, e -> { });
        assertWithMessage("no thread when no install runs").that(t).isNull();
        assertWithMessage("the engine is not called").that(ran[0]).isFalse();
        CancelFlow.await(null);
    }

    /** The clean-up job reads the engine state only after the engine's cancel returned (order as before). */
    @Test
    void cleanupAfterCancel() throws InterruptedException {
        List<String> order = new CopyOnWriteArrayList<>();
        CountDownLatch engine = new CountDownLatch(1);
        Thread cancel = CancelFlow.start(true, () -> {
            hold(engine);
            order.add("cancel");
        }, e -> { });
        JobRunner jobs = new JobRunner();
        CountDownLatch done = new CountDownLatch(1);
        Thread cleanUp = jobs.start(ServiceJob.OTHER, () -> {
            CancelFlow.await(cancel);
            order.add("status");
        }, e -> { }, done::countDown);
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(HANGS_S); cleanUp.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < end; ) Thread.sleep(1);
        assertWithMessage("the clean-up waits while the engine's cancel blocks").that(order.toString()).isEqualTo("[]");
        engine.countDown();
        assertWithMessage("the clean-up ends").that(done.await(HANGS_S, TimeUnit.SECONDS)).isTrue();
        assertWithMessage("the clean-up reads the state after the cancel").that(order.toString()).isEqualTo("[cancel, status]");
    }

    /** A hung binder does not hold the clean-up forever. */
    @Test
    void awaitBounded() throws InterruptedException {
        CountDownLatch never = new CountDownLatch(1);
        Thread t = CancelFlow.start(true, () -> hold(never), e -> { });
        long t0 = System.nanoTime();
        CancelFlow.await(t, 200);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertWithMessage("await gives up after its limit").that(ms >= 150 && t.isAlive()).isTrue();
        assertWithMessage("the limit of the service is one minute").that(CancelFlow.AWAIT_MS).isEqualTo(60_000L);
        never.countDown();
        t.join(HANGS_S * 1_000);
    }

    /** A clean-up that is told to stop waits no longer and keeps the mark. */
    @Test
    void interruptedAwait() {
        CountDownLatch never = new CountDownLatch(1);
        Thread t = CancelFlow.start(true, () -> hold(never), e -> { });
        Thread.currentThread().interrupt();
        CancelFlow.await(t);
        assertWithMessage("the mark of the interrupt stays").that(Thread.interrupted()).isTrue();
        assertWithMessage("the engine still works").that(t.isAlive()).isTrue();
        never.countDown();
    }

    /** A Throwable of the engine's cancel is reported, never thrown out of its thread. */
    @Test
    void failureReported() throws InterruptedException {
        AtomicReference<Throwable> got = new AtomicReference<>();
        AtomicReference<Throwable> uncaught = new AtomicReference<>();
        Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, e) -> uncaught.set(e));
        try {
            Thread t = CancelFlow.start(true, () -> { throw new IllegalStateException("binder died"); }, got::set);
            t.join(HANGS_S * 1_000);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(old);
        }
        assertWithMessage("the failure goes to the callback").that(got.get() == null ? null : got.get().getMessage()).isEqualTo("binder died");
        assertWithMessage("nothing is thrown out of the cancel thread").that(uncaught.get()).isNull();
    }
}
