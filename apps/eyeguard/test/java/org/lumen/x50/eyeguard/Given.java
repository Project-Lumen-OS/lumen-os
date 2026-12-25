// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/** What the tests of the rules begin with: a projector whose vendor program started 4 s after it, as process 453, and got its boot signal 20 s later. */
final class Given {
    static final String START = "4000000000", PID = "453";
    static final long VENDOR = 4_000, SIGNAL = 24_000, WINDOW_END = VENDOR + 270_000;
    /** {@code ro.boottime} of a detector that has started once. */
    static final String STARTED = "14000000000";

    static final NuiState DRAWER = drawer("ok", "running"), GONE = drawer("missing", ""), DIED = drawer("down", "stopped");
    static final NuiState CARD_MODEL = NuiState.of("", "", "ready", true);

    private Given() {}

    private static NuiState drawer(String nui, String service) { return NuiState.of(nui, service, "", true); }

    /** The boot signal reached the vendor at {@code signal} (-1: not yet) and the vendor says {@code state} (-1: nothing). */
    static Handshake.Status told(long signal, int state) {
        Handshake.Status s = new Handshake.Status();
        s.stoppedAt = signal;
        s.pidAtStop = signal < 0 ? "" : PID;
        s.state = state;
        s.seen = state >= 0;
        return s;
    }

    static Armed handshake(long now) { return Armed.of(now, START, PID, told(SIGNAL, 2)); }

    /** People are detected. */
    static Armed armed() { return handshake(60_000); }

    /** The projector still starts. */
    static Armed pending() { return Armed.of(20_000, START, PID, told(-1, -1)); }

    /** The user has switched eye protection off. */
    static Armed off() { return Armed.withSwitch(armed(), "", 0, 0, 60_000, START); }

    /** Nobody is detected, for this reason. */
    static Armed blind(BlankCause why) {
        switch (why) {
            case LATE: return Armed.of(WINDOW_END + 1, START, PID, told(-1, -1));
            case RESTARTED: return Armed.of(60_000, START, "999", told(SIGNAL, 2));
            case NOT_CONFIRMED: return Armed.of(60_000, START, PID, told(SIGNAL, 1));
            case DETECTOR_RESTARTED: return stopped(1);
            case DETECTOR_UNSTEADY: return stopped(3);
            default: throw new IllegalArgumentException(why.name());
        }
    }

    /** The detector ran well for minutes and has just stopped for the last of so many times. */
    private static Armed stopped(int times) {
        Detector.Track d = new Detector.Track("hd_server2");
        long now = 400_000;
        for (int i = 0; i < times; i++) {
            d.observe(now, "running", "81" + i, STARTED);
            now += Detector.STABLE_MS;
            d.observe(now, "running", "81" + i, STARTED);
            now += 1_000;
            d.observe(now, "restarting", "", STARTED);
        }
        return Armed.withDetector(handshake(now), now, START, -1, d);
    }
}
