// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * Is the vendor's human detection armed (pure, host-tested)? nativeui running is not enough: every HumDet path of the
 * X50 libxgimi first waits in HumDet_Process::hdWaitForSystemBootComplete for getBootAnimState() == 2, 3000 x 100 ms,
 * and gives up for the boot after that ("Boot Wait Too Long!!", gsi-stock analysis B1). The wait starts in
 * the vendor service xgimi_middle, so detection is armed only when
 *  - 32 setBootAnimState(2) reached the service ({@link Handshake.Status#stoppedAt}) at most {@link #WINDOW_MS} after
 *    xgimi_middle started (ro.boottime.xgimi_middle; the vendor wait is at least 300 s from a later point, the 30 s
 *    margin covers the clocks),
 *  - xgimi_middle is the same process as then (init.svc_debug_pid.xgimi_middle unchanged: a restarted service lost
 *    the state and waits again for a signal nobody sends),
 *  - and the last real value read from 33 getBootAnimState is 2.
 * PENDING (the stock system is unprotected during the boot animation as well): D not delivered yet, not given up and
 * still inside the window; or D delivered and 33 has no real value at the moment (not read yet, or unreadable:
 * exception, binder failure, a negative value) while the read is retried ({@link Handshake#READ_TRIES} reads,
 * {@link Handshake#READ_RETRY_MS} apart), and either still inside the window or after a real value was read before
 * in this process. NOT_ARMED (fail closed): a real value other than 2, another xgimi_middle pid, D too late, the
 * window passed without a real value, the read budget spent, the handshake given up, no vendor start time.
 * The handshake alone is not enough: {@link #withDetector} also needs the detector hd_server2 itself (t7 lesson), and
 * {@link #withSwitch} the user's own eye-protection switch (stock "smart eye protection"), which this app only reads:
 * switched off it is {@link ArmState#OFF}, nothing to guard, as on stock.
 */
final class Armed {
    static final long WINDOW_MS = 270_000L;

    final ArmState kind;
    final String why;
    /** the reason group the cover card names (NONE unless NOT_ARMED) */
    final BlankCause cause;

    private Armed(ArmState kind, String why) {
        this(kind, why, BlankCause.NONE);
    }

    private Armed(ArmState kind, String why, BlankCause cause) {
        this.kind = kind;
        this.why = why;
        this.cause = kind == ArmState.NOT_ARMED ? cause : BlankCause.NONE;
    }

    /**
     * now = elapsedRealtime; vendorStart = ro.boottime.xgimi_middle in ns (CLOCK_BOOTTIME, the clock of
     * elapsedRealtime), "" when not set; pidNow = init.svc_debug_pid.xgimi_middle now.
     */
    static Armed of(long now, String vendorStart, String pidNow, Handshake.Status s) {
        int state = s.state;
        return of(now, vendorStart, pidNow, s.stoppedAt, s.pidAtStop, state, s.unreadable, s.seen, s.gaveUp);
    }

    /**
     * state = last real value of 33 (-1: none at the moment), unreadable = reads in a row without a real value,
     * seen = a real value was read before (Handshake.Status).
     */
    static Armed of(long now, String vendorStart, String pidNow, long stoppedAt, String pidAtStop, int state,
                    int unreadable, boolean seen, boolean gaveUp) {
        long start;
        try {
            start = Long.parseLong(vendorStart == null ? "" : vendorStart.trim()) / 1_000_000L;
        } catch (NumberFormatException e) {
            return new Armed(ArmState.NOT_ARMED, "no start time of xgimi_middle (" + vendorStart + ")", BlankCause.NO_ANSWER);
        }
        if (start <= 0) return new Armed(ArmState.NOT_ARMED, "no start time of xgimi_middle (" + vendorStart + ")", BlankCause.NO_ANSWER);
        long deadline = start + WINDOW_MS;
        if (stoppedAt < 0) {
            if (gaveUp) return new Armed(ArmState.NOT_ARMED, "the boot signal could not be delivered", BlankCause.NO_ANSWER);
            if (now <= deadline) return new Armed(ArmState.PENDING, "boot signal not sent yet");
            return new Armed(ArmState.NOT_ARMED, "no boot signal " + WINDOW_MS / 1000 + " s after the vendor start", BlankCause.LATE);
        }
        if (stoppedAt > deadline) {
            return new Armed(ArmState.NOT_ARMED, "boot signal " + (stoppedAt - start) / 1000 + " s after the vendor start", BlankCause.LATE);
        }
        String p = pidNow == null ? "" : pidNow.trim();
        if (p.isEmpty() || !p.equals(pidAtStop == null ? "" : pidAtStop.trim())) {
            return new Armed(ArmState.NOT_ARMED, "xgimi_middle pid " + pidAtStop + " -> " + pidNow, BlankCause.RESTARTED);
        }
        if (state < 0) {
            if (unreadable >= Handshake.READ_TRIES) {
                return new Armed(ArmState.NOT_ARMED, "33 getBootAnimState unreadable " + unreadable + " times in a row", BlankCause.NO_ANSWER);
            }
            if (!seen && now > deadline) {
                return new Armed(ArmState.NOT_ARMED, "33 getBootAnimState not read " + WINDOW_MS / 1000
                        + " s after the vendor start", BlankCause.NO_ANSWER);
            }
            if (unreadable <= 0) return new Armed(ArmState.PENDING, "boot signal delivered, 33 getBootAnimState not read yet");
            return new Armed(ArmState.PENDING, "33 getBootAnimState unreadable (" + unreadable + "/" + Handshake.READ_TRIES
                    + "), reading again");
        }
        if (state != Handshake.BOOT_ANIM_STOPPED) {
            return new Armed(ArmState.NOT_ARMED, "33 getBootAnimState -> " + state, BlankCause.NOT_CONFIRMED);
        }
        return new Armed(ArmState.ARMED, "boot signal " + (stoppedAt - start) / 1000 + " s after the vendor start, 33 -> 2");
    }

    /**
     * The handshake result h (from {@link #of}) together with the detector itself ({@link Detector}): ARMED only when
     * the handshake is ARMED AND hd_server2 runs with the same pid for at least {@link Detector#STABLE_MS}. NOT_ARMED
     * (fail closed) when hd_server2 never started {@link Detector#START_MS} after xgimi_middle, or is not running
     * steadily once the {@link #WINDOW_MS} window has passed (also later: a detector that died or restarted blanks
     * until it runs steadily again, then the Guard restores; the cause tells one restart, DETECTOR_RESTARTED, from a
     * loop or a detector that does not come back, DETECTOR_UNSTEADY: Detector.Track#notSteady). PENDING inside those
     * windows. A model without a
     * detector service (det.inVendor(), the RS30) has nothing more to prove: h as it is, the reason noted when ARMED.
     */
    static Armed withDetector(Armed h, long now, String vendorStart, Detector.Track det) {
        return withDetector(h, now, vendorStart, -1L, det);
    }

    /**
     * {@link #withDetector(Armed, long, String, Detector.Track)} for a switch turned on after the boot: onAt =
     * elapsedRealtime when 62 was seen going from off to on ({@link StockSwitch.Edge}, -1 none). The vendor starts
     * hd_server2 only then (with the switch off it never does), so the detector gets its {@link Detector#START_MS} to
     * start and {@link Detector#STABLE_MS} to run steadily from that moment: PENDING meanwhile, the picture stays on
     * as on stock. Not started or not steady after that = NOT_ARMED (fail closed).
     */
    static Armed withDetector(Armed h, long now, String vendorStart, long onAt, Detector.Track det) {
        if (h.notArmed()) return h;
        if (det != null && det.inVendor()) return h.armed() ? new Armed(ArmState.ARMED, h.why + ", " + Detector.IN_VENDOR) : h;
        String svc = det == null ? Detector.SERVICE : det.service;
        long start;
        try {
            start = Long.parseLong(vendorStart == null ? "" : vendorStart.trim()) / 1_000_000L;
        } catch (NumberFormatException e) {
            return new Armed(ArmState.NOT_ARMED, "no start time of xgimi_middle (" + vendorStart + ")", BlankCause.NO_ANSWER);
        }
        if (start <= 0) return new Armed(ArmState.NOT_ARMED, "no start time of xgimi_middle (" + vendorStart + ")", BlankCause.NO_ANSWER);
        boolean switchedOn = onAt > start;
        long from = switchedOn ? onAt : start;
        if (det == null || !det.started) {
            if (now <= from + Detector.START_MS) return new Armed(ArmState.PENDING, "human detection server " + svc + " not started yet");
            return new Armed(ArmState.NOT_ARMED, "human detection server " + svc + " never started (" + Detector.START_MS / 1000
                    + (switchedOn ? " s after the switch was turned on)" : " s after the vendor start)"), BlankCause.DETECTOR_MISSING);
        }
        long stable = det.stableFor(now);
        if (stable < Detector.STABLE_MS) {
            String w = stable < 0 ? svc + " not running" : svc + " pid " + det.pid + " up for " + stable / 1000 + " s only";
            if (now <= start + WINDOW_MS || now <= from + Detector.START_MS + Detector.STABLE_MS) return new Armed(ArmState.PENDING, w);
            BlankCause c = det.notSteady(now, from);
            int stops = det.stopsSince(Math.max(from, now - Detector.REPEAT_WINDOW_MS));
            return new Armed(ArmState.NOT_ARMED, "human detection server not running steadily: " + w + ", " + stops
                    + " stop(s) in " + Detector.REPEAT_WINDOW_MS / 60_000 + " min"
                    + (c == BlankCause.DETECTOR_RESTARTED ? " (restarting, back once it runs steadily)" : ""), c);
        }
        if (!h.armed()) return h;
        return new Armed(ArmState.ARMED, h.why + ", " + svc + " pid " + det.pid + " up " + stable / 1000 + " s");
    }

    /**
     * The user's eye-protection switch on top of h (from {@link #withDetector}). The stock toggle "smart eye protection"
     * (newsettings MoreRepository.setHumandetect) writes 61 setHumanDetectOnOff, which the vendor keeps in its Env
     * store (key HumanDetect_OnOff, xgimicri partition, shared by every system on the unit), and the property
     * persist.sys.humandetect.enable in the /data of the system that wrote it. Only the vendor store decides here:
     * sw = the value of 62 getHumanDetectOnOff (1 on, 0 off, -1 not read yet), unreadable = reads in a row without a
     * value. The property (prop, "" when not set) is NO input of the decision: every system keeps its own copy in its
     * own /data, so it can be stale (t13 live: protection switched on again in the stock system, then the same DSU
     * trial booted with its own persist.sys.humandetect.enable=false from an earlier menu write while 62 read on and
     * hd_server2 ran, and the old rule kept the picture covered for good). LumenProjector makes the property follow 62
     * at boot; here a property that disagrees with an armed 62 only goes into the log line.
     * {@link ArmState#OFF} (whatever h says) when 62 reads off: the user turned protection off after the stock warning,
     * the vendor runs no detection, and stock keeps the picture on (newsettings MoreRepository.setHumanDetectOnOff:
     * "the brightness is no longer lowered when someone is in front of the lens"), so there is nothing to guard and
     * nothing is covered. Otherwise h when it is NOT_ARMED, h when 62 reads on, NOT_ARMED after
     * {@link Handshake#READ_TRIES} unreadable reads or once the {@link #WINDOW_MS} window passed without a value,
     * PENDING before.
     */
    static Armed withSwitch(Armed h, String prop, int sw, int unreadable, long now, String vendorStart) {
        if (sw == 0) return new Armed(ArmState.OFF, "eye protection switched off by the user (62 getHumanDetectOnOff -> false)");
        if (h.kind == ArmState.NOT_ARMED) return h;
        if (sw == 1) return stale(h, prop);
        if (Handshake.READ_TRIES <= unreadable) {
            return new Armed(ArmState.NOT_ARMED, "62 getHumanDetectOnOff unreadable " + unreadable + " times in a row", BlankCause.NO_ANSWER);
        }
        long start;
        try {
            start = Long.parseLong(vendorStart == null ? "" : vendorStart.trim()) / 1_000_000L;
        } catch (NumberFormatException e) {
            return new Armed(ArmState.NOT_ARMED, "no start time of xgimi_middle (" + vendorStart + ")", BlankCause.NO_ANSWER);
        }
        if (start <= 0 || now > start + WINDOW_MS) {
            return new Armed(ArmState.NOT_ARMED, "62 getHumanDetectOnOff not read " + WINDOW_MS / 1000 + " s after the vendor start",
                    BlankCause.NO_ANSWER);
        }
        return new Armed(ArmState.PENDING, "eye protection switch (62 getHumanDetectOnOff) not read yet");
    }

    /** h with a note when this system's property disagrees with 62 on (the kind never changes). */
    private static Armed stale(Armed h, String prop) {
        String p = prop == null ? "" : prop.trim();
        if (p.isEmpty() || "true".equals(p) || !h.armed()) return h;
        return new Armed(ArmState.ARMED, h.why + ", 62 on (" + StockSwitch.PROP + "=" + p + " in this system's /data ignored)");
    }

    boolean notArmed() {
        return kind == ArmState.NOT_ARMED;
    }

    boolean armed() {
        return kind == ArmState.ARMED;
    }

    /** the user switched eye protection off: nothing to guard (stock: no detection, the picture stays on) */
    boolean off() {
        return kind == ArmState.OFF;
    }

    @Override public boolean equals(Object o) {
        return o instanceof Armed && ((Armed) o).kind == kind && ((Armed) o).why.equals(why)
                && ((Armed) o).cause == cause;
    }

    @Override public int hashCode() {
        return kind.hashCode() * 31 + why.hashCode();
    }

    @Override public String toString() {
        return kind + " (" + why + ")";
    }
}
