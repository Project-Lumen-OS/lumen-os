// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

/**
 * A bonded XGIMI remote that advertises its pairing mode while it is not connected: has it lost its keys (reset, battery swap), or does it
 * only wake up (plain Java, times of the elapsed clock in ms)? A sleeping remote that wakes on a key press advertises to reconnect, and a
 * LOW_LATENCY scan sees that before the host's background connection completes. A reset one stays in pairing mode for tens of seconds. So
 * its bond is removed only when it still advertises after {@link #confirmMs} and has not connected meanwhile: the delay costs little.
 * A remote that is known by its name alone (JMGO) gets {@link #CONFIRM_NAMED_MS}, for nobody has seen what it advertises when it only wakes.
 * UNVERIFIED on the device: that a reset XGIMI remote advertises with its bonded identity address (if not, it is not re-paired
 * automatically: 'Pair remote' pairs it as a new device).
 */
final class RepairCandidate {
    /** With a LOW_LATENCY scan: the advert must persist this long, the last one be at most this old. */
    private static final long CONFIRM_MS = 3_000, FRESH_MS = 1_500;
    /** The same scan and a remote whose name is the only sign: its link may take longer than 3 s to come up. */
    private static final long CONFIRM_NAMED_MS = 6_000;
    /** The same with a BALANCED (1 s every 4 s) / LOW_POWER (0.5 s every 5 s) scan. */
    private static final long CONFIRM_SLOW_MS = 11_000, FRESH_SLOW_MS = 5_500;

    final String addr;
    final long confirmMs;
    /** Its name is the only sign ({@link RemoteMatch#named}). */
    final boolean named;
    private final long freshMs, first;
    private long last;
    private boolean linked, marked;

    RepairCandidate(String addr, long now, boolean fastScan, boolean named) {
        this.addr = addr;
        this.named = named;
        confirmMs = !fastScan ? CONFIRM_SLOW_MS : named ? CONFIRM_NAMED_MS : CONFIRM_MS;
        freshMs = fastScan ? FRESH_MS : FRESH_SLOW_MS;
        first = last = now;
    }

    void seen(long now) { last = now; }

    /** It sends the pairing advertisement of the stock, which no waking remote does. */
    void marked() { marked = true; }

    /** Its link says nothing: a remote that was paired with another system on this projector answers, and the encryption fails each time. */
    boolean certain() { return marked; }

    /** An ACL link of it came up. */
    void linked() { linked = true; }

    /** So long after its link came up a remote in use is no longer {@link #seen}, and one whose link breaks is. */
    long settleMs() { return freshMs + 200; }

    long seenForMs() { return last - first; }

    /** Why it is only a waking remote, {@link #confirmMs} after the first advert; null when it is in pairing mode. */
    String waking(long now, boolean manual) {
        if (now - last > freshMs || last - first < confirmMs - freshMs) {
            return "stopped advertising pairing mode within " + confirmMs / 1000 + " s (a waking remote)";
        }
        return linked && !manual && !marked ? "ACL connected meanwhile (a waking remote)" : null;
    }
}
