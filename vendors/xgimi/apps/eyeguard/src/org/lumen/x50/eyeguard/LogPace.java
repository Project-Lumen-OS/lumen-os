// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * When to log the armed state (pure, host-tested). Watch ticks every second and the ARMED reason carries the
 * detector's uptime ("hd_server2 pid N up S s"), so logging every change of the text logged every second. This logs
 * a change of the state (kind + reason without the uptime) at once, and the same state again at most once per
 * {@link #HEARTBEAT_MS}.
 */
final class LogPace {
    /** the same state is logged again at most this often */
    static final long HEARTBEAT_MS = 60_000;

    private String lastKey;
    private long lastAt;

    /** The state for logging: kind and reason, with the detector's growing uptime ("up 12 s") removed. */
    static String key(Object kind, String why) {
        return kind + ":" + (why == null ? "" : why.replaceAll(" up [0-9]+ s", ""));
    }

    /** True when the state k (from {@link #key}) must be logged now: it changed, or HEARTBEAT_MS passed since the last line. */
    boolean should(String k, long now) {
        if (!k.equals(lastKey)) {
            lastKey = k;
            lastAt = now;
            return true;
        }
        if (now - lastAt >= HEARTBEAT_MS) {
            lastAt = now;
            return true;
        }
        return false;
    }
}
