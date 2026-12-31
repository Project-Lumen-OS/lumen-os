// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.Halt;

/**
 * Sleep, power off and restart of every projector: what the power key, the power menu, the sleep timer, Lumen Home's Sleep
 * tile and the battery notice do. One action at a time ({@link #isBusy}); the picture goes black first where the family
 * has a curtain; how the family sleeps is its {@link SleepPath}. Main thread, except the blocking shutdown and restart
 * calls, which run on "lumen-halt".
 */
public final class PowerActions {
    private static final String TAG = "LumenPower";
    /** An action whose end never came (a fade that another one replaced, a sleep that was refused) is over after this. */
    static final long SLEEP_BUSY_MS = 5_500, HALT_BUSY_MS = 60_000;
    /** A projector that is still awake this long after goToSleep gets its picture back. */
    static final long SLEEP_CHECK_MS = 2_000;

    private static Context sApp;
    private static SleepPath sPath;
    private static SafeHandler sWorker;
    private static boolean sBusy;
    /** The blocking shutdown or restart call is on its way: busy until the system is down. */
    private static volatile boolean sHaltInFlight;
    private static final Runnable TIMEOUT = PowerActions::timeout;

    private PowerActions() { }

    /** Process start, before anything else of the power module: how this family sleeps, then its sleep timer. */
    public static void install(Context c, SleepPath path) {
        sApp = c.getApplicationContext();
        sPath = path;
        SleepTimer.install(sApp, path.timer());
    }

    static SleepPath path() { return sPath; }

    public static boolean isBusy() { return sBusy; }

    /** The curtain of a wake or of a power action is over the picture. */
    public static boolean covered() { return sPath != null && sPath.covered(); }

    /** The action is over: the display went off or came on, the lamp-only standby began or ended, or the path refused. */
    static void finished() {
        sBusy = false;
        Ui.main().removeCallbacks(TIMEOUT);
    }

    private static void begin(long timeoutMs) {
        sBusy = true;
        Ui.main().removeCallbacks(TIMEOUT);
        Ui.main().postDelayed(TIMEOUT, timeoutMs);
    }

    private static void timeout() {
        if (!sBusy) return;
        if (sHaltInFlight) {
            Ui.main().postDelayed(TIMEOUT, HALT_BUSY_MS);
            return;
        }
        if (ScreenState.now(sApp).isOff()) return;                      // SCREEN_OFF ends it
        Log.w(TAG, "the power action did not end: free again");
        sBusy = false;
        if (!SleepTimer.isEnding()) sPath.lighten();
    }

    /** A projector that is about to turn itself off sleeps no more ({@link SleepRule#noMoreSleep}): the sleep is the power off, at once. */
    private static boolean endsInstead(String why) {
        String end = SleepRule.noMoreSleep();
        if (end == null) return false;
        powerOff(why + ", " + end);
        return true;
    }

    /** The sleep of the power key: the picture to black, then the family's sleep. */
    public static void sleep(String why) {
        if (sBusy || endsInstead(why)) return;
        begin(SLEEP_BUSY_MS);
        Log.i(TAG, "sleep (" + why + ")");
        if (!sPath.darken(sApp, false, () -> sPath.sleep(sApp, why))) sPath.sleep(sApp, why);
    }

    /** The picture is black already (the end of the sleep timer's fade), or a screensaver's: the family's sleep at once. */
    public static void sleepNow(String why) {
        if (sBusy || endsInstead(why)) return;
        begin(SLEEP_BUSY_MS);
        Log.i(TAG, "sleep (" + why + ")");
        sPath.sleep(sApp, why);
    }

    /** Android was told to sleep: {@code stillAwake} when it did not. */
    static void sleepSent(Runnable stillAwake) {
        Ui.main().postDelayed(() -> {
            if (!ScreenState.now(sApp).isOn()) return;                  // what follows lights the lamp again
            Log.w(TAG, "still awake " + SLEEP_CHECK_MS + " ms after goToSleep");
            sBusy = false;
            stillAwake.run();
        }, SLEEP_CHECK_MS);
    }

    /** Android's real power off (Halt), never the power key's sleep. */
    public static void powerOff(String why) { halt(false, why); }

    /** Android's restart (Halt). */
    public static void restart(String why) { halt(true, why); }

    private static void halt(boolean reboot, String why) {
        if (sBusy) return;
        begin(HALT_BUSY_MS);
        SleepTimer.stop();
        Runnable go = () -> worker().post(() -> haltNow(reboot, why));
        if (!sPath.darken(sApp, true, go)) go.run();
    }

    private static void haltNow(boolean reboot, String why) {
        sHaltInFlight = true;
        try {
            sPath.beforeHalt(reboot, why);
            if (reboot) Halt.restart(sApp, why);                        // both block until the system goes down
            else Halt.powerOff(sApp, why);
        } catch (Throwable t) {
            sHaltInFlight = false;
            Log.e(TAG, (reboot ? "restart" : "power off") + " failed", t);
            sPath.haltFailed();
            Ui.main().post(() -> {
                sBusy = false;
                sPath.lighten();
                sPath.host(sApp).toast(R.string.lumen_m_toast_failed);
            });
        }
    }

    private static synchronized SafeHandler worker() {
        if (sWorker == null) sWorker = SafeHandler.newThread("lumen-halt");
        return sWorker;
    }
}
