// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

/**
 * Is the remote lost? What happened since the projector woke up last (boot or screen on), and how long a "Not now" of the user counts
 * (plain Java, times of the elapsed clock in ms; the snooze is a time of the wall clock, because it outlives a boot).
 */
final class LostRemote {
    /** No remote connected this long after a wake. */
    static final long AFTER_MS = 60_000;
    private static final long[] SNOOZE_MS = {30 * 60_000L, 4 * 60 * 60_000L, 24 * 60 * 60_000L};
    static final int MAX_DISMISSALS = 3;
    /** Looks (5 s apart) at a remote whose link is up but no input device of it is seen. */
    static final int LINK_LOOKS = 6;
    static final long LINK_LOOK_MS = 5_000;

    /** Answers of {@link #look} that are no time to look again. */
    static final long LOST = 0, FINE = -1;

    private long wakeAt;
    private boolean back, settled;
    private int linkLooks;

    /** A new wake: a bonded remote has {@link #AFTER_MS} to connect. */
    void woke(long now) {
        wakeAt = now;
        back = settled = false;
        linkLooks = 0;
    }

    /** A remote was usable since the wake. */
    void back() { back = true; }

    /** Nobody is asked any more in this wake. */
    void settle() { settled = true; }

    /** A bond was removed: a new reason, also after a question in this wake (the snooze still applies). */
    void unbonded() { settled = false; }

    boolean settled() { return settled; }

    long sinceWake(long now) { return now - wakeAt; }

    /**
     * No remote is usable. LOST, FINE (it was used in this wake and sleeps now, or its link is up), or the time after which to look again.
     */
    long look(long now, boolean bonded, boolean linked) {
        if (linked) {                                       // link up, input device not (yet)
            if (++linkLooks <= LINK_LOOKS) return LINK_LOOK_MS;
            // the link has stayed up ~30 s without a recognised input device: the remote came back this wake (only its input device
            // is not recognised). Nobody is asked when it sleeps later, and nobody looks every 5 s without an end
            back = true;
            return FINE;
        }
        linkLooks = 0;
        if (!bonded) return LOST;
        if (back) return FINE;                              // used this wake, asleep now: normal
        return Math.max(LOST, wakeAt + AFTER_MS - now);
    }

    /** The user dismissed the question for the {@code n}th time since a remote was connected: quiet this long. */
    static long snoozeMs(int n) { return SNOOZE_MS[Math.min(n, SNOOZE_MS.length) - 1]; }

    /** The question stays away: dismissed too often, or a moment ago. */
    static boolean quiet(int dismissed, long snoozeUntil, long wallNow) { return dismissed >= MAX_DISMISSALS || wallNow < snoozeUntil; }
}
