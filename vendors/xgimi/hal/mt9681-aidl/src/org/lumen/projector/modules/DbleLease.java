// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

import org.lumen.core.CoreCalls;

/**
 * Lumen Core's "dble" lease of the MT9681 family (the family's module capabilities):
 * the vendor's dynamic black off at runtime while at least one module holds it, back when the LAST holder lets go
 * (dble.back, its death, its lease running out), never when another module's hold ends. Each holder is a client of its
 * own (its session), renewed by its calls within {@link #LEASE_MS}.
 *
 * <p>Priority: a module that drives the laser itself and cannot work under the vendor's dynamic black (Dynamic laser)
 * asks as the owner ({@code dble.off owner=1}): while an owner holds, every other client's off answers busy and holds
 * nothing (DBLE is off for review anyway; its back can never end the maintainer's hold), and an owner that comes takes the
 * lease over the switchers holding it (ClipGuard), who learn busy at their next call. One owner at a time, the first.
 *
 * <p>The vendor calls (the family's {@link DbleSwitch}: off with its mark, back) go to the HAL thread in the order the
 * lease decides them, outside this lease's lock and outside the frame capture. Plain Java, any thread.
 */
public final class DbleLease {
    /** A holder that makes no call for this long is dropped (its hold ends), ms. */
    public static final long LEASE_MS = 3000L;

    /** The vendor's dynamic black as the lease switches it (the family's runtime off with its mark, and back). */
    public interface Dble {
        void off();

        void back();
    }

    private final Dble dble;
    private final Executor hal;
    private final LongSupplier clock;
    private final Map<Object, Long> holders = new HashMap<>();
    private Object owner;
    private boolean off;
    /** What the vendor's last DBLE call took on the HAL thread, ms; -1 none yet. */
    private volatile int dbleMs = -1;

    public DbleLease(Dble dble, Executor hal, LongSupplier clock) {
        this.dble = dble;
        this.hal = hal;
        this.clock = clock;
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
        holders.put(client, now);
        if (!off) {
            off = true;
            hal.execute(() -> timed(dble::off));
        }
        return true;
    }

    /** dble.back of {@code client} (or its death): its hold ends; DBLE back only when no holder is left. */
    public synchronized void back(Object client) {
        if (holders.remove(client) == null) return;              // held nothing: another module's hold stays
        if (client.equals(owner)) owner = null;
        release();
    }

    /** The lease's watchdog (every second): a holder silent over {@link #LEASE_MS} is dropped. */
    public synchronized void tick() {
        long now = clock.getAsLong();
        holders.entrySet().removeIf(e -> now - e.getValue() > LEASE_MS);
        if (owner != null && !holders.containsKey(owner)) owner = null;
        release();
    }

    /** Under the lock: DBLE back once nobody holds it. */
    private void release() {
        if (off && holders.isEmpty()) {
            off = false;
            hal.execute(() -> timed(dble::back));
        }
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
