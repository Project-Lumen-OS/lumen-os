// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import org.lumen.hal.GmpfModel;

/**
 * The vendor's human-detection server itself (pure, host-tested). The boot handshake ({@link Armed#of}) only proves
 * that the vendor got its boot signal; it does not prove that the detector runs. On the X50 the person detection
 * behind the eye-follow mask is the vendor service hd_server2 (init.xgimi.gmpf.rc: class main, disabled, started by
 * the vendor; persist.vendor.xgimi.hd_server=2). It starts 9 to 11 s after xgimi_middle (ro.boottime.hd_server2);
 * init restarts it every 5 s while it exits early in the boot. It can also never start.
 *
 * <p>What an app can read without root: init.svc.hd_server2 (running / restarting / stopped), its pid
 * init.svc_debug_pid.hd_server2 and the time of its first start ro.boottime.hd_server2 (the X50 runs permissive, as
 * for init.svc.nativeui). The vendor's own HumDetect log lines and /data/vendor/xlab are not readable for an app, so
 * they are no part of the rule. A {@link Track} remembers since when the same pid has been running, and since when the
 * detector has not run steadily: that tells one that is coming back from one that does not ({@link Track#notSteady}).
 *
 * <p>Which service it is comes from the model table ({@link #serviceOf}, org.lumen.hal.GmpfModel.detector). The RS30
 * has none: its detection runs inside xgimi_middle (multi-point ToF threads) and its vendor never starts hd_server2, so
 * there the handshake's own xgimi_middle pid check is the detector check.
 */
final class Detector {
    /** the same pid running at least this long: more than two of init's 5 s restart periods */
    static final long STABLE_MS = 12_000L;
    /** first start of hd_server2 after xgimi_middle: it takes 9 to 11 s; later = never started */
    static final long START_MS = 30_000L;
    static final String SERVICE = "hd_server2";
    /** the armed reason where the model has no detector service */
    static final String IN_VENDOR = "detection runs inside xgimi_middle (no detector service on this model)";
    /** What the log line tells of a detector that does not run steadily: how many of the newest stops, and of how long. They decide nothing. */
    static final int REPEAT_STOPS = 3;
    static final long REPEAT_WINDOW_MS = 600_000L;
    /**
     * A detector that stopped runs steadily again within this (the time it gets after the switch is turned on:
     * {@link #START_MS} to start, {@link #STABLE_MS} to settle): init starts it again within its 5 s restart period, and
     * the cover lifts {@link #STABLE_MS} later. The card says so long that the picture comes back by itself, however
     * often it has stopped, and asks for a restart of the projector after that.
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
        /**
         * elapsedRealtime since when it has not run steadily: the end of its last steady run, or the first look when it ran already then (this app
         * was started late). -1: neither, it has not run steadily since the boot. Never the last stop: in a fast loop that is always a moment ago.
         */
        private long unsteadySince = -1;
        /** there was a look before this one, and that one saw a steady run */
        private boolean looked, steady;
        /** elapsedRealtime of the newest stops, oldest first, at most {@link #REPEAT_STOPS} */
        private final long[] stops = new long[REPEAT_STOPS];
        private int nStops;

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
            boolean lost = since >= 0 && (!running || !p.equals(pid));
            if (steadySeen && lost) stop(now);
            if (steady && lost || !looked && running) unsteadySince = now;
            looked = true;
            if (!running) {
                pid = "";
                since = -1;
            } else if (since < 0 || !p.equals(pid)) {
                pid = p;
                since = now;
            }
            steady = running && now - since >= STABLE_MS;
            if (steady) steadySeen = true;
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
         * Why a detector that does not run steadily now blanks: {@link BlankCause#DETECTOR_RESTARTED} for {@link #BACK_MS}
         * after {@link #unsteadySince} (init is bringing it back, the picture returns by itself), then, and without such a
         * moment, {@link BlankCause#DETECTOR_UNSTEADY} (a loop, or it does not come back). Only the words of the card
         * depend on it.
         */
        BlankCause notSteady(long now) {
            return unsteadySince >= 0 && now - unsteadySince <= BACK_MS ? BlankCause.DETECTOR_RESTARTED : BlankCause.DETECTOR_UNSTEADY;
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
