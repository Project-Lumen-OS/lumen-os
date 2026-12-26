// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.MessageQueue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

import org.robolectric.annotation.Filter;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPausedMessageQueue;

/**
 * The threads of the app with a looper (each HandlerThread) wait for the test, as Robolectric's main thread does: what is posted to one runs
 * when the test lets it, with {@link AppProcess#settle}, {@link AppProcess#run} or {@code shadowOf(looper).idle()}, or when the main thread
 * waits for it ({@link Turns}). Robolectric itself holds the main thread only. Another one would work beside the test, and how far it is at an
 * assertion would depend on the computer.
 *
 * <p>Such a thread stands at a gate, there where it would wait for its next message. It is there from its start on, in every test, and only it
 * takes something out of its queue: one message when {@link Turns} lets it, or what Robolectric asks of it (idle() and its like), one after the
 * other, whoever asks. Robolectric's own way to hold a looper, {@code pause()}, is not used: it is a message itself, so whoever calls idle()
 * before it has come waits for ever.
 *
 * <p>Every Robolectric test has this shadow (robolectric.properties).
 */
@Implements(value = MessageQueue.class, isInAndroidSdk = false)
public final class HeldThreads extends ShadowPausedMessageQueue {
    /** Android's own, for the preferences: {@code commit()} waits for it. */
    private static final String PREFERENCES = "queued-work-looper";
    /** Robolectric's calls to a looper come as messages of these classes. */
    private static final String ROBOLECTRIC = "org.robolectric.shadows.LooperControlService$";
    /** This test lets them all run ({@link AppProcess#threadsRun}). */
    static volatile boolean run;

    // all of them under the lock of this object
    private final Deque<Runnable> asked = new ArrayDeque<>();
    private boolean stands, one, ended;
    /** It was in the middle of a message when a test ended. If it waits there, nobody will bring what it waits for. */
    private boolean left;
    /** It waits for messages by itself, as {@link #run} lets it. */
    private long polls;
    /** It does what Robolectric asks, which looks into the queue by itself. Only the thread of the queue uses it. */
    private boolean inside;

    /** Robolectric does it between two tests. */
    @Override public void reset() {
        super.reset();
        run = false;
        Turns.forget();
        long ptr;
        synchronized (this) {
            asked.clear();
            one = false;
            ptr = polls;
            left = !stands && ptr == 0;
        }
        if (ptr != 0) nativeWake(ptr);          // back to the gate
    }

    @Implementation @Override protected boolean enqueueMessage(Message msg, long when) {
        Thread thread = msg.getTarget().getLooper().getThread();
        if (run || !ofTheApp(thread)) return super.enqueueMessage(msg, when);
        Runnable r = msg.getCallback();
        if (thread != Thread.currentThread() && r != null && r.getClass().getName().startsWith(ROBOLECTRIC)) {
            synchronized (this) {
                asked.add(r);
                stands = false;
                notifyAll();
            }
            return true;
        }
        Turns.whileWaits(Looper.getMainLooper().getThread());
        return super.enqueueMessage(msg, when);
    }

    /** Android calls it before each look for the next message. */
    @Implementation @Override protected void nativePollOnce(long ptr, int timeoutMillis) {
        if (inside || !ofTheApp(Thread.currentThread())) {
            super.nativePollOnce(ptr, timeoutMillis);
            return;
        }
        synchronized (this) { polls = run ? ptr : 0; }
        if (polls != 0) super.nativePollOnce(ptr, timeoutMillis);
        gate();
    }

    /** Until the thread may take a message. */
    private void gate() {
        boolean interrupted = false;
        for (;;) {
            Runnable r;
            synchronized (this) {
                polls = 0;
                left = false;
                while (asked.isEmpty() && !one && !run && !ended) {
                    if (!stands) {
                        stands = true;
                        notifyAll();
                    }
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
                stands = false;
                r = asked.poll();
                if (r == null) one = false;
            }
            if (r == null) break;
            inside = true;
            try {
                r.run();
            } finally {
                inside = false;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    @Filter(order = Filter.Order.AFTER) @Override protected void quit(boolean safe) {
        super.quit(safe);
        synchronized (this) {
            ended = true;
            notifyAll();
        }
    }

    /** What Robolectric's isIdle() asks: the thread does nothing at the moment. */
    @Implementation @Override protected boolean isPolling() {
        synchronized (this) {
            if (stands) return true;
        }
        return super.isPolling();
    }

    private static boolean ofTheApp(Thread t) { return t instanceof HandlerThread && !PREFERENCES.equals(t.getName()); }

    private static HeldThreads of(Looper l) { return Shadow.extract(l.getQueue()); }

    /** The app's threads with a looper but for the main thread, in the order in which they were made. */
    static List<Looper> all() {
        List<Looper> out = new ArrayList<>();
        for (Looper l : ShadowLooper.getAllLoopers()) if (ofTheApp(l.getThread()) && l.getThread().isAlive()) out.add(l);
        out.sort(Comparator.comparingLong(l -> l.getThread().getId()));
        return out;
    }

    /** Until the end of the test nobody stands at a gate. */
    static void letAllRun() {
        run = true;
        for (Looper l : all()) {
            HeldThreads q = of(l);
            synchronized (q) { q.notifyAll(); }
        }
    }

    /** It takes one message if it stands at its gate and one is due. The answer: whether it does. */
    static boolean let(Looper l) {
        HeldThreads q = of(l);
        if (q.isIdle()) return false;
        synchronized (q) {
            if (!q.stands) return false;
            q.stands = false;
            q.one = true;
            q.notifyAll();
            return true;
        }
    }

    /** It does nothing of this test at this moment: it stands at its gate or has ended. */
    static boolean restsNow(Looper l) {
        HeldThreads q = of(l);
        synchronized (q) {
            return q.stands || !l.getThread().isAlive() || q.left && l.getThread().getState() != Thread.State.RUNNABLE;
        }
    }

    /** The same, and waits a millisecond for that. */
    static boolean rests(Looper l) {
        HeldThreads q = of(l);
        synchronized (q) {
            if (restsNow(l)) return true;
            try {
                q.wait(1);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            return q.stands;
        }
    }

    /** What a message threw has ended its thread, as on a device: it goes on to the test. */
    static void thrown(Looper l) {
        if (l.getThread().isAlive()) return;
        try {
            new Handler(l).sendEmptyMessage(0);                 // Robolectric keeps it and answers every message with it
        } catch (IllegalStateException e) {
            if (e.getCause() instanceof RuntimeException) throw (RuntimeException) e.getCause();
            throw new AssertionError(e.getCause());
        }
    }
}
