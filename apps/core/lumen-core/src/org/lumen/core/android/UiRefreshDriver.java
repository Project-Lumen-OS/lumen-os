// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.app.ActivityManager;
import android.app.ActivityTaskManager;
import android.app.TaskStackListener;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.lumen.core.UiRefresh;

/**
 * The stock UI refresh rate: the launcher, the store, the files, the setup and the TV settings run at 120 Hz on a model
 * whose stock UI does ({@link UiRefresh}), every other app keeps the Android default.
 *
 * The stock system server decides this per foreground package. Lumen's framework has no such rule, so the same rule is
 * applied from here with the framework's own user setting for the lowest refresh rate (Settings.System
 * min_refresh_rate, the one the display mode director turns into the vote "render rate at least X", above the default
 * vote of 60): raised to 120 while a Lumen screen is in front, given back to what it was when any other screen comes
 * up (a film, an app, a tool over a picture), so the player's own frame rate request and the vendor's own handling run
 * as before. Event driven: the task stack, the display and the vendor's timing property (no timer). Nothing is written
 * on a model without the stock flag, and a raise a dead process left behind is given back at the next start.
 */
public final class UiRefreshDriver {
    static final String TAG = "LumenUiRate";
    /** Settings.System.MIN_REFRESH_RATE (hidden constant). */
    static final String KEY = "min_refresh_rate";
    private static final String PREFS = "lumen_ui_rate", RAISED = "raised", BEFORE = "before";
    private static final long DEBOUNCE_MS = 150;
    /** Recent tasks looked at: the panel and tool tasks of the projector app and the eye cover can stack up in front. */
    private static final int TASKS = 6;
    private static final Runnable SYNC = UiRefreshDriver::sync;

    private static Context sApp;
    private static Handler sMain;
    private static String sFlagProp, sTimingProp;
    private static Set<String> sScreens, sTransparent;
    private static int sTiming = -1;

    private UiRefreshDriver() {}

