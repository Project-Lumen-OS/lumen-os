// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import java.util.HashMap;
import java.util.Map;

/**
 * Links of a bonded remote that ended as soon as they were up (plain Java, times of the elapsed clock in ms). A remote that was paired with
 * another system on the same projector has other keys for the same address: it answers, the encryption fails, and that goes on for ever. A
 * remote that only sleeps keeps its link.
 */
final class BrokenLinks {
    static final int ENOUGH = 2;
    static final long SHORT_MS = 4_000, WITHIN_MS = 60_000;

    private record Broken(int times, long first) { }

    private final Map<String, Long> up = new HashMap<>();
    private final Map<String, Broken> broken = new HashMap<>();

    void up(String addr, long now) { up.put(addr, now); }

    void down(String addr, long now) {
        Long since = up.remove(addr);
        if (since == null || now - since >= SHORT_MS) return;
        Broken b = broken.get(addr);
        broken.put(addr, b == null || now - b.first >= WITHIN_MS ? new Broken(1, now) : new Broken(b.times + 1, b.first));
    }

    boolean enough(String addr, long now) {
        Broken b = broken.get(addr);
        return b != null && b.times >= ENOUGH && now - b.first < WITHIN_MS;
    }

    /** Its keys reach Android, or it has a new bond: what was before means nothing. */
    void forget(String addr) { broken.remove(addr); }
}
