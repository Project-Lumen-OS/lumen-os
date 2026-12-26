// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import java.util.HashMap;
import java.util.Map;

/** Which addresses are left alone for a while: three failed bonds, or a bond a moment ago (plain Java, times of the elapsed clock in ms). */
final class BondPause {
    static final int FAILS = 3;
    static final long FAILED_MS = 10 * 60_000;
    /** A just bonded remote that is not reported connected yet must not look "reset". */
    static final long BONDED_MS = 60_000;

    private final Map<String, Integer> fails = new HashMap<>();
    private final Map<String, Long> until = new HashMap<>();

    boolean pauses(String addr, long now) {
        Long t = until.get(addr);
        return t != null && now < t;
    }

    /** True when this failure begins a pause. */
    boolean failed(String addr, long now) {
        int n = fails.merge(addr, 1, Integer::sum);
        if (n < FAILS) return false;
        fails.put(addr, 0);
        until.put(addr, now + FAILED_MS);
        return true;
    }

    void bonded(String addr, long now) {
        fails.remove(addr);
        until.put(addr, now + BONDED_MS);
    }

    /** The user asks: every address counts again. */
    void clear() {
        fails.clear();
        until.clear();
    }
}
