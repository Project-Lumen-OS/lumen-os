// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast.core;

/**
 * Peer discovery held off while another Lumen receiver plays (call("hold_discovery", ms), the AirPlay app during
 * its sessions). Discovery alternates scanning and listening on the Wi-Fi Direct social channels, so the one radio
 * leaves the access point's channel every second or so: AirPlay packets then arrive in bursts with gaps of several
 * hundred ms (owner's RS30 Pro Flagship, 2026-12-07: 66 scans in 81 s of AirPlay). The stock firmware does the same: its
 * MiracastManager stops the screen mirroring service while its AirPlay screen is in front.
 *
 * A hold is a lease: it ends by itself {@link #MAX_MS} at most after the last renewal, so a holder that died leaves
 * the receiver visible again. Plain Java, no Android: test/run_core.sh runs it.
 */
public final class DiscoveryHold {
    /** The longest lease a call may ask for (the AirPlay app renews every 30 s with 90 s). */
    public static final long MAX_MS = 120_000;

    private long until;  // elapsed ms when the hold ends, 0 = none

    /** The lease of call("hold_discovery", arg) in ms: digits only, 0 = release, at most MAX_MS; null = no valid value. */
    public static Long parse(String arg) {
        if (arg == null || arg.isEmpty() || arg.length() > 9) return null;
        for (int i = 0; i < arg.length(); i++) {
            char ch = arg.charAt(i);
            if (ch < '0' || ch > '9') return null;
        }
        return Math.min(Long.parseLong(arg), MAX_MS);
    }

    /** Holds for leaseMs from now (a renewal moves the end), or releases with 0; true when held() changed. */
    public boolean set(long now, long leaseMs) {
        boolean was = held(now);
        until = leaseMs > 0 ? now + Math.min(leaseMs, MAX_MS) : 0;
        return was != held(now);
    }

    public boolean held(long now) {
        return until != 0 && now < until;
    }

    /** ms until the hold ends by itself (0 = not held). */
    public long remaining(long now) {
        return held(now) ? until - now : 0;
    }
}
