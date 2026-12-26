// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** When the threads of an app work in a Robolectric test, and in which order. */
@RunWith(RobolectricTestRunner.class)
public final class HeldThreadsTest {
    /** Real time: only something that hangs takes so long. */
    private static final long HANGS_S = 60;
    /** As a class of an app keeps it: it outlives the test. */
    private static Handler kept, free;

    private final List<String> did = Collections.synchronizedList(new ArrayList<>());
    private final Handler main = new Handler(Looper.getMainLooper());

    private static Handler thread(String name) {
        HandlerThread t = new HandlerThread(name);
        t.start();
        return new Handler(t.getLooper());
    }

    @Test public void aThreadWorksWhenTheTestLetsIt() {
        Handler a = thread("a");
        a.post(() -> did.add(Thread.currentThread().getName()));
        assertThat(did).isEmpty();
        assertThat(AppProcess.settle()).isTrue();
        assertThat(did).containsExactly("a");
        assertThat(AppProcess.settle()).isFalse();
    }

    @Test public void theyWorkOneByOneInTheOrderInWhichTheyWereMade() {
        List<Handler> all = new ArrayList<>();
        for (int i = 0; i < 20; i++) all.add(thread("t"));
        for (int i = 19; i >= 0; i--) {
            String name = String.valueOf(i);
            all.get(i).post(() -> did.add(name));
            all.get(i).post(() -> did.add(name));
        }
        AppProcess.settle();
        List<String> order = new ArrayList<>();
        for (int i = 0; i < 40; i++) order.add(String.valueOf(i / 2));
        assertThat(did).containsExactlyElementsIn(order).inOrder();
    }

    @Test public void whatFollowsIsDoneTooAndAtItsTime() {
        Handler a = thread("a"), b = thread("b");
        long began = SystemClock.uptimeMillis();
        b.post(() -> main.post(() -> a.post(() -> b.post(() -> a.postDelayed(() -> did.add("after " + (SystemClock.uptimeMillis() - began)), 300)))));
        AppProcess.settle();
        assertThat(did).isEmpty();
        AppProcess.run(1_000, 100);
        assertThat(did).containsExactly("after 300");
    }

    /** What a wait ends with comes right after the message that it waited for. */
    @Test public void oneThatWaitsForAnotherLetsItWorkAndIsNext() {
        Handler a = thread("a"), b = thread("b");
        a.post(() -> {
            CountDownLatch done = new CountDownLatch(1);
            FutureTask<String> answer = new FutureTask<>(() -> "answer");
            b.post(() -> {
                did.add("b");
                done.countDown();
            });
            b.post(answer);
            b.post(() -> did.add("b again"));
            try {
                did.add("a hears " + done.await(HANGS_S, TimeUnit.SECONDS));
                did.add("a has the " + answer.get(HANGS_S, TimeUnit.SECONDS));
            } catch (Exception e) {
                did.add(e.toString());
            }
        });
        AppProcess.settle();
        assertThat(did).containsExactly("b", "a hears true", "a has the answer", "b again").inOrder();
    }

    /** The same with every processor busy: the thread that has what it waited for wakes late, and is the next all the same. */
    @Test public void itIsTheNextAlsoOnABusyComputer() {
        AtomicBoolean busy = new AtomicBoolean(true);
        for (int i = 0; i < 3 * Runtime.getRuntime().availableProcessors(); i++) {
            Thread t = new Thread(() -> { while (busy.get()) Thread.onSpinWait(); }, "busy");
            t.setDaemon(true);
            t.start();
        }
        try {
            Handler a = thread("a"), b = thread("b");
            List<String> order = new ArrayList<>();
            for (int i = 0; i < 60; i++) {
                a.post(() -> {
                    FutureTask<String> answer = new FutureTask<>(() -> "answer");
                    b.post(answer);
                    b.post(() -> did.add("b again"));
                    try {
                        did.add(answer.get(HANGS_S, TimeUnit.SECONDS));
                    } catch (Exception e) {
                        did.add(e.toString());
                    }
                });
                AppProcess.settle();
                order.add("answer");
                order.add("b again");
            }
            assertThat(did).containsExactlyElementsIn(order).inOrder();
        } finally {
            busy.set(false);
        }
    }

