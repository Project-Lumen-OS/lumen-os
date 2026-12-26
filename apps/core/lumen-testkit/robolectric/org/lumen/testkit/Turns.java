// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.os.Looper;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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
    /** Let to a message and not back at the gate: such a thread waits for another one. */
    private static final Set<Looper> OPEN = new LinkedHashSet<>();
    /** When something was done last ({@link System#nanoTime}). */
    private static long moved;
    /** The one that looks after the main thread in this test. */
    private static final AtomicReference<Thread> WATCH = new AtomicReference<>();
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
        if (HeldThreads.run) return false;
        if (OPEN.isEmpty()) moved = System.nanoTime();
        List<Looper> all = HeldThreads.all();
        for (Looper l : OPEN) if (!all.contains(l)) all.add(l);     // one that has ended meanwhile
        boolean any = rest(all, enough);
        for (Looper l : all) {
            while (!enough.getAsBoolean() && HeldThreads.let(l)) {
                any = true;
                OPEN.add(l);
                rest(all, enough);
            }
        }
        if (any) moved = System.nanoTime();
        else for (Looper l : OPEN) hangs(l.getThread(), moved);
        return any;
    }

    /**
     * Until each of them stands at its gate or waits for another thread. The answer: whether one is back that has waited. One that was seen
     * waiting can have what it waits for a moment later, from a thread that is looked at after it, and then it is the next to go on. So they
     * are looked at again until nobody has moved in between.
     */
    private static boolean rest(List<Looper> all, BooleanSupplier enough) {
        boolean back = look(all, enough);
        while (!enough.getAsBoolean() && !(still(all) && still(all))) back |= look(all, enough);
        return back;
    }

    /** Twice in a row: the first look can pass one by whom the last of them wakes. */
    private static boolean still(List<Looper> all) {
        for (Looper l : all) if (HeldThreads.restsNow(l) ? OPEN.contains(l) : !waits(l.getThread())) return false;
        return true;
    }

    private static boolean look(List<Looper> all, BooleanSupplier enough) {
        boolean back = false;
        for (Looper l : all) {
            for (long since = System.nanoTime(); ; hangs(l.getThread(), since)) {
                if (HeldThreads.rests(l)) {
                    if (OPEN.remove(l)) {
                        back = true;
                        HeldThreads.thrown(l);
                    }
                    break;
                }
                if (waits(l.getThread())) break;
                if (enough.getAsBoolean()) return back;
            }
        }
        return back;
    }

    /** The test is over, whatever a thread is still in the middle of. */
    static void forget() {
        WATCH.set(null);
        synchronized (Turns.class) {
            OPEN.clear();
            thrown = null;
        }
    }

    /** A thread is still in the middle of a message. */
    static synchronized boolean open() { return !OPEN.isEmpty(); }

    private static void hangs(Thread t, long since) {
        if (System.nanoTime() - since < TimeUnit.SECONDS.toNanos(HANGS_S)) return;
        AssertionError e = new AssertionError(t.getName() + " hangs");
        e.setStackTrace(t.getStackTrace());
        throw e;
    }

    /** Robolectric's idle(): a test waits in it for the thread that it lets work, and that one may wait for another. */
    private static final String[] IDLE = {"org.robolectric.shadows.ShadowPausedLooper", "org.robolectric.shadows.LooperControlService"};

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
            if (c.startsWith("java.") || c.startsWith("jdk.") || c.startsWith("com.google.common.util.concurrent.") || is(c, IDLE)) continue;
            return c.startsWith("org.lumen.") && !is(c, Turns.class.getName()) && !is(c, HeldThreads.class.getName());
        }
        return false;
    }

    private static boolean is(String c, String... classes) {
        for (String of : classes) if (c.equals(of) || c.startsWith(of + "$")) return true;
        return false;
    }

    /** From now on until the end of the test the held threads work while {@code main} waits. */
    static void whileWaits(Thread main) {
        if (WATCH.get() != null) return;
        Thread watch = new Thread(() -> {
            BooleanSupplier enough = () -> WATCH.get() != Thread.currentThread() || !waits(main);
            while (WATCH.get() == Thread.currentThread()) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));
                if (enough.getAsBoolean()) continue;
                try {
                    round(enough);
                } catch (Throwable t) {
                    synchronized (Turns.class) {
                        if (WATCH.get() == Thread.currentThread()) thrown = t;
                    }
                }
            }
        }, "looks whether the main thread waits");
        watch.setDaemon(true);
        if (WATCH.compareAndSet(null, watch)) watch.start();
    }
}
