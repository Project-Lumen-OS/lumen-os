// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import org.lumen.hal.GmpfModel;

/**
 * The vendor's human-detection server itself (pure, host-tested). The boot handshake ({@link Armed#of}) only proves
 * that the vendor got its boot signal; it does not prove that the detector runs. On the X50 the person detection
 * behind the eye-follow mask is the vendor service hd_server2 (init.xgimi.gmpf.rc: class main, disabled, started by
 * the vendor; persist.vendor.xgimi.hd_server=2). Stock v1.2.64 and the t5 / t6 trials start it 9 to 11 s after
 * xgimi_middle (ro.boottime.hd_server2); init restarts it every 5 s while it exits early in the boot. In the t7 trial
 * it never started, and the old rule still said ARMED (gsi-stock analysis B1).
 *
 * <p>What an app can read without root: init.svc.hd_server2 (running / restarting / stopped), its pid
 * init.svc_debug_pid.hd_server2 and the time of its first start ro.boottime.hd_server2 (the X50 runs permissive, as
 * for init.svc.nativeui). The vendor's own HumDetect log lines and /data/vendor/xlab are not readable for an app, so
 * they are no part of the rule. A {@link Track} remembers since when the same pid has been running, and the newest
 * stops after its first steady run: they tell one vendor restart from a loop ({@link Track#notSteady}).
 *
 * <p>Which service it is comes from the model table ({@link #serviceOf}, org.lumen.hal.GmpfModel.detector). The RS30
 * has none: its detection runs inside xgimi_middle (multi-point ToF threads), so there the handshake's own
 * xgimi_middle pid check is the detector check. Requiring hd_server2 there covered the picture on every RS30 boot,
 * because the RS30 vendor never starts it (stock dump: switch on, no hd_server2).
 */
final class Detector {
    /** the same pid running at least this long: more than two of init's 5 s restart periods */
    static final long STABLE_MS = 12_000L;
    /** first start of hd_server2 after xgimi_middle: stock 9-10 s, trials 11 s; later = never started */
    static final long START_MS = 30_000L;
    static final String SERVICE = "hd_server2";
    /** the armed reason where the model has no detector service */
    static final String IN_VENDOR = "detection runs inside xgimi_middle (no detector service on this model)";
    /**
     * One stop of a detector that had run steadily is a single vendor restart: init starts it again within its 5 s
     * restart period and the cover lifts {@link #STABLE_MS} later (a user report: one hd_server2 exit after a 19 min
     * memory stall, picture back 12 s later). The card says the picture comes back by itself. This many stops within
     * {@link #REPEAT_WINDOW_MS} are a loop that does not end by itself: the card asks for a restart of the projector.
     */
    static final int REPEAT_STOPS = 3;
    static final long REPEAT_WINDOW_MS = 600_000L;
    /**
     * A stopped detector runs steadily again within this (the time a detector gets after the switch is turned on:
     * {@link #START_MS} to start, {@link #STABLE_MS} to settle); past it the card no longer promises the picture.
     */
    static final long BACK_MS = START_MS + STABLE_MS;

    private Detector() {}

    /**
     * The detector service of model m (GmpfModel.detector), "" when its detection runs inside xgimi_middle. An unknown
     * model or row gets {@link #SERVICE}: a detector is then required (fail closed).
     */
    static String serviceOf(GmpfModel m) {
        return m == null || m.detector == null ? SERVICE : m.detector;
    }

    /** What the props showed over time: the running pid and since when (elapsedRealtime) it runs unchanged. */
    static final class Track {
        /** the init service looked at, "" when the model has no detector service ({@link #inVendor}) */
        final String service;
        String pid = "";
        long since = -1;
        boolean started;
        /** a pid ran for {@link #STABLE_MS}: from then on every lost pid is a stop (early exits in the boot are not) */
        boolean steadySeen;
        /** elapsedRealtime of the newest stops, oldest first, at most {@link #REPEAT_STOPS} */
        private final long[] stops = new long[REPEAT_STOPS];
        private int nStops;

        Track() {
            this(SERVICE);
        }

        Track(String service) {
            this.service = service == null ? SERVICE : service.trim();
        }

        /** the model's detection runs inside xgimi_middle: nothing to observe, the handshake's pid check covers it */
        boolean inVendor() {
            return service.isEmpty();
        }

        /** one look at init.svc.hd_server2, init.svc_debug_pid.hd_server2 and ro.boottime.hd_server2 */
        void observe(long now, String svc, String pidNow, String bootTime) {
            String p = pidNow == null ? "" : pidNow.trim();
            boolean running = "running".equals(svc == null ? "" : svc.trim()) && p.matches("[1-9][0-9]*");
            if (steadySeen && since >= 0 && (!running || !p.equals(pid))) stop(now);
            if (!running) {
                pid = "";
                since = -1;
            } else if (since < 0 || !p.equals(pid)) {
                pid = p;
                since = now;
            }
            if (running && now - since >= STABLE_MS) steadySeen = true;
            if (running || positive(bootTime)) started = true;
        }

        long stableFor(long now) {
            return since < 0 ? -1 : now - since;
        }

        private void stop(long now) {
            if (nStops == stops.length) {
                System.arraycopy(stops, 1, stops, 0, stops.length - 1);
                nStops--;
            }
            stops[nStops++] = now;
        }

        /** stops seen at or after from (elapsedRealtime) */
        int stopsSince(long from) {
            int n = 0;
            for (int i = 0; i < nStops; i++) if (stops[i] >= from) n++;
            return n;
        }

        /**
         * Why a detector that does not run steadily now blanks, counting only stops at or after from (the vendor start,
         * or the switch turned on): {@link BlankCause#DETECTOR_RESTARTED} after a stop less than {@link #BACK_MS} ago
         * with fewer than {@link #REPEAT_STOPS} stops in {@link #REPEAT_WINDOW_MS} (init is bringing it back, the
         * picture returns by itself), else {@link BlankCause#DETECTOR_UNSTEADY} (a loop, or it does not come back).
         */
        BlankCause notSteady(long now, long from) {
            long last = nStops == 0 ? -1 : stops[nStops - 1];
            boolean back = last >= from && now - last <= BACK_MS;
            return back && stopsSince(Math.max(from, now - REPEAT_WINDOW_MS)) < REPEAT_STOPS
                    ? BlankCause.DETECTOR_RESTARTED : BlankCause.DETECTOR_UNSTEADY;
        }
    }

    static boolean positive(String ns) {
        try {
            return Long.parseLong(ns == null ? "" : ns.trim()) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
