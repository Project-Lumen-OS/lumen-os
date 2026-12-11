// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/**
 * The projector remotes' low battery report, which is not a key. With weak batteries a Bluetooth remote sends scancode 88
 * (HID keyboard F12) about 1 ms after almost every key release and now and then alone (TITAN Noir Max, 000d:3843,
 * getevent -lt: after 61 of 64 keys); the IR remote sends 81. Stock maps it RC_LOW_BATTERY / IR_LOW_BATTERY, and where its
 * layout has no line (3843) it is KEYCODE_UNKNOWN; the stock window manager consumes both before any window
 * (interceptKeyBeforeDispatch: 2109 logged only, keyCode 0 dropped; Z9X G0082, HB G0130 / G0148, X50 G0111, TITAN H0062,
 * RS30 G0155 services.jar). Lumen's framework hands an unmapped scancode to the window in front as KEYCODE_UNKNOWN, so
 * the manual focus overlay closed after every step ("any other key closes"). The Lumen layouts map the report to
 * KEYCODE_TV_DATA_SERVICE, a global key of the projector app on every family, and each KeyReceiver asks {@link #take}
 * before any other rule: the report stops no motor, aborts no fade, wakes no screensaver and is never a Remote
 * buttons key. A notice, where the app has one, at most once per {@value #NOTICE_EVERY_MS} ms (the remote repeats the
 * report after nearly every key). Plain Java, main thread.
 */
public final class LowBattery {
    /** Not the report: the key goes on to the receiver's other rules. */
    public static final int NOT_IT = 0;
    /** The report: dropped, nothing else happens. */
    public static final int DROP = 1;
    /** The report: dropped, and the remote battery notice may show now. */
    public static final int NOTICE = 2;
    /** At most one notice in this time. */
    public static final long NOTICE_EVERY_MS = 30 * 60_000L;

    private static long sLastNotice;
    private static boolean sNoticed;

    private LowBattery() {}

    /**
     * One global key event: {@code report} = its key code is KEYCODE_TV_DATA_SERVICE (the key the Lumen layouts give the
     * report), {@code up} = ACTION_UP, {@code nowMs} = a monotonic clock (uptime).
     */
    public static int take(boolean report, boolean up, long nowMs) {
        if (!report) return NOT_IT;
        if (!up) return DROP;
        if (sNoticed && nowMs - sLastNotice < NOTICE_EVERY_MS) return DROP;
        sNoticed = true;
        sLastNotice = nowMs;
        return NOTICE;
    }

    /** Tests: as after a fresh start. */
    static void reset() {
        sNoticed = false;
        sLastNotice = 0;
    }
}
