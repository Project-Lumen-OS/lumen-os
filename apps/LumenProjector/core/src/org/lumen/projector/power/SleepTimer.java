// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.SleepTimerNotice;
import org.lumen.projector.panel.SleepTimerPage;
import org.lumen.projector.ui.BootMark;
import org.lumen.projector.ui.PanelHost;

/**
 * The sleep timer of every projector: the one owner of its end. The end, its minutes and the boot they belong to stand in
 * device protected prefs, so a restart of the app (a crash, an update of Lumen Core) goes on with the same end; one that
 * passed meanwhile ends now. The projector is awake while a timer runs, so the main thread's clock is enough: no alarm.
 * Whatever puts the projector to sleep drops it ({@link #onScreenOff}: SCREEN_OFF, the lamp-only standby).
 *
 * <p>What it says before the end and how the projector goes down is the family's {@link TimerStyle}. The choice is made on
 * lumen-menu's SleepTimerPage. Main thread.
 */
public final class SleepTimer {
    private static final String TAG = "LumenSleepTimer";
    /** The file and the keys of the MT9681 app before the timer was shared: an update takes over the timer that runs. */
    private static final String PREFS = "sleep_timer", AT = "at", MINUTES = "min", BOOT = "boot";
    /** The time of one's own, where the gmpf app always kept it. */
    private static final String CUSTOM_PREFS = "lumen_power", CUSTOM = "timer_custom_min";
    private static final int CUSTOM_DEFAULT = 45;
    private static final Object TOKEN = new Object();

    private static Context sApp;
    private static TimerStyle sStyle;
    /** The end (elapsedRealtime), 0 when no timer runs. */
    private static long sAt;
    private static int sMinutes;

    private SleepTimer() { }

    /** Process start (PowerActions.install): goes on with a timer of this boot. */
    static void install(Context c, TimerStyle style) {
        sApp = c.getApplicationContext();
        sStyle = style;
        SleepTimerPage.install(PAGE);
        sAt = 0;
        SharedPreferences p = prefs();
        long at = p.getLong(AT, 0), left = at - SystemClock.elapsedRealtime();
        int minutes = p.getInt(MINUTES, 0);
        if (at <= 0) return;
        String boot = p.getString(BOOT, null);
        // an app before this one wrote no boot: its timer counts only when this process started long after the boot
        boolean ours = boot != null ? !boot.isEmpty() && boot.equals(BootMark.bootId())
                : left > 0 && "1".equals(SystemProperties.get("sys.boot_completed", ""));
        if (!ours || left > minutes * 60_000L || !PowerActions.interactive(sApp)) {
            forget();
            return;
        }
        Log.i(TAG, "goes on after a restart of the app: " + left / 1000 + " s left of " + minutes + " min");
        sMinutes = minutes;
        until(at);
    }

    /** The way down runs (a fade that a key stops). */
    static boolean isEnding() { return sStyle != null && sStyle.end != null && sStyle.end.running(); }

    /** The power key while it runs: the sleep now. False when it does not run. */
    static boolean finishNow(String why) {
        if (!isEnding()) return false;
        sStyle.end.finish(why);
        return true;
    }

    /** Somebody is watching: the way down ends here and the timer is off. */
    static void keepWatching(String why) {
        if (isEnding() && sStyle.end.stop(why)) forget();
    }

    /** Turns the timer off without a word. */
    static void stop() {
        if (isEnding()) keepWatching(null);
        else if (sAt > 0) {
            Log.i(TAG, "off");
            forget();
        }
    }

    /** The display went off or the lamp-only standby began: a timer has nothing left to do. */
    static void onScreenOff() {
        if (sStyle == null) return;
        if (sStyle.end != null) sStyle.end.asleep();
        if (sAt > 0) forget();
    }

    private static void start(int minutes) {
        stop();
        sMinutes = Math.max(1, Math.min(SleepTimerPage.CUSTOM_MAX, minutes));
        until(SystemClock.elapsedRealtime() + sMinutes * 60_000L);
        Log.i(TAG, "on: " + sMinutes + " min");
    }

    /** The end is at {@code at}: stored, its notices and itself on the main thread's clock. */
    private static void until(long at) {
        sAt = at;
        prefs().edit().putLong(AT, at).putInt(MINUTES, sMinutes).putString(BOOT, BootMark.bootId()).apply();
        Ui.main().removeCallbacksAndMessages(TOKEN);
        long left = at - SystemClock.elapsedRealtime();
        for (TimerStyle.Notice n : sStyle.notices) {
            if (left > n.beforeMs) Ui.main().postDelayed(() -> notice(n), TOKEN, left - n.beforeMs);
        }
        Ui.main().postDelayed(SleepTimer::end, TOKEN, Math.max(0, left));
    }

    private static void forget() {
        sAt = 0;
        sMinutes = 0;
        Ui.main().removeCallbacksAndMessages(TOKEN);
        prefs().edit().putLong(AT, 0).putInt(MINUTES, 0).remove(BOOT).apply();
    }

    private static void notice(TimerStyle.Notice n) {
        if (!PowerActions.interactive(sApp)) return;
        PanelHost host = PowerActions.path().host(sApp);
        switch (n) {
            case ONE_MINUTE: SleepTimerNotice.oneMinute(sApp, host); return;
            case FIVE_MINUTES: SleepTimerNotice.fiveMinutes(sApp, host, SleepTimer::stopFromNotice); return;
            default: SleepTimerNotice.countdown(sApp, host, sAt, SleepTimer::stopFromNotice);
        }
    }

    /** OK on a notice (stock setTimePowerOff(0) and its toast). */
    private static void stopFromNotice() {
        if (sAt <= 0) return;
        stop();
        PowerActions.path().host(sApp).note(sApp.getString(R.string.lumen_sleep_timer_off));
    }

    /**
     * The time is up. The stored end stays while the way down runs, so a restart of the app in the middle begins it again;
     * the sleep, or a key, clears it.
     */
    private static void end() {
        if (!PowerActions.interactive(sApp)) {
            forget();
            return;
        }
        if (sStyle.end == null) {
            forget();
            PowerActions.sleep("sleep timer");
            return;
        }
        long wait = sStyle.end.begin(sApp);
        if (wait > 0) until(SystemClock.elapsedRealtime() + wait);
    }

    private static SharedPreferences prefs() {
        return sApp.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static final SleepTimerPage.Timer PAGE = new SleepTimerPage.Timer() {
        @Override public long leftMs() { return sAt <= 0 ? 0 : Math.max(0, sAt - SystemClock.elapsedRealtime()); }

        @Override public int chosen() { return leftMs() > 0 ? sMinutes : 0; }

        @Override public void start(int minutes) { SleepTimer.start(minutes); }

        @Override public void stop() { SleepTimer.stop(); }

        @Override public int custom() {
            return sApp.getSharedPreferences(CUSTOM_PREFS, Context.MODE_PRIVATE).getInt(CUSTOM, CUSTOM_DEFAULT);
        }

        @Override public void saveCustom(int minutes) {
            sApp.getSharedPreferences(CUSTOM_PREFS, Context.MODE_PRIVATE).edit().putInt(CUSTOM, minutes).apply();
        }

        @Override public int hint() { return sStyle.hint; }

        @Override public void show() { PowerKey.showTimer(sApp); }
    };
}
