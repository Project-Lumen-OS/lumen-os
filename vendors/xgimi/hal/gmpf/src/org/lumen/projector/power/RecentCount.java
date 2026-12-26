// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import java.util.ArrayDeque;

/** How often something happened lately (plain Java, times of one clock in ms). */
final class RecentCount {
    private final long windowMs;
    private final ArrayDeque<Long> times = new ArrayDeque<>();

    RecentCount(long windowMs) { this.windowMs = windowMs; }

    /** It happened now: how often within the window, this time counted. */
    int add(long now) {
        times.addLast(now);
        return count(now);
    }

    int count(long now) {
        while (!times.isEmpty() && now - times.peekFirst() > windowMs) times.removeFirst();
        return times.size();
    }

    void clear() { times.clear(); }
}
