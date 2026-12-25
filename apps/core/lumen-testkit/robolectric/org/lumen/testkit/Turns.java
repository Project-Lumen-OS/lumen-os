// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/**
 * The held threads work one after the other, one message at a time. A thread that waits for another in the middle of a message (a latch, a
 * future) lets the next ones go on, and is the first to go on itself when it has what it waited for. The main thread is no exception: while it
 * waits in the code of the app or of a test, the others work.
 */
final class Turns {
    /** Real time: nothing in a test takes so long, the thread hangs. */
    private static final long HANGS_S = 120;
    private static final ExecutorService LETS = Executors.newCachedThreadPool(r -> daemon(r, "lets a thread of the app work"));
    /** The messages in which a thread waits for another one. */
    private static final Map<Looper, Future<?>> OPEN = new LinkedHashMap<>();
    /** When something was done last ({@link System#nanoTime}). */
    private static long moved;
    private static final AtomicBoolean WATCHED = new AtomicBoolean();
    /** What a thread of the app threw while the main thread waited. */
    private static Throwable thrown;

    private Turns() {}

    /** Every held thread does what is due. The answer: whether there was anything. */
    static boolean round() { return round(() -> false); }

    private static synchronized boolean round(BooleanSupplier enough) {
        if (thrown != null) {
            Throwable t = thrown;
            thrown = null;
            throw new AssertionError("a thread of the app ended with an exception", t);
        }
        if (OPEN.isEmpty()) moved = System.nanoTime();
        boolean any = goOn();
        for (Looper l : HeldThreads.all()) {
            while (!OPEN.containsKey(l) && HeldThreads.due(l)) {
                any = true;
                Future<?> message = LETS.submit(() -> shadowOf(l).runOneTask());
                if (!over(l, message)) OPEN.put(l, message);
                goOn();
                moved = System.nanoTime();
                if (enough.getAsBoolean()) return true;
            }
        }
        if (any) moved = System.nanoTime();
        for (Looper l : OPEN.keySet()) hangs(l.getThread(), moved);
        return any;
    }

    /** The test is over, whatever a thread is still in the middle of. */
    static synchronized void forget() {
        OPEN.clear();
        thrown = null;
    }

    /** A thread is still in the middle of a message. */
    static synchronized boolean open() { return !OPEN.isEmpty(); }

    /** Whoever has what it waited for goes on. */
    private static boolean goOn() {
        boolean any = false;
        for (Iterator<Map.Entry<Looper, Future<?>>> i = OPEN.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Looper, Future<?>> e = i.next();
            if (!over(e.getKey(), e.getValue())) continue;
            i.remove();
            any = true;
        }
        return any;
    }

    /** The message is done; false: its thread waits for another one. */
    private static boolean over(Looper l, Future<?> message) {
        for (long since = System.nanoTime(); ; hangs(l.getThread(), since)) {
            try {
                message.get(1, TimeUnit.MILLISECONDS);
                return true;
            } catch (TimeoutException e) {
                if (waits(l.getThread())) return false;
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            } catch (ExecutionException e) {
                if (e.getCause() instanceof RuntimeException) throw (RuntimeException) e.getCause();
                throw new AssertionError(e.getCause());
            }
        }
    }

    private static void hangs(Thread t, long since) {
        if (System.nanoTime() - since < TimeUnit.SECONDS.toNanos(HANGS_S)) return;
        AssertionError e = new AssertionError(t.getName() + " hangs");
        e.setStackTrace(t.getStackTrace());
        throw e;
    }

    /** {@code t} waits for another thread in the code of the app or of a test, and what it waits for is not there yet. */
    private static boolean waits(Thread t) {
        Object at = LockSupport.getBlocker(t);
        Thread.State state = t.getState();
        if (state != Thread.State.WAITING && state != Thread.State.TIMED_WAITING && state != Thread.State.BLOCKED) return false;
        if (at instanceof Future && ((Future<?>) at).isDone()) return false;
        if (at != null && at.getClass().getEnclosingClass() == CountDownLatch.class && at.toString().contains("State = 0,")) return false;
        for (StackTraceElement e : t.getStackTrace()) {
            String c = e.getClassName();
            if (c.equals("java.lang.Thread") && e.getMethodName().startsWith("sleep")) return false;
            if (!c.startsWith("java.") && !c.startsWith("jdk.")) return c.startsWith("org.lumen.") && !c.startsWith(Turns.class.getName());
        }
        return false;
    }

    /** From now on the held threads work while {@code main} waits. */
    static void whileWaits(Thread main) {
        if (WATCHED.getAndSet(true)) return;
        daemon(() -> {
            for (;;) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));
                if (!waits(main)) continue;
                try {
                    round(() -> !waits(main));
                } catch (Throwable t) {
                    synchronized (Turns.class) { thrown = t; }
                }
            }
        }, "looks whether the main thread waits").start();
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }
}
