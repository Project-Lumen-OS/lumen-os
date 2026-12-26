// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.app.DreamManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.AppStore;

import java.util.ArrayList;

/**
 * The screensaver of a projector: every run of it from its start to its end, whichever it is. The app's process is always there and
 * hears Android's ACTION_DREAMING_STARTED and _STOPPED, so the screensavers of Lumen Home, which run in its process, get the row
 * "Screensaver light" as the app's own clock does. When it comes and what follows it is {@link IdleOwner}'s.
 *
 * <p>The light goes down once a run, {@value #DIM_DELAY_MS} ms after its start, when its window is up; {@link ClockDream} asks for the
 * same step itself, to come out of the black after it ({@link #dim}). Whoever ends the run first, the clock, Android or the display
 * going off, gives the light back ({@link ScreensaverLight}). Nothing is lowered while the screensaver is switched off: its black
 * stand-in {@link StandbyIdleDream} leads to the sleep.
 *
 * <p>Threads: main, but for what is stored: "lumen-lamp" ({@link #worker}).
 */
public final class Screensaver {
    static final String TAG = "LumenDream";
    /** The settings of the screensaver and what a family's light still owes, device protected. The name is stored on projectors. */
    private static final String PREFS = "lumen_lamp";
    private static final long DIM_DELAY_MS = 300;
    /** The clock does not wait longer for a slow vendor. */
    private static final long DIM_MAX_MS = 700;

    private static Context sApp;
    private static ScreensaverLight sLight;
    private static SafeHandler sWorker;

    /** Main thread writes, the thread of a vendor reads. */
    private static volatile boolean sRunning;
    /** Counts the runs: what comes late from the run before is ignored. */
    private static int sRun;
    /** This run's step down was asked for, and is over. */
    private static boolean sAsked, sLowered;
    private static final ArrayList<Runnable> WAITING = new ArrayList<>();
    private static final Runnable DIM = Screensaver::dimAny;

    private Screensaver() {}

    /** Process start, before any screensaver: {@code light} null = the light of this projector stays as it is. */
    public static synchronized void install(Context c, ScreensaverLight light) {
        if (sApp != null) return;
        sApp = c.getApplicationContext();
        sLight = light;
        worker().post(() -> DreamSettings.loadPrefs(sApp));
        listen(new IntentFilter(Intent.ACTION_DREAMING_STARTED), Intent.ACTION_DREAMING_STOPPED);
        // before the app hears of it and switches the lamp off: the light is given back while it still shines
        IntentFilter off = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        off.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        listen(off, null);
        AppStore.add(new ScreensaverRows(sApp, light != null));
        IdleOwner.install(sApp);
    }

    private static void listen(IntentFilter f, String more) {
        if (more != null) f.addAction(more);
        sApp.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                try {
                    heard(i.getAction());
                } catch (Throwable t) {
                    Log.w(TAG, i.getAction() + ": " + t);
                }
            }
        }, f, Context.RECEIVER_EXPORTED);
    }

    private static void heard(String action) {
        if (Intent.ACTION_DREAMING_STARTED.equals(action)) {
            started("system");
            Ui.main().removeCallbacks(DIM);
            Ui.main().postDelayed(DIM, DIM_DELAY_MS);
        } else {
            end(Intent.ACTION_SCREEN_OFF.equals(action) ? "display off" : "stopped");
        }
    }

    static synchronized SafeHandler worker() {
        if (sWorker == null) sWorker = SafeHandler.newThread("lumen-lamp");
        return sWorker;
    }

    static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Any thread: a screensaver runs, ours or any other. */
    public static boolean running() { return sRunning || ClockDream.isRunning(); }

    /** Main thread, from Android or from the clock itself: once a run. */
    static void started(String who) {
        if (sRunning) return;
        sRunning = true;
        sRun++;
        sAsked = false;
        sLowered = false;
        WAITING.clear();
        Log.i(TAG, "screensaver started (" + who + ")");
    }

    /** Main thread: the end of a run and the light of the user, at once. Safe to call at any time. */
    public static void end(String why) {
        Ui.main().removeCallbacks(DIM);
        if (sRunning) Log.i(TAG, "screensaver ended (" + why + ")");
        sRunning = false;
        sAsked = false;
        sLowered = false;
        WAITING.clear();
        if (sLight != null) sLight.giveBack();
    }

    /**
     * Main thread: the light of this run at the level of the row, once a run. {@code then} (may be null) runs on the main thread when
     * that is over, at once when it is already or when no screensaver runs.
     */
    static void dim(Runnable then) {
        int level = DreamSettings.lampLevel();
        if (!sRunning || sLowered || sLight == null || level == DreamSettings.LAMP_UNCHANGED) {
            if (then != null) then.run();
            return;
        }
        if (then != null) WAITING.add(then);
        if (sAsked) return;
        sAsked = true;
        final int run = sRun;
        Ui.main().postDelayed(() -> lowered(run), DIM_MAX_MS);
        sLight.lower(level, () -> lowered(run));
    }

    private static void lowered(int run) {
        if (run != sRun || !sRunning) return;
        sLowered = true;
        ArrayList<Runnable> now = new ArrayList<>(WAITING);
        WAITING.clear();
        for (Runnable r : now) r.run();
    }

    /** Any screensaver but the black stand-in, unless it is over already. */
    private static void dimAny() {
        if (!sRunning || sAsked) return;
        DreamManager dm = sApp.getSystemService(DreamManager.class);
        if (dm != null && !dm.isDreaming()) return;                     // its end is on the way
        if (IdleOwner.isIdle(active(sApp))) return;
        dim(null);
    }

    /** Settings.Secure screensaver_components. */
    static String active(Context c) { return Settings.Secure.getString(c.getContentResolver(), IdleOwner.SCREENSAVER_COMPONENTS); }

    /** The vendor's auto keystone and autofocus: they measure the picture and need the light. 336 is an autofocus without a test picture (AfTips). */
    public static boolean needsLight(int focusEvent) {
        return focusEvent >= 105 && focusEvent <= 118 || focusEvent == 120 || focusEvent >= 333 && focusEvent <= 336
                || focusEvent == 1003 || focusEvent == 1004;
    }

    /** Main thread, every focus event of the vendor: a screensaver ends for one that needs the light. */
    public static void onFocusEvent(int type) {
        if (!needsLight(type) || sApp == null || !running()) return;
        Log.i(TAG, "focus event " + type + " during the screensaver: it ends");
        Ui.wakeFromDream(sApp);
    }
}
