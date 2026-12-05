// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * The user's eye-protection switch, read only (pure, host-tested). Stock X50: the settings toggle "smart eye protection"
 * (newsettings MoreRepository.setHumandetect: 61 setHumanDetectOnOff + persist.sys.humandetect.enable) is the only
 * writer; the vendor keeps the value in its Env store (key HumanDetect_OnOff, xgimicri partition), outside /data, so
 * it is the same in the stock system, a DSU trial and Lumen, and with it off the vendor never starts hd_server2.
 * This app reads it with 62 getHumanDetectOnOff (libxgimi: Database::getEnv("HumanDetect_OnOff")) and NEVER writes
 * it. Off is the user's choice, made in the menu after the stock warning: nothing is covered then, as on stock
 * (Armed.withSwitch, Guard). Turned on again, the vendor starts hd_server2 from that moment ({@link Edge}). The
 * property {@link #PROP} lives in the /data of each system and can be stale, so it decides nothing; a change of it
 * only means "read 62 now" ({@link #propChanged}).
 * Reads like 33 (Handshake): a failed read is read again {@link Handshake#READ_RETRY_MS} later, at most
 * {@link Handshake#READ_TRIES} in a row; then {@link Status#unreadable} tells Armed to fail closed. Between reads the
 * reader waits {@link #nextDelay}: {@link Handshake#RECHECK_MS} normally, {@link #FAST_MS} for {@link #FAST_FOR_MS}
 * after a poke (the property changed), so a switch flipped by the menu is seen within seconds.
 */
final class StockSwitch {
    static final String PROP = "persist.sys.humandetect.enable";

    /** written by the boot thread, read by the watch thread */
    static final class Status {
        /** 1 on, 0 off, -1 not known */
        volatile int value = -1;
        /** reads in a row without a value (reset by a real one) */
        volatile int unreadable;
    }

    /**
     * When the switch was last seen going from off to on (watch thread, pure): the vendor starts its detector only
     * then, so Armed.withDetector gives it its start time from that moment. A first value of on (no off seen before)
     * is no edge: the boot windows apply.
     */
    static final class Edge {
        private int last = -1;
        /** elapsedRealtime of the latest off to on change, -1 none */
        long onAt = -1;

        void observe(int value, long now) {
            if (value == 1 && last == 0) onAt = now;
            if (value == 0 || value == 1) last = value;
        }
    }

    /** 62 getHumanDetectOnOff; an exception = no answer */
    interface Reader { boolean on() throws Exception; }

    /** Android: SystemClock.sleep and Log; tests: a fake clock */
    interface Env {
        void sleep(long ms);
        void log(String msg);
    }

    /** read period right after a poke, and how long that lasts */
    static final long FAST_MS = 2_000L, FAST_FOR_MS = 30_000L;

    private StockSwitch() {}

    /** The wait before the next read of 62: fast until fastUntil (elapsedRealtime of the last poke + FAST_FOR_MS). */
    static long nextDelay(long now, long fastUntil) {
        return now < fastUntil ? FAST_MS : Handshake.RECHECK_MS;
    }

    /** A property value seen on this tick that differs from the last one seen (not the first look): read 62 now. */
    static boolean propChanged(String before, String now) {
        return before != null && !before.equals(now == null ? "" : now);
    }

    /** One read of 62 with the retries; the value before the counter on success, -1 before the counter on failure. */
    static void read(Reader r, Status st, Env env) {
        while (true) {
            try {
                boolean on = r.on();
                st.value = on ? 1 : 0;
                st.unreadable = 0;
                return;
            } catch (Throwable t) {
                st.value = -1;
                int n = st.unreadable + 1;
                st.unreadable = n;
                env.log("62 getHumanDetectOnOff failed (" + n + "/" + Handshake.READ_TRIES + "): " + t);
                if (n >= Handshake.READ_TRIES) return;
                env.sleep(Handshake.READ_RETRY_MS);
            }
        }
    }
}
