// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.projector.R;
import org.lumen.ui.TvFocus;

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
 * buttons key. Main thread.
 */
public final class LowBattery {
    /** The remote repeats the report after nearly every key, the user hears of it at most once in this time. */
    static final long NOTICE_EVERY_MS = 30 * 60_000L;

    private static long sNoticeFrom;

    private LowBattery() {}

    /**
     * True when the global key {@code e} is the report: the receiver does nothing with it. "Remote battery low" shows with
     * the release, and waits for a later report while something is over the picture that nothing may cover.
     */
    public static boolean take(Context c, KeyEvent e) {
        if (e.getKeyCode() != KeyEvent.KEYCODE_TV_DATA_SERVICE) return false;
        long now = SystemClock.uptimeMillis();
        if (e.getAction() == KeyEvent.ACTION_UP && now >= sNoticeFrom && RemotePairing.mayShow(c)) {
            sNoticeFrom = now + NOTICE_EVERY_MS;
            Log.i("LumenRemote", "low battery report of the remote");
            TvFocus.toast(c, R.string.lumen_remote_battery_low, true);
        }
        return true;
    }
}
