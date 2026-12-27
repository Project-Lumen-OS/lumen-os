// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.cec.WakeRules;
import org.lumen.projector.Ui;

/**
 * Whether an HDMI device turned the projector on: then the user may only want to watch, and nobody asks for the remote. After an STR
 * sleep the vendor names what woke the chip (stock getWakeUpSource, {@link CecVendorWake}); out of a standby with Android awake it is
 * the device whose request was accepted. A key of the remote or the next dark ends it. The projector then stays on as after any other
 * wake, as every stock system does. Main thread.
 */
public final class HdmiWake {
    private static final String TAG = "LumenCec";
    /** Uptime of the last wake by an HDMI device, -1 = the projector was woken otherwise. */
    private static long sWokeAt = -1;
    private static long sKeyAt = -1;
    /** The last time the light went off. */
    private static long sDarkAt = -1;
    /** Time the chip had been suspended since the boot at the last SCREEN_OFF, -1 = none seen. */
    private static long sSuspendedAtOff = -1;

    private HdmiWake() {}

    public static boolean active() { return sWokeAt >= 0 && sKeyAt <= sWokeAt; }

    /** Any key of the remote. */
    public static void onUserKey() { sKeyAt = SystemClock.uptimeMillis(); }

    /** The light goes off, with or without a sleep of Android. */
    public static void onDark() {
        sWokeAt = -1;
        sDarkAt = SystemClock.uptimeMillis();
    }

    /** {@code who} turns the projector on, "" = a device without a name. */
    public static void by(String who) { by(who, SystemClock.uptimeMillis()); }

    private static void by(String who, long at) {
        sWokeAt = at;
        Log.i(TAG, "turned on by HDMI-CEC" + (who.isEmpty() ? "" : " from '" + who + "'"));
    }

    public static void onScreenOff() {
        onDark();
        sSuspendedAtOff = suspendedMs();
    }

    public static void onScreenOn() {
        boolean suspended = sSuspendedAtOff >= 0 && suspendedMs() - sSuspendedAtOff >= WakeRules.SUSPENDED_MIN_MS;
        CecVendorWake.again();
        if (!suspended) return;
        final long at = SystemClock.uptimeMillis();
        CecVendorWake.worker().post(() -> {
            if (WakeRules.wokeByHdmi(true, CecVendorWake.wakeSource())) Ui.main().post(() -> {
                if (sDarkAt <= at) by("", at);                      // the vendor may answer late: a dark of meanwhile has ended that wake
            });
        });
    }

    /** elapsedRealtime counts the time in STR, uptimeMillis does not. */
    private static long suspendedMs() { return SystemClock.elapsedRealtime() - SystemClock.uptimeMillis(); }
}
