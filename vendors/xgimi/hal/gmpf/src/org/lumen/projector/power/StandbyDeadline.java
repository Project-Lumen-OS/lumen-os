// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Ui;

/**
 * When a dark projector powers itself off: with the kill switch allow_str=0 at the end of the standby window (v6.5), and after a power-off
 * that failed again and again. {@link PowerMarks} keep the time over a restart of the app in the same boot. Main thread.
 */
final class StandbyDeadline {
    private static final String TAG = StandbyController.TAG;
    /** The lamp-off is still running when the time is up: asked again so much later. */
    private static final long LAMP_WAIT_MS = 5_000;

    /** Uptime, -1 = none. */
    private static long sAt = -1;
    private static String sWhy = "";

    private static final Runnable sRun = StandbyDeadline::over;

    private StandbyDeadline() {}

    static boolean armed() { return sAt >= 0; }

    /** minutes: 0 = now, PowerPolicy.QUICK_WAKE_ALWAYS = never. keepEarlier: a deadline that is armed already stays when it is earlier. */
    static void arm(int minutes, String why, boolean keepEarlier) {
        if (minutes == PowerPolicy.QUICK_WAKE_ALWAYS) {
            Log.i(TAG, "deadline: never (" + why + "); wakelock held until the projector is used again");
            if (!keepEarlier) cancel();
            mark(keepEarlier && armed() ? wallOf(sAt) : -1, why);
            return;
        }
        long at = SystemClock.uptimeMillis() + Math.max(0, minutes) * 60_000L;
        if (keepEarlier && armed() && sAt <= at) {
            Log.i(TAG, "deadline kept (" + sWhy + ", in " + (sAt - SystemClock.uptimeMillis()) / 1000 + " s); not re-armed for " + why);
            mark(wallOf(sAt), why);
            return;
        }
        set(at, why);
    }

    /** One of this boot from before a restart of the app (wall clock). */
    static void restore(long wall, String why) {
        set(SystemClock.uptimeMillis() + Math.max(0, wall - System.currentTimeMillis()), why);
    }

    static void in(long ms, String why) { set(SystemClock.uptimeMillis() + ms, why); }

    private static void set(long at, String why) {
        Ui.main().removeCallbacks(sRun);
        sAt = at;
        sWhy = why;
        long in = Math.max(0, at - SystemClock.uptimeMillis());
        Log.i(TAG, "deadline in " + in / 1000 + " s (" + why + "): power off (allow_str=0)");
        Ui.main().postAtTime(sRun, at);
        mark(wallOf(at), why);
    }

    static void cancel() {
        if (armed()) Log.i(TAG, "deadline canceled (" + sWhy + ")");
        Ui.main().removeCallbacks(sRun);
        sAt = -1;
    }

    private static void mark(long wall, String why) {
        PowerMarks.state(StandbyState.entered() ? PowerMarks.STANDBY : PowerMarks.SLEEP, wall, why);
    }

    private static long wallOf(long uptime) { return System.currentTimeMillis() + (uptime - SystemClock.uptimeMillis()); }

    private static void over() {
        sAt = -1;
        if (StrGate.allowStr()) {
            // the kill switch was lifted while a v6.5 window ran: STR instead of the power-off
            Log.i(TAG, "deadline (" + sWhy + "): allow_str is on again, STR gate instead of a power-off");
            SleepEntry.onGateChanged(null, "deadline");
            return;
        }
        boolean dark = StandbyState.entered() || !StandbyController.interactive();
        if (!dark) {
            Log.i(TAG, "deadline (" + sWhy + ") while in use: ignored");
        } else if (LampControl.isOffPending()) {
            // never power off before the lamp-off result; the give-up timer handles a stuck lamp-off
            in(LAMP_WAIT_MS, sWhy);
        } else {
            PowerOff.now("standby window over (" + sWhy + ", allow_str=0)");
        }
    }
}
