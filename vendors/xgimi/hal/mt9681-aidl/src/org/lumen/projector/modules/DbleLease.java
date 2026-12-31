// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

import org.lumen.core.CoreCalls;

/**
 * Lumen Core's "dble" lease of the MT9681 family (the family's module capabilities):
 * the vendor's dynamic black off while at least one module holds it, back when the LAST holder lets go
 * (dble.back, its death, its lease running out), never when another module's hold ends. Each holder is a client of its
 * own (its session), renewed by its calls within {@link #LEASE_MS}.
 *
 * <p>Priority: a module that drives the laser itself and cannot work under the vendor's dynamic black (Dynamic laser)
 * asks as the owner ({@code dble.off owner=1}): while an owner holds, every other client's off answers busy and holds
 * nothing (DBLE is off for review anyway; its back can never end the maintainer's hold), and an owner that comes takes the
 * lease over the switchers holding it (ClipGuard), who learn busy at their next call. One owner at a time, the first.
 *
 * <p>A back that the vendor did not take, of this run of the app or of the one before it, is sent again every {@link #RETRY_MS} while
 * nobody holds DBLE ({@link Dble#owed}), each time after twice the pause, at most {@link #RETRY_MAX_MS}. So is one for another picture than
 * the one on screen, which mostly comes back before that, with the event of the vendor for that picture.
 *
 * <p>While somebody holds it the vendor's dynamic black is looked at every second ({@link #tick}), and goes off again when the vendor has
 * switched it on by itself ({@link Dble#retake}).
 *
 * <p>The vendor calls (the family's {@link DbleSwitch}) go to the HAL thread in the order the
 * lease decides them, outside this lease's lock and outside the frame capture. Every hold and its end is a line of the log, with the package and
 * the reason. Plain Java, any thread.
 */
public final class DbleLease {
    /** A holder that makes no call for this long is dropped (its hold ends), ms. */
    public static final long LEASE_MS = 3000L;
    /** The first pause before a back is tried again, and the longest. */
    static final long RETRY_MS = 5000L, RETRY_MAX_MS = 300_000L;

    /** The vendor's dynamic black as the lease switches it. */
    public interface Dble {
        void off();

        void back();

        /** The dynamic black of the user is still off somewhere, and nobody holds it. Never waits for the vendor. */
        default boolean owed() { return false; }

        /** Off again if the vendor has switched it on by itself under the hold; true when it had to be. */
        default boolean retake() { return false; }
    }

    private final Dble dble;
    private final Executor hal;
    private final LongSupplier clock;
    private final StateLog log;
    private final Map<Object, Long> holders = new HashMap<>();
    private Object owner;
    private boolean off;
    /** A look at the vendor's switch is on its way to the HAL thread. */
    private boolean looking;
    /** The backs on their way to the HAL thread, and when the last one was sent. */
    private int backs;
    private long backAt, pause = RETRY_MS;
    /** What the vendor's last DBLE call took on the HAL thread, ms; -1 none yet. */
    private volatile int dbleMs = -1;

    DbleLease(Dble dble, Executor hal, LongSupplier clock, StateLog log) {
        this.dble = dble;
        this.hal = hal;
        this.clock = clock;
        this.log = log;
    }

    /**
     * dble.off of {@code client} ({@code asOwner}: it drives the laser and owns DBLE while it holds): true = held (DBLE
     * off, renewed), false = busy (an owner holds DBLE; nothing held for this client).
     */
    public synchronized boolean off(Object client, boolean asOwner) {
        long now = clock.getAsLong();
        if (owner != null && !CoreCalls.sameApp(owner, client)) {
            holders.remove(client);
            return false;
        }
        if (asOwner && !client.equals(owner)) {                      // nobody was, or an earlier life of the same module
            owner = client;
            holders.clear();                                         // the switchers learn busy at their next call
        }
        if (holders.put(client, now) == null) log.happened("DBLE off for " + name(client) + (asOwner ? ", which drives the light" : ""));
        if (!off) {
            off = true;
            hal.execute(() -> timed(dble::off));
        }
        return true;
    }

    /** dble.back of {@code client}: its hold ends; DBLE back only when no holder is left. */
    public void back(Object client) { ends(client, "it let go"); }

    /** {@code client} died, was switched off or removed: the same. */
    public void gone(Object client) { ends(client, "it has ended"); }

    private synchronized void ends(Object client, String why) {
        if (holders.remove(client) == null) return;              // held nothing: another module's hold stays
        ended(client, why);
        release();
    }

    private void ended(Object client, String why) {
        if (client.equals(owner)) owner = null;
        log.happened((holders.isEmpty() ? "DBLE back from " : "DBLE stays off after ") + name(client) + ": " + why);
    }

    private static String name(Object client) {
        String pkg = CoreCalls.pkg(client);
        return pkg == null ? String.valueOf(client) : pkg;
    }

    /** The lease's watchdog (every second): a holder silent over {@link #LEASE_MS} is dropped, and what somebody holds is looked at. */
    public synchronized void tick() {
        long now = clock.getAsLong();
        for (Iterator<Map.Entry<Object, Long>> i = holders.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Object, Long> e = i.next();
            if (now - e.getValue() <= LEASE_MS) continue;
            i.remove();
            ended(e.getKey(), "nothing heard of it for " + LEASE_MS + " ms");
        }
        release();
        log.look();
        if (off) look();
        if (off || backs > 0 || now - backAt < pause || !dble.owed()) return;
        pause = Math.min(2 * pause, RETRY_MAX_MS);
        giveBack();
    }

    /** Under the lock: DBLE back once nobody holds it. */
    private void release() {
        if (off && holders.isEmpty()) {
            off = false;
            pause = RETRY_MS;
            giveBack();
        }
    }

    /** Under the lock: one back to the HAL thread. A module that takes DBLE meanwhile comes behind it, so its off is the last word. */
    private void giveBack() {
        backs++;
        backAt = clock.getAsLong();
        hal.execute(() -> {
            try {
                timed(dble::back);
            } finally {
                synchronized (this) {
                    backs--;
                }
            }
        });
    }

    /** Under the lock: one look at a time, however long the vendor's thread is busy. */
    private void look() {
        if (looking) return;
        looking = true;
        hal.execute(() -> {
            try {
                long t = clock.getAsLong();
                if (!dble.retake()) return;
                dbleMs = (int) Math.max(0, clock.getAsLong() - t);
                log.happened("DBLE off again: the vendor had switched it on");
            } finally {
                synchronized (this) {
                    looking = false;
                }
            }
        });
    }

    /** One vendor DBLE call on the HAL thread, its time kept for the answers (dble_ms). */
    private void timed(Runnable call) {
        long t = clock.getAsLong();
        call.run();
        dbleMs = (int) Math.max(0, clock.getAsLong() - t);
    }

    public int dbleMs() { return dbleMs; }

    /** DBLE is off for at least one holder. */
    public synchronized boolean held() { return off; }

    /** {@code client} holds DBLE off now. */
    public synchronized boolean holds(Object client) { return holders.containsKey(client); }
}
