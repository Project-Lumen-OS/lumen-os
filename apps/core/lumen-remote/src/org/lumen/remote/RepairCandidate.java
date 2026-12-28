// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

/**
 * A bonded remote that advertises its pairing mode while it is not connected: has it lost its keys (reset, battery swap, paired with the
 * system of the maker meanwhile), or does it only wake up (plain Java, times of the elapsed clock in ms)? A sleeping remote that wakes on a key press advertises to reconnect, and a
 * LOW_LATENCY scan sees that before the host's background connection completes. A reset one stays in pairing mode for tens of seconds. So
 * its bond is removed only when it still advertises after {@link #confirmMs} and has not connected meanwhile: the delay costs little.
 * UNVERIFIED on the device: that a reset XGIMI remote advertises with its bonded identity address (if not, it is not re-paired
 * automatically: 'Pair remote' pairs it as a new device).
 */
final class RepairCandidate {
    /** With a LOW_LATENCY scan: the advert must persist this long, the last one be at most this old. */
    private static final long CONFIRM_MS = 3_000, FRESH_MS = 1_500;
    /** The same with a BALANCED (1 s every 4 s) / LOW_POWER (0.5 s every 5 s) scan. */
    private static final long CONFIRM_SLOW_MS = 11_000, FRESH_SLOW_MS = 5_500;

    /** An advertisement that does not say "pairing" ({@link RemoteMatch#unsure}) has to go on longer: a waking remote is connected by then. */
    private static final long UNSURE_MS = 8_000, UNSURE_SLOW_MS = 16_000;

    final String addr, name;
    /** It says that it wants to be paired. */
    final boolean sure;
    final long confirmMs;
    private final long freshMs, first;
    private long last;
    private boolean linked;

    RepairCandidate(String addr, String name, boolean sure, long now, boolean fastScan) {
        this.addr = addr;
        this.name = name;
        this.sure = sure;
        confirmMs = sure ? fastScan ? CONFIRM_MS : CONFIRM_SLOW_MS : fastScan ? UNSURE_MS : UNSURE_SLOW_MS;
        freshMs = fastScan ? FRESH_MS : FRESH_SLOW_MS;
        first = last = now;
    }

    void seen(long now) { last = now; }

    /** An ACL link of it came up. */
    void linked() { linked = true; }

    long seenForMs() { return last - first; }

    /** Why it is only a waking remote, {@link #confirmMs} after the first advert; null when it is in pairing mode. */
    String waking(long now, boolean manual) {
        if (now - last > freshMs || last - first < confirmMs - freshMs) {
            return "stopped advertising pairing mode within " + confirmMs / 1000 + " s (a waking remote)";
        }
        return linked && !manual ? "ACL connected meanwhile (a waking remote)" : null;
    }
}
