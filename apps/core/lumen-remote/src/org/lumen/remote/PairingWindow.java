// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

/**
 * When the radio looks for a remote, for which one, and how hard (plain Java, times of the elapsed clock in ms). The caller has seen that
 * Bluetooth and the screen are on and that nothing is being bonded.
 *
 *  - MANUAL: the user asked ("Pair remote" in the Projector settings), 120 s, regardless of the rules below. Broad match: a name containing
 *    "XGIMI" plus "RC"/"REMOTE", the HID service 0x1812 or the LE Limited flag. A new / second remote can be paired;
 *  - NEW: no XGIMI remote is bonded at all (also during the setup), or the reminder is on the screen. After the setup, each "budget"
 *    (started by boot, screen on, Bluetooth on, a bond removed or the user's 'Pair remote') scans LOW_LATENCY for its first 2 min, then
 *    BALANCED (25 % duty, a pairing remote is still found within ~4 s), and stops after 60 min (until the next budget start), so a
 *    projector used without an XGIMI remote does not keep the 2.4 GHz radio busy for hours;
 *  - RECOVER: an XGIMI remote is bonded but none is connected, and either the setup is not complete, or it is the boot window: 120 s
 *    starting 10 s after boot or after the screen turns on (the grace lets a sleeping remote reconnect first; a bonded remote that is
 *    merely asleep is normal, so outside these windows nothing scans for it). It never bonds anything new after the setup;
 *  - IDLE otherwise (an XGIMI remote is connected, or bonded and asleep after the boot window): no scan.
 *
 * Radio coexistence: in the automatic windows after the setup the scan is capped at LOW_POWER (10 % duty) while a Bluetooth audio device
 * (A2DP, LE audio, hearing aid) is connected. MANUAL, the setup and the reminder keep LOW_LATENCY.
 */
final class PairingWindow {
    static final int IDLE = 0, NEW = 1, RECOVER = 2, MANUAL = 3;
    private static final String[] NAMES = {"idle", "new", "recover", "manual"};

    /** The scan modes of Android (ScanSettings.SCAN_MODE_*). */
    static final int LOW_POWER = 0, BALANCED = 1, LOW_LATENCY = 2;

    static final long MANUAL_MS = 120_000;
    static final long BOOT_GRACE_MS = 10_000;              // let a bonded remote reconnect first
    static final long BOOT_WINDOW_MS = 120_000;
    static final long NEW_FAST_MS = 2 * 60_000;            // NEW budget after setup: LOW_LATENCY, then BALANCED
    static final long NEW_MAX_MS = 60 * 60_000;            // NEW budget after setup: then stop
    /** A bonded remote that is not connected is asked to connect again this often in a recover window. */
    static final long CONNECT_RETRY_MS = 10_000;
    private static final long TICK_MS = 30_000;            // re-check while a window is open

    /** An answer of {@link #automatic}: the window, or why there is none. */
    static final class Now {
        final int mode;
        /** Look again after this time at the latest; 0 = nothing changes by itself. */
        final long next;
        /** Why nothing is scanned for, null in a window. */
        final String idle;

        private Now(int mode, long next, String idle) {
            this.mode = mode;
            this.next = next;
            this.idle = idle;
        }
    }

    private long manualUntil, bootFrom, bootUntil;
    /** Start of the current NEW budget. */
    private long newSince;

    static String name(int mode) { return mode >= 0 && mode < NAMES.length ? NAMES[mode] : NAMES[IDLE]; }

    // ------------------------------------------------------------------ what opens and closes a window

    void openManual(long now) { manualUntil = now + MANUAL_MS; }

    void closeManual() { manualUntil = 0; }

    boolean manual(long now) { return now < manualUntil; }

    /** The user's window ended without a remote and was not closed yet. */
    boolean manualOver(long now) { return manualUntil != 0 && now >= manualUntil; }

    /** Boot or screen on: a bonded remote gets the grace, then it is looked for. */
    void openBoot(long now) {
        bootFrom = now + BOOT_GRACE_MS;
        bootUntil = bootFrom + BOOT_WINDOW_MS;
    }

    /** A remote connected: when it goes later it sleeps, and its bond is not lost. */
    void closeBoot() { bootFrom = bootUntil = 0; }

    void newBudget(long now) { newSince = now; }

    // ------------------------------------------------------------------ what is open now

    /** The user's window, open now. */
    Now manualNow(long now) { return new Now(MANUAL, Math.min(TICK_MS, manualUntil - now), null); }

    /** Without the user, while no remote is connected. {@code reminder}: the user reads right now that Back and Home are to be held. */
    Now automatic(long now, boolean reminder, boolean setupDone, boolean bonded) {
        if (reminder) return new Now(NEW, TICK_MS, null);          // strict match, a new or reset remote may be bonded, no budget
        if (!bonded) {
            if (!setupDone) return new Now(NEW, TICK_MS, null);
            long left = newSince + NEW_MAX_MS - now;
            return left > 0 ? new Now(NEW, Math.min(TICK_MS, left), null)
                    : new Now(IDLE, 0, "idle: no XGIMI remote found in " + NEW_MAX_MS / 60_000 + " min of scanning; next scan"
                            + " after screen on / Bluetooth on / 'Pair remote'");
        }
        if (!setupDone) return new Now(RECOVER, CONNECT_RETRY_MS, null);
        if (now < bootFrom) {
            return new Now(IDLE, bootFrom - now, "bonded remote not connected: recover window opens in " + (bootFrom - now) / 1000 + " s");
        }
        if (now < bootUntil) return new Now(RECOVER, Math.min(CONNECT_RETRY_MS, bootUntil - now), null);
        return new Now(IDLE, 0, "idle: XGIMI remote bonded, not connected (asleep); no window open");
    }

    /** The first two minutes of a budget: what is left of them, 0 later. */
    long fastLeft(long now) { return Math.max(0, newSince + NEW_FAST_MS - now); }

    /** How hard to scan in an automatic window after the setup. */
    int calmScan(int mode, long now, boolean audio) {
        if (audio) return LOW_POWER;
        return mode == NEW && fastLeft(now) == 0 ? BALANCED : LOW_LATENCY;
    }
}
