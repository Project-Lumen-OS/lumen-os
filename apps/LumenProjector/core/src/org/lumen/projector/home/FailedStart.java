// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.DropBoxManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.Ui;

import java.util.List;

/**
 * An app that crashes before its first window leaves an empty screen behind. Android 14 hands an activity to its process only when the app
 * object is up, so it does not count the activity to a process that died before, and nobody takes it away. Nothing has the focus then: the
 * next key finds no window, and Android stops the app that was in front before, the home screen as a rule. So this brings the home screen
 * back and says in one sentence what happened.
 *
 * <p>The system tells of every crash (DropBox). One of an app with a window needs nothing: Android itself shows what was under it, or starts the
 * app again. So two looks, one after the other, must find the same: the activity in front is that of a process that has just ended, and none
 * runs for it.
 */
public final class FailedStart {
    private static final String TAG = "LumenProjector";
    /** From the crash to the first look, and from there to the second one. A key that finds no window is given up after 5 s. */
    private static final long LOOK_MS = 1_500, AGAIN_MS = 2_500;
    /** An end that is older belongs to an earlier start of the app. */
    private static final long JUST_MS = 15_000;
    /** An app may have some more processes, which end too. */
    private static final int ENDS = 8;

    private FailedStart() {}

    public static void install(Context app) {
        HandlerThread t = new HandlerThread("lumen-failed-start");
        t.start();
        Handler h = new Handler(t.getLooper());
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String tag = i.getStringExtra(DropBoxManager.EXTRA_TAG);
                // each crash has its own looks: one app that crashes over and over in the background must not hide another
                if (tag != null && tag.endsWith("_crash")) h.postDelayed(() -> look(app, h), LOOK_MS);
            }
        }, new IntentFilter(DropBoxManager.ACTION_DROPBOX_ENTRY_ADDED), null, h, Context.RECEIVER_NOT_EXPORTED);
    }

    private static void look(Context app, Handler h) {
        String gone = gone(app);
        if (gone == null) return;
        h.postDelayed(() -> {
            if (!gone.equals(gone(app))) return;
            h.removeCallbacksAndMessages(null);
            Log.w(TAG, gone + " crashed before its first window: back to the home screen");
            app.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Ui.toast(app, R.string.toast_app_not_started);
        }, AGAIN_MS);
    }

    /** The process of the activity in front, when it has just ended and does not run; else null. */
    private static String gone(Context app) {
        try {
            if (!app.getSystemService(PowerManager.class).isInteractive()) return null;
            ActivityManager am = app.getSystemService(ActivityManager.class);
            PackageManager pm = app.getPackageManager();
            List<ActivityManager.RunningTaskInfo> front = am.getRunningTasks(1);
            ComponentName top = front == null || front.isEmpty() ? null : front.get(0).topActivity;
            // a home screen that crashes is started again by Android
            if (top == null || top.getPackageName().equals(home(pm))) return null;
            ActivityInfo a = pm.getActivityInfo(top, PackageManager.MATCH_DISABLED_COMPONENTS);
            List<ActivityManager.RunningAppProcessInfo> run = am.getRunningAppProcesses();
            if (run == null) return null;
            for (ActivityManager.RunningAppProcessInfo p : run) if (p.uid == a.applicationInfo.uid && a.processName.equals(p.processName)) return null;
            for (ApplicationExitInfo e : am.getHistoricalProcessExitReasons(top.getPackageName(), 0, ENDS)) {       // the newest first
                if (a.processName.equals(e.getProcessName())) return System.currentTimeMillis() - e.getTimestamp() < JUST_MS ? a.processName : null;
            }
            return null;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            Log.w(TAG, "the app in front: " + e);
            return null;
        }
    }

    private static String home(PackageManager pm) {
        ResolveInfo r = pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return r == null ? null : r.activityInfo.packageName;
    }
}
