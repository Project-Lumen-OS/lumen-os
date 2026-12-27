// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import java.util.function.BooleanSupplier;

/**
 * The stock X50 boot handshake with the vendor gmpf service, replayed in one thread (pure, host-tested with a fake
 * {@link Env}). Every vendor human-detection path and the keystone start-up
 * thread of the X50 libxgimi wait for setBootAnimState(2) (HumDet_Process::hdWaitForSystemBootComplete: 3000 x 100 ms,
 * then "Boot Wait Too Long" and the detector gives up). On the stock X50 system five places send it; under a GSI none
 * exists, so this class sends the same values in the same phases:
 *
 *   connect ISystemManager + IPowerManager (every 500 ms, at most 120 s), version 1 + X50 hash guard (Gmpf). An
 *   interface that the guard refuses ends the wait at once: detection is not armed, and the picture is covered
 *   A  32 setBootAnimState(1)   only while init.svc.bootanim is running and 33 does not read 2 yet
 *                               (stock: BootAnimation constructor, libbootanimation xgimiSetBootAnimState(true))
 *   B  36 setSystemUIState(1)   (stock: SystemUI FocusUIV2.start -> SystemUtils.systemUIServicesCompleted)
 *   C  2 goToBootCompleted(0)   (stock: XRMService.onCreate -> initXRMServices)
 *   wait until init.svc.bootanim is no longer running (200 ms poll, at most 180 s)
 *   D  32 setBootAnimState(2)   (stock: end of BootAnimation::threadLoop, xgimiSetBootAnimState(false))
 *   wait until the user is unlocked (500 ms poll, at most 300 s)
 *   E  2 goToBootCompleted(1)   (stock: XRMService.onUserUnlocked -> BootControlService bootCompletedCheck, which
 *                               polls init.svc.bootanim every 100 ms first)
 *   read back 33 getBootAnimState into {@link Status}, then again every {@link #RECHECK_MS}. A read that gives no
 *   real value (an exception, a binder failure, a negative value) is read again {@link #READ_RETRY_MS} later, up to
 *   {@link #READ_TRIES} reads in a row (about 12 s); {@link Armed} counts it as PENDING meanwhile and as NOT_ARMED once
 *   the budget is spent ({@link Status#unreadable}): in a busy boot (load ~40, binder transactions to dying processes)
 *   one such read alone must not cover the picture.
 * Nothing else is periodic: the stock system has no keep-alive towards gmpf.
 *
 * Once per boot: each phase (early = A..C, late = D..E) is stored with the kernel boot_id after delivery, so a restart
 * of the persistent process does not replay it; the late record keeps the time D was delivered and the vendor pid
 * then, which {@link Armed} needs. An unreadable boot_id sends anyway. A call that did not reach the service is
 * retried up to 5 times, 500 ms apart; a delivered call with a bad reply is never repeated.
 */
final class Handshake {
    static final int BOOT_ANIM_RUNNING = 1, BOOT_ANIM_STOPPED = 2;
    static final int SYSTEM_UI_READY = 1;
    static final int STAGE_EARLY = 0, STAGE_LATE = 1;
    static final long CONNECT_MAX_MS = 120_000L, CONNECT_POLL_MS = 500L;
    static final long BOOTANIM_MAX_MS = 180_000L, BOOTANIM_POLL_MS = 200L;
    static final long UNLOCK_MAX_MS = 300_000L, UNLOCK_POLL_MS = 500L;
    static final long RECHECK_MS = 60_000L;
    static final int READ_TRIES = 5;
    static final long READ_RETRY_MS = 3_000L;
    static final int MAX_TRIES = 5;
    static final long RETRY_MS = 500L;
    static final String K_EARLY = "boot_id_early", K_LATE = "boot_id_late";

    /** What the handshake knows; written by its thread, read by the watch thread. */
    static final class Status {
        /** elapsedRealtime when D (32 setBootAnimState(2)) reached the service, -1 before */
        volatile long stoppedAt = -1;
        /** init.svc_debug_pid.xgimi_middle when D was delivered */
        volatile String pidAtStop = "";
        /** last real value of 33 getBootAnimState (>= 0); -1 while none is known (not read yet, or unreadable now) */
        volatile int state = -1;
        /** reads of 33 in a row that gave no real value (reset by a real one); >= READ_TRIES = given up */
        volatile int unreadable;
        /** a real value of 33 was read at least once in this process */
        volatile boolean seen;
        /** the services are not the ones this app knows: another firmware is needed, no wait and no retry helps */
        volatile boolean refused;
        /** the services never came up, or D could not be delivered */
        volatile boolean gaveUp;
    }

    /** The world of the thread (Android: BootEnv; tests: a fake). Exceptions = the call did not reach the service. */
    interface Env {
        boolean connect();
        /** the services answered and are not the ones this app knows (version or hash guard): no wait changes that */
        boolean refused();
        boolean bootanimRunning();
        boolean userUnlocked();
        long now();
        void sleep(long ms);
        String bootId();
        String stored(String key);
        void store(String key, String value);
        String vendorPid();
        void log(String msg);
        int bootAnimState() throws Exception;
        void bootAnimRunning() throws Exception;
        void systemUiReady() throws Exception;
        boolean bootCompletedEarly() throws Exception;
        void bootAnimStopped() throws Exception;
        boolean bootCompletedLate() throws Exception;
    }

