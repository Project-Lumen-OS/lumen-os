// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

/**
 * Which HAL items to read now, of the signal and of the sensor card (lumen-sensors). Every vendor call of every app goes
 * through one vendor thread, with the light and the
 * keystone, so the reads of the signal spend at most {@link #MAX_PER_SECOND} calls per second for all clients together, and
 * none while nobody wants to know. A read somebody waits for goes at once ({@link #book} counts it) and the periodic ones
 * wait until it is paid for. Pure, host tested.
 */
public final class SignalBudget<I> {
    public static final int MAX_PER_SECOND = 2;
    static final long WINDOW_MS = 1_000L;

    private final Set<I> items;
    private final Map<I, Long> last = new HashMap<>();
    /** when each call counts: now, or for the calls above the allowance in a later second */
    private final List<Long> spent = new ArrayList<>();

    /** {@code items}: what may be read at all; of those that wait equally long the first one goes first. */
    public SignalBudget(Set<I> items) { this.items = items; }

    /** A rate waits for its confirmation: {@code i} (wanted every {@code every} ms) is due {@code ms} after {@code now}. */
    void soon(I i, long now, long ms, long every) { last.computeIfPresent(i, (k, t) -> Math.min(t, now + ms - every)); }

    /** {@code i} was not read yet: due as soon as there is room. */
    public void forget(I i) { last.remove(i); }

    /** A new signal: what earlier reads still owe is dropped, only the last second counts. */
    void forgive(long now) { spent.removeIf(t -> t > now); }

    /**
     * The items to read now, what the last second left room for, the longest overdue first (a slow item waiting since
     * its period ended is never starved by the fast ones). {@code every}: how often an item is wanted now
     * ({@link Need#NEVER}, a period or {@link Need#ONCE}); {@code calls}: what one read of it costs. An item that costs more
     * than a second allows goes alone. The caller books what it reads.
     */
    public List<I> due(long now, ToLongFunction<I> every, ToIntFunction<I> calls) {
        List<I> out = new ArrayList<>(), ready = new ArrayList<>();
        spent.removeIf(t -> now - t >= WINDOW_MS);
        int used = spent.size();
        for (I i : items) if (every.applyAsLong(i) != Need.NEVER && overdue(i, now, every) >= 0) ready.add(i);
        ready.sort((x, y) -> Long.compare(overdue(y, now, every), overdue(x, now, every)));
        for (I i : ready) {
            int cost = calls.applyAsInt(i);
            if (used > 0 && used + cost > MAX_PER_SECOND) break;
            used += cost;
            out.add(i);
        }
        return out;
    }

    /** {@code i} is read now with {@code calls} vendor calls. */
    public void book(I i, int calls, long now) {
        last.put(i, now);
        for (int k = 0; k < calls; k++) {
            long at = now;
            while (counted(at) >= MAX_PER_SECOND) at += WINDOW_MS;
            spent.add(at);
        }
    }

    private int counted(long at) {
        int n = 0;
        for (long t : spent) if (t > at - WINDOW_MS && t <= at) n++;
        return n;
    }

    /** How long past its period the item is (never read = the most), negative = not due yet (a ONCE item read). */
    private long overdue(I i, long now, ToLongFunction<I> every) {
        Long t = last.get(i);
        if (t == null) return Long.MAX_VALUE / 2;
        long ms = every.applyAsLong(i);
        return ms == Need.ONCE ? -1 : now - t - ms;
    }
}
