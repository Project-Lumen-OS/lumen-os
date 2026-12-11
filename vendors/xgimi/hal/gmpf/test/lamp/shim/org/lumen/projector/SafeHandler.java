// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.util.PriorityQueue;

/**
 * Host shim of the app's SafeHandler: every "thread" of the lamp classes (main, lumen-hal, lumen-lamp, lumen-powerui) is one
 * queue in virtual time, run in the order of their due time and then of posting, so a scenario is deterministic.
 * Like the real one, a throwing task is caught.
 */
public final class SafeHandler {
    private static final class Item {
        long at, seq;
        Runnable r;
        SafeHandler h;
    }
    public static final class Looper {
        public Thread getThread() { return Thread.currentThread(); }
    }
    private static final PriorityQueue<Item> Q =
            new PriorityQueue<>((a, b) -> a.at != b.at ? Long.compare(a.at, b.at) : Long.compare(a.seq, b.seq));
    private static long sNow, sSeq;
    private final Looper looper = new Looper();

    public SafeHandler(String name) {}
    public static SafeHandler newThread(String name) { return new SafeHandler(name); }
    public boolean post(Runnable r) { return postDelayed(r, 0); }
    public boolean postDelayed(Runnable r, long ms) {
        Item i = new Item();
        i.at = sNow + ms;
        i.seq = sSeq++;
        i.r = r;
        i.h = this;
        Q.add(i);
        return true;
    }
    public void removeCallbacks(Runnable r) { Q.removeIf(i -> i.h == this && i.r == r); }
    public Looper getLooper() { return looper; }
    public boolean isCurrentThread() { return true; }

    /** Test: run everything due within the next {@code ms} of virtual time. */
    public static void advance(long ms) {
        long end = sNow + ms;
        while (!Q.isEmpty() && Q.peek().at <= end) {
            Item i = Q.poll();
            sNow = Math.max(sNow, i.at);
            try { i.r.run(); } catch (Throwable t) { android.util.Log.w("SafeHandler", "task: " + t); }
        }
        sNow = end;
    }
}
