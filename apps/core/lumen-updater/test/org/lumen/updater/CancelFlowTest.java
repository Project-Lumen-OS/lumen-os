// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Host check of Cancel during an install (CancelFlow + its wiring in UpdateService). Problem a user report,
 * a user report (HB beta35) and a user report (Z9X 1.1.0-beta5): the update screen froze 5 s after Cancel and Android
 * reported an ANR, the main thread waited in UpdateEngine.cancel while update_engine wrote the payload.
 * Usage: java org.lumen.updater.CancelFlowTest path/to/UpdateService.java
 */
public final class CancelFlowTest {
    private static int fails, runs;

    private static void eq(String what, Object want, Object got) {
        runs++;
        if (want == null ? got != null : !want.equals(got)) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    /** The press returns at once while the engine's cancel still blocks, and the cancel runs on another thread. */
    private static void pressReturnsAtOnce() throws InterruptedException {
        CountDownLatch engine = new CountDownLatch(1);
        AtomicReference<Thread> ranOn = new AtomicReference<>();
        long t0 = System.nanoTime();
        Thread t = CancelFlow.start(true, () -> {
            ranOn.set(Thread.currentThread());
            try {
                engine.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }, e -> { });
        long ms = (System.nanoTime() - t0) / 1_000_000;
        eq("start returns before the blocked cancel ends", true, ms < 500);
        eq("a thread is started", true, t != null);
        t.join(2000);
        eq("the cancel still runs (not waited for by the press)", true, t.isAlive());
        eq("the cancel runs off the calling thread", true, ranOn.get() != null && ranOn.get() != Thread.currentThread());
        engine.countDown();
        t.join(2000);
        eq("the cancel thread ends once the engine answers", false, t.isAlive());
    }

    /** No install running: nothing is cancelled, no thread. */
    private static void nothingToCancel() {
        boolean[] ran = {false};
        Thread t = CancelFlow.start(false, () -> ran[0] = true, e -> { });
        eq("no thread when no install runs", null, t);
        eq("the engine is not called", false, ran[0]);
        long t0 = System.nanoTime();
        CancelFlow.await(null);
        eq("await(null) returns at once", true, (System.nanoTime() - t0) / 1_000_000 < 100);
    }

    /** The clean-up job reads the engine state only after the engine's cancel returned (order as before). */
    private static void cleanupAfterCancel() throws InterruptedException {
        List<String> order = new CopyOnWriteArrayList<>();
        CountDownLatch engine = new CountDownLatch(1);
        Thread cancel = CancelFlow.start(true, () -> {
            try {
                engine.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            order.add("cancel");
        }, e -> { });
        JobRunner jobs = new JobRunner();
        CountDownLatch done = new CountDownLatch(1);
        jobs.start(ServiceJob.OTHER, () -> {
            CancelFlow.await(cancel);
            order.add("status");
            done.countDown();
        }, e -> { });
        Thread.sleep(300);
        eq("the clean-up waits while the engine's cancel blocks", "[]", order.toString());
        engine.countDown();
        done.await(5, TimeUnit.SECONDS);
        eq("the clean-up reads the state after the cancel", "[cancel, status]", order.toString());
    }

    /** A hung binder does not hold the clean-up forever. */
    private static void awaitBounded() throws InterruptedException {
        CountDownLatch never = new CountDownLatch(1);
        Thread t = CancelFlow.start(true, () -> {
            try {
                never.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }, e -> { });
        long t0 = System.nanoTime();
        CancelFlow.await(t, 200);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        eq("await gives up after its limit", true, ms >= 150 && ms < 2000);
        eq("the limit of the service is one minute", 60_000L, CancelFlow.AWAIT_MS);
        never.countDown();
        t.join(2000);
    }

    /** A Throwable of the engine's cancel is reported, never thrown out of its thread. */
    private static void failureReported() throws InterruptedException {
        AtomicReference<Throwable> got = new AtomicReference<>();
        AtomicReference<Throwable> uncaught = new AtomicReference<>();
        Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, e) -> uncaught.set(e));
        try {
            Thread t = CancelFlow.start(true, () -> { throw new IllegalStateException("binder died"); }, got::set);
            t.join(2000);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(old);
        }
        eq("the failure goes to the callback", "binder died", got.get() == null ? null : got.get().getMessage());
        eq("nothing is thrown out of the cancel thread", null, uncaught.get());
    }

    /** UpdateService: the Cancel press never calls the engine on its own (main) thread. */
    private static void wiring(String path) throws Exception {
        String s = new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        int a = s.indexOf("case ACTION_CANCEL:");
        int b = a < 0 ? -1 : s.indexOf("case ACTION_REVERT:", a);
        eq("UpdateService has the Cancel case", true, a >= 0 && b > a);
        if (a < 0 || b < a) return;
        String c = s.substring(a, b);
        String direct = c.replace("() -> InstallWay.current().cancel()", "");
        eq("no direct InstallWay cancel in the Cancel case", false, direct.contains("InstallWay.current().cancel()"));
        eq("no direct Engine cancel in the Cancel case", false, direct.contains("Engine.get().cancel()"));
        eq("the engine's cancel goes through CancelFlow.start", true,
                c.contains("CancelFlow.start(st.state() == UpdateState.INSTALLING,")
                        && c.contains("() -> InstallWay.current().cancel()"));
        int w = c.indexOf("runWorker(");
        int aw = c.indexOf("CancelFlow.await(engineCancel);");
        int st = c.indexOf(".status()");
        eq("the clean-up job waits for the cancel before it reads the engine state", true,
                w >= 0 && aw > w && st > aw);
    }

    public static void main(String[] a) throws Exception {
        pressReturnsAtOnce();
        nothingToCancel();
        cleanupAfterCancel();
        awaitBounded();
        failureReported();
        if (a.length > 0) wiring(a[0]);
        else eq("UpdateService.java path given", true, false);
        System.out.println(fails == 0 ? "cancel tests passed=" + runs + " failed=0" : "cancel tests failed=" + fails);
        if (fails != 0) System.exit(1);
    }
}