    /** Thrown by an Env call that reached the service but answered badly (never repeated). */
    static final class Refused extends Exception {
        Refused(String m) {
            super(m);
        }
    }

    private interface Step { String run() throws Exception; }

    private final Env env;
    private final Status st;

    Handshake(Env env, Status st) {
        this.env = env;
        this.st = st;
    }

    /** The phases A..E once; returns false when the services never came up. */
    boolean run() {
        if (!connect()) return false;
        String boot = env.bootId();
        early(boot);
        long waited = waitUntil(() -> !env.bootanimRunning(), BOOTANIM_MAX_MS, BOOTANIM_POLL_MS);
        env.log("boot animation " + (env.bootanimRunning() ? "still running" : "stopped") + " after " + waited + " ms");
        late(boot);
        readState();
        env.log("handshake done, 33 getBootAnimState -> " + st.state);
        return true;
    }

    private boolean connect() {
        long t0 = env.now();
        while (!env.connect()) {
            st.refused = env.refused();
            if (st.refused || env.now() - t0 > CONNECT_MAX_MS) {
                env.log(st.refused ? "gmpf services refused by the version/hash guard, giving up"
                        : "gmpf services not available after " + CONNECT_MAX_MS / 1000 + " s, giving up");
                st.gaveUp = true;
                return false;
            }
            env.sleep(CONNECT_POLL_MS);
        }
        return true;
    }

    /** A, B and C, once per boot */
    private void early(String boot) {
        if (boot != null && boot.equals(env.stored(K_EARLY))) {
            env.log("early phase already sent for this boot");
            return;
        }
        if (!env.bootanimRunning()) env.log("A skipped: boot animation not running");
        else if (read() != BOOT_ANIM_STOPPED) deliver("32 setBootAnimState(1)", () -> { env.bootAnimRunning(); return "ok"; });
        boolean b = deliver("36 setSystemUIState(1)", () -> { env.systemUiReady(); return "ok"; });
        boolean c = deliver("2 goToBootCompleted(0)", () -> String.valueOf(env.bootCompletedEarly()));
        if (b && c && boot != null) env.store(K_EARLY, boot);
    }

    /** D and E, once per boot: "boot id;when D was delivered;vendor pid then" */
    private void late(String boot) {
        String stored = env.stored(K_LATE);
        String[] record = stored == null ? new String[0] : stored.split(";", -1);
        if (boot != null && record.length == 3 && boot.equals(record[0])) {
            env.log("late phase already sent for this boot");
            stopped(number(record[1]), record[2]);
            return;
        }
        String pid = env.vendorPid();
        boolean d = deliver("32 setBootAnimState(2)", () -> { env.bootAnimStopped(); return "ok"; });
        if (d) stopped(env.now(), pid);
        else st.gaveUp = true;
        waitUntil(env::userUnlocked, UNLOCK_MAX_MS, UNLOCK_POLL_MS);
        env.log("user unlocked: " + env.userUnlocked());
        boolean e = deliver("2 goToBootCompleted(1)", () -> String.valueOf(env.bootCompletedLate()));
        if (d && e && boot != null) env.store(K_LATE, boot + ";" + st.stoppedAt + ";" + pid);
    }

    /** The pid before the time: the watch thread asks for it as soon as there is a time. */
    private void stopped(long at, String pid) {
        st.pidAtStop = pid;
        st.stoppedAt = at;
    }

    private static long number(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Returns how long it took. */
    private long waitUntil(BooleanSupplier is, long max, long poll) {
        long t0 = env.now();
        while (!is.getAsBoolean() && env.now() - t0 < max) env.sleep(poll);
        return env.now() - t0;
    }

    /** One periodic read of 33 (the watch's armed check reads {@link Status#state}). */
    void recheck() {
        readState();
    }

    /**
     * 33 until it gives a real value, at most until {@link Status#unreadable} reaches {@link #READ_TRIES} (counted
     * across calls: after the budget is spent each recheck reads once). Field order matters for the watch thread:
     * the value before the counters on success, -1 before the counter on failure.
     */
    private void readState() {
        while (true) {
            int v = read();
            if (v >= 0) {
                st.state = v;
                st.unreadable = 0;
                st.seen = true;
                return;
            }
            st.state = -1;
            int n = st.unreadable + 1;
            st.unreadable = n;
            if (n >= READ_TRIES) {
                env.log("33 getBootAnimState unreadable " + n + " times in a row");
                return;
            }
            env.log("33 getBootAnimState unreadable (" + n + "/" + READ_TRIES + "), reading again in "
                    + READ_RETRY_MS + " ms");
            env.sleep(READ_RETRY_MS);
        }
    }

    private boolean deliver(String what, Step s) {
        for (int i = 1; i <= MAX_TRIES; i++) {
            try {
                env.log(what + " -> " + s.run());
                return true;
            } catch (Refused e) {
                env.log(what + " delivered or refused, not repeated: " + e.getMessage());
                return true;
            } catch (Throwable t) {
                env.log(what + " failed (" + i + "/" + MAX_TRIES + "): " + t);
                if (i < MAX_TRIES) {
                    env.connect();
                    env.sleep(RETRY_MS);
                }
            }
        }
        return false;
    }

    private int read() {
        try {
            int v = env.bootAnimState();
            if (v < 0) env.log("33 getBootAnimState -> " + v + ": no real value");
            return v;
        } catch (Throwable t) {
            env.log("33 getBootAnimState failed: " + t);
            return -1;
        }
    }
}