    @Test public void theyWorkWhileTheMainThreadWaits() throws Exception {
        Handler a = thread("a"), b = thread("b");
        CountDownLatch done = new CountDownLatch(1);
        a.post(() -> b.post(done::countDown));
        assertThat(done.await(HANGS_S, TimeUnit.SECONDS)).isTrue();
        main.post(() -> {
            FutureTask<String> answer = new FutureTask<>(() -> "answer");
            a.post(answer);
            try {
                did.add(answer.get(HANGS_S, TimeUnit.SECONDS));
            } catch (Exception e) {
                did.add(e.toString());
            }
        });
        AppProcess.settle();
        assertThat(did).containsExactly("answer");
    }

    /** A thread that nobody holds, an executor of the app, posts at the same moment. */
    @Test public void whatAnotherThreadSendsMeanwhileIsNotInTheWay() throws Exception {
        for (int i = 0; i < 300; i++) {
            Handler a = thread("a");
            Thread sends = new Thread(() -> a.post(() -> did.add("a")));
            sends.start();
            shadowOf(a.getLooper()).idle();
            sends.join();
            shadowOf(a.getLooper()).idle();
            a.getLooper().quit();
        }
        assertThat(did).hasSize(300);
    }

    @Test public void oneThatTheTestLetsWorkAloneHasWhatItWaitsForToo() {
        Handler a = thread("a"), b = thread("b");
        a.post(() -> {
            CountDownLatch done = new CountDownLatch(1);
            b.post(done::countDown);
            try {
                did.add("a hears " + done.await(HANGS_S, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                did.add(e.toString());
            }
        });
        shadowOf(a.getLooper()).idle();
        assertThat(did).containsExactly("a hears true");
    }

    @Test public void whatIsDueLaterStaysInItsPlaceWhileTheMainThreadWaits() throws Exception {
        Handler a = thread("a");
        long began = SystemClock.uptimeMillis();
        a.postDelayed(() -> did.add("later"), 5_000);
        for (int i = 0; i < 50; i++) {
            CountDownLatch done = new CountDownLatch(1);
            a.post(done::countDown);
            if (i % 2 == 0) shadowOf(a.getLooper()).idle();
            assertThat(done.await(HANGS_S, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(did).isEmpty();
        assertThat(SystemClock.uptimeMillis()).isEqualTo(began);
    }

    private void keeps() {
        if (kept == null) kept = thread("kept");
        kept.post(() -> did.add("kept"));
        assertThat(did).isEmpty();
        AppProcess.settle();
        assertThat(did).containsExactly("kept");
    }

    @Test public void oneThatATestLeavesIsHeldInTheNext() { keeps(); }

    @Test public void oneThatATestHasLeftIsHeld() { keeps(); }

    /** The first of the two leaves a thread in the middle of a message for the second. */
    private void leaves() throws Exception {
        CountDownLatch there = new CountDownLatch(1);
        thread("stuck").post(() -> {
            there.countDown();
            try {
                new CountDownLatch(1).await();
            } catch (InterruptedException e) {
                did.add(e.toString());
            }
        });
        assertThat(there.await(HANGS_S, TimeUnit.SECONDS)).isTrue();
    }

    private void worksBesideIt() throws Exception {
        thread("a").post(() -> did.add("a"));
        AppProcess.settle();
        assertThat(did).containsExactly("a");
        leaves();
    }

    @Test public void oneThatATestLeavesInAMessageIsNotInTheWay() throws Exception { worksBesideIt(); }

    @Test public void oneThatATestHasLeftInAMessageIsNotInTheWay() throws Exception { worksBesideIt(); }

    @Test public void whatOneThrowsReachesTheTest() {
        thread("a").post(() -> { throw new IllegalStateException("broken"); });
        assertThat(assertThrows(IllegalStateException.class, AppProcess::settle)).hasMessageThat().isEqualTo("broken");
    }

    private void runs() throws Exception {
        if (free == null) free = thread("free");
        AppProcess.threadsRun();
        free.post(() -> did.add("free"));
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(HANGS_S); did.isEmpty() && System.nanoTime() < end; ) Thread.sleep(1);
        assertThat(did).containsExactly("free");
    }

    @Test public void aTestOverRealThreadsHasThemRun() throws Exception { runs(); }

    @Test public void theyRunAlsoWhenATestBeforeHasHeldThem() throws Exception {
        if (free == null) free = thread("free");
        free.post(() -> did.add("held"));
        AppProcess.settle();
        did.clear();
        runs();
    }

    @Test public void oneThatHasRunIsHeldInTheNext() {
        if (free == null) free = thread("free");
        free.post(() -> did.add("free"));
        assertThat(did).isEmpty();
        shadowOf(free.getLooper()).idle();
        assertThat(did).containsExactly("free");
    }
}
