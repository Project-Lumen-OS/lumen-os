// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;

import org.lumen.core.CoreHealth;

/**
 * The first thing that a Lumen Core from the Store does, before anything that can fail: it looks whether the watchdog of
 * the image (platform/image/lumen_core_watch.sh) takes it away, and restarts the projector then, so that the Core of the
 * image comes up. The images until 2026-12-19 do not restart by themselves. The Core of an image has nobody who takes it
 * away and does nothing here.
 *
 * <p>A Core that keeps crashing would be dead at that moment. So the start after the last one that the watchdog allows
 * stays quiet ({@link CoreHealth#quiet}): it runs nothing of the app, lives for some seconds and ends, which the watchdog
 * counts like a crash, until the verdict is there.
 */
public final class RollbackWatch {
    private static final String TAG = "LumenCoreWatch", REASON = "lumen-core-rollback";
    /** Settings.Global: the Core whose removal has restarted the projector. It outlives the data of the app. One restart each. */
    private static final String RESTARTED = "lumen_core_rollback_restart";
    private static final long QUIET_MS = 10_000, QUIET_STEP_MS = 100, STEP_MS = 500, WATCH_MS = 30 * 60_000;

    private RollbackWatch() {}

    /** Application.attachBaseContext: before the providers and onCreate. True when the app must not start anything in this process. */
    public static boolean first(Application app) {
        try {
            ApplicationInfo me = app.getApplicationInfo();
            if ((me.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) return false;
            if (!me.packageName.equals(Application.getProcessName())) return false;
            String line = CoreHealth.line(me.packageName, app.getPackageManager().getPackageInfo(me.packageName, 0).getLongVersionCode());
            if (line.isEmpty()) return false;
            int start = CoreHealth.starts(SystemProperties.get(CoreHealth.PROP_STARTS, ""), line) + 1;
            SystemProperties.set(CoreHealth.PROP_STARTS, line + " " + start);
            boolean quiet = CoreHealth.quiet(start, SystemProperties.get(CoreHealth.PROP_WATCH, ""), line);
            if (quiet) Log.e(TAG, "start " + start + " of " + line + " in this boot: waiting for the watchdog");
            Thread t = new Thread(() -> watch(app, line, quiet), "lumen-core-watch");
            t.setDaemon(true);
            t.start();
            return quiet;
        } catch (Throwable t) {
            Log.e(TAG, "first", t);
            return false;
        }
    }

    private static void watch(Application app, String line, boolean quiet) {
        try {
            long end = SystemClock.uptimeMillis() + (quiet ? QUIET_MS : WATCH_MS);
            while (SystemClock.uptimeMillis() < end) {
                String said = SystemProperties.get(CoreHealth.PROP_WATCH, "");
                if (CoreHealth.rolledBack(said, line)) {
                    restart(app, line);
                    return;
                }
                if (CoreHealth.judged(said, line)) {
                    if (quiet) break;
                    return;
                }
                Thread.sleep(quiet ? QUIET_STEP_MS : STEP_MS);
            }
        } catch (Throwable t) {
            Log.e(TAG, "watch", t);
        }
        if (quiet) Process.killProcess(Process.myPid());
    }

    private static void restart(Application app, String line) {
        try {
            if (line.equals(Settings.Global.getString(app.getContentResolver(), RESTARTED))) return;
            Settings.Global.putString(app.getContentResolver(), RESTARTED, line);
        } catch (Throwable t) {
            Log.e(TAG, "note of the restart", t);       // without the note there could be no end of restarts
            return;
        }
        Log.e(TAG, line + " was taken back: the projector restarts with the Core of its system");
        try {
            app.getSystemService(PowerManager.class).reboot(REASON);
        } catch (Throwable t) {
            Log.e(TAG, "reboot", t);
            SystemProperties.set("sys.powerctl", "reboot," + REASON);
        }
    }
}