    /**
     * The family app's onCreate, once. {@code flagProp}: the property that says the model's stock UI is a 120 Hz one;
     * {@code timingProp}: the vendor's real panel timing in Hz; {@code transparent}: the packages whose activities are
     * translucent screens over what the user is doing (the family app's menu, panels and tools, the eye cover): the
     * screen under them decides.
     */
    public static synchronized void install(Context app, String flagProp, String timingProp, String... transparent) {
        if (sApp != null) return;
        String flag = SystemProperties.get(flagProp, "");
        if (!UiRefresh.offered(flag)) {
            giveBack(app);        // a raise of an earlier run on a unit whose stock flag is gone
            Log.i(TAG, "off: this stock has no 120 Hz UI (" + flagProp + "='" + flag + "')");
            return;
        }
        sApp = app;
        sFlagProp = flagProp;
        sTimingProp = timingProp;
        sMain = new Handler(Looper.getMainLooper());
        sScreens = UiRefresh.screens();
        sTransparent = new HashSet<>();
        if (transparent != null) for (String p : transparent) if (p != null) sTransparent.add(p);
        sTiming = SystemProperties.getInt(timingProp, 0);
        try {
            ActivityTaskManager.getService().registerTaskStackListener(new TaskStackListener() {
                @Override public void onTaskStackChanged() { later(); }
            });
        } catch (Throwable t) {
            Log.e(TAG, "task stack listener", t);
        }
        try {
            app.getSystemService(DisplayManager.class).registerDisplayListener(new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int id) {}

                @Override public void onDisplayRemoved(int id) {}

                @Override public void onDisplayChanged(int id) { if (id == Display.DEFAULT_DISPLAY) later(); }
            }, sMain);
        } catch (Throwable t) {
            Log.e(TAG, "display listener", t);
        }
        try {
            SystemProperties.addChangeCallback(() -> {
                int now = SystemProperties.getInt(sTimingProp, 0);
                if (now != sTiming) { sTiming = now; later(); }
            });
        } catch (Throwable t) {
            Log.e(TAG, "timing callback", t);
        }
        Log.i(TAG, "on: " + sScreens + ", timing " + sTiming + " Hz");
        later();
    }

    /** The family app's onCreate instead of {@link #install}: no raise in this run, and an earlier one given back. */
    public static synchronized void off(Context app, String why) {
        giveBack(app);
        Log.i(TAG, "off: " + why);
    }

    private static void later() {
        sMain.removeCallbacks(SYNC);
        sMain.postDelayed(SYNC, DEBOUNCE_MS);
    }

    private static void sync() {
        Context c = sApp;
        if (c == null) return;
        try {
            Display d = c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            if (d == null) return;
            List<UiRefresh.Mode> modes = new ArrayList<>();
            for (Display.Mode m : d.getSupportedModes()) {
                modes.add(new UiRefresh.Mode(m.getModeId(), m.getPhysicalWidth(), m.getPhysicalHeight(), m.getRefreshRate()));
            }
            Display.Mode cur = d.getMode();
            int want = UiRefresh.request(SystemProperties.get(sFlagProp, ""), SystemProperties.getInt(sTimingProp, 0),
                    tops(c), sTransparent, sScreens, modes,
                    cur == null ? null : new UiRefresh.Mode(cur.getModeId(), cur.getPhysicalWidth(),
                            cur.getPhysicalHeight(), cur.getRefreshRate()));
            apply(c, want);
        } catch (Throwable t) {
            Log.w(TAG, "sync: " + t);
        }
    }

    /** The top activities of the recent tasks as "pkg/class", front first (REAL_GET_TASKS, as the eye cover check). */
    private static List<String> tops(Context c) {
        List<String> out = new ArrayList<>();
        List<ActivityManager.RunningTaskInfo> t = c.getSystemService(ActivityManager.class).getRunningTasks(TASKS);
        if (t != null) {
            for (ActivityManager.RunningTaskInfo i : t) {
                ComponentName a = i.topActivity;
                if (a != null) out.add(a.getPackageName() + "/" + a.getClassName());
            }
        }
        return out;
    }

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void apply(Context c, int want) {
        ContentResolver cr = c.getContentResolver();
        SharedPreferences p = prefs(c);
        boolean raised = p.getBoolean(RAISED, false);
        float now = Settings.System.getFloat(cr, KEY, 0f);
        if (want > 0) {
            if (raised && now == want) return;
            // the marker first: a process that dies between the two writes gives the raise back at its next start
            if (!raised) p.edit().putBoolean(RAISED, true).putFloat(BEFORE, UiRefresh.before(now)).commit();
            put(cr, want);
            Log.i(TAG, "UI at " + want + " Hz (min_refresh_rate " + now + " -> " + want + ")");
        } else {
            giveBack(c);
        }
    }

    /** Gives the value back that the last raise found, once. A raise without a note is the leftover of a Core that is gone. */
    private static void giveBack(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean(RAISED, false)) {
            float now = Settings.System.getFloat(c.getContentResolver(), KEY, 0f);
            if (UiRefresh.before(now) != now) put(c.getContentResolver(), UiRefresh.before(now));
            return;
        }
        float before = p.getFloat(BEFORE, 0f);
        if (!put(c.getContentResolver(), before)) return;     // the note stays, and the next change of the screen or the next start tries again
        p.edit().remove(RAISED).remove(BEFORE).commit();
        Log.i(TAG, "UI rate given back (min_refresh_rate " + before + ")");
    }

    /** True when the setting has taken {@code v}. */
    private static boolean put(ContentResolver cr, float v) {
        try {
            if (Settings.System.putFloat(cr, KEY, v)) return true;
            Log.e(TAG, "min_refresh_rate " + v + " not kept");
        } catch (SecurityException e) {
            Log.e(TAG, "min_refresh_rate write refused: " + e);
        }
        return false;
    }
}
