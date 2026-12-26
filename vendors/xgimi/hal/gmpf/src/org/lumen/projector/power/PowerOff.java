// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.os.PowerManager;
import android.util.Log;

import org.lumen.projector.Ui;

/**
 * The real power-off of a projector that is dark (ShutdownThread, reason userrequested -> lumen_poweroff.sh stops the PM watchdog), and what
 * happens when it does not come: asked again {@value #RETRY_MS} ms later, {@value #FAST_TRIES} times, then every {@value #LATE_RETRY_MS} ms
 * while the projector stays dark (never "give up" and leave the display chain and the screen wakelock on until a key press). Main thread,
 * but for what says otherwise.
 */
final class PowerOff {
    private static final String TAG = StandbyController.TAG;

    private static final long RETRY_MS = 30_000;
    private static final int FAST_TRIES = 3;
    static final long LATE_RETRY_MS = 10 * 60_000L;
    /** A shutdown requested without an error that has not happened after this long counts as failed. */
    private static final long STUCK_MS = 120_000;

    private static PowerManager sPm;
    /** One is under way (a sleep sends the vendor no STR prepare then, as stock only prepares a sleep). */
    private static boolean sGoing;
    private static int sTries;
    /**
     * The one in flight is that of a dark boot ({@link BootDark}): retried although the standby could not be entered, until any user
     * activity (a global key, a wake) is seen.
     */
    private static boolean sBootDark;

    private static final Runnable sBootDarkRetry = () -> {
        if (sBootDark && !StandbyState.entered()) now("boot-dark power-off (late retry)");
    };

    private PowerOff() {}

    static void install(PowerManager pm) { sPm = pm; }

    static boolean going() { return sGoing; }

    /** A standby begins. */
    static void begin() {
        sGoing = false;
        sTries = 0;
    }

    /** The display is on, or the standby ended. */
    static void woke() { sTries = 0; }

    static void bootDark(boolean retryWithoutStandby) { sBootDark = retryWithoutStandby; }

    static void userActive() {
        if (sBootDark) Log.i(TAG, "user activity: boot-dark power-off retry dropped");
        sBootDark = false;
    }

    /** Any thread. */
    static void now(final String why) {
        if (!Ui.main().isCurrentThread()) {
            Ui.main().post(() -> now(why));
            return;
        }
        if (sGoing) return;
        sGoing = true;
        Log.w(TAG, "POWER OFF: " + why);
        StandbyDeadline.cancel();
        StandbyController.powerOffBegins();
        Ui.main().removeCallbacks(sBootDarkRetry);
        try { SleepTimer.stop(); } catch (Throwable t) { Log.w(TAG, "timer: " + t); }
        PowerMarks.worker().post(() -> {
            PowerMarks.offNow(why);                         // before the shutdown request
            final long at = StandbyState.shutdownAsked(STUCK_MS);
            try {
                // REBOOT permission (signature|privileged, platform signature); wait=false: returns
                // once ShutdownThread has the request
                sPm.shutdown(false, PowerManager.SHUTDOWN_USER_REQUESTED, false);
                Log.i(TAG, "shutdown requested");
                Ui.main().postDelayed(() -> {
                    if (StandbyState.isLastShutdown(at)) failed(why, "no shutdown " + STUCK_MS / 1000 + " s after the request");
                }, STUCK_MS);
            } catch (Throwable t) {
                StandbyState.shutdownFailed();
                Log.e(TAG, "shutdown failed", t);
                Ui.main().postDelayed(() -> failed(why, String.valueOf(t)), RETRY_MS);
            }
        });
    }

    /** It did not happen. Asked again while the projector is still dark and ours, or a dark boot has seen no user activity yet. */
    private static void failed(String why, String detail) {
        sGoing = false;
        StandbyState.shutdownFailed();
        boolean on = StandbyController.interactive(), ours = StandbyState.entered() || !on;
        Log.w(TAG, "power-off did not happen (" + detail + "): " + why);
        if (!ours && !sBootDark) {
            Log.w(TAG, "shutdown not retried: the projector is in use again");
            sTries = 0;
            PowerMarks.state(PowerMarks.ACTIVE, -1, "shutdown failed");
            return;
        }
        if (++sTries <= FAST_TRIES) {
            now(why.replaceAll(" \\((retry|late retry) [0-9]+\\)$", "") + " (retry " + sTries + ")");
            return;
        }
        Log.w(TAG, "shutdown failed " + sTries + " times: next try in " + LATE_RETRY_MS / 60_000 + " min while the projector stays dark");
        PowerMarks.state(StandbyState.entered() ? PowerMarks.STANDBY : on ? PowerMarks.ACTIVE : PowerMarks.SLEEP, -1, "shutdown failed");
        if (ours) {
            StandbyDeadline.in(LATE_RETRY_MS, "power-off retry after " + sTries + " failures");
        } else {                                            // boot-dark without standby: until a key
            Ui.main().removeCallbacks(sBootDarkRetry);
            Ui.main().postDelayed(sBootDarkRetry, LATE_RETRY_MS);
        }
    }
}
