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
import org.lumen.privacy.OlderImage;
import org.lumen.privacy.StatisticsConsent;

/**
 * The first thing that a Lumen Core from the Store does, before anything that can fail: it looks whether the watchdog of
 * the image (platform/image/lumen_core_watch.sh) takes it away, and restarts the projector then, so that the Core of the
 * image comes up. The images until 2026-12-19 do not restart by themselves. The Core of an image has nobody who takes it
 * away and does nothing here.
 *
 * <p>A Core that keeps crashing would be dead at that moment. So the start after the last one that the watchdog allows
 * stays quiet ({@link CoreHealth#quiet}): Application.onCreate and the receivers of the boot do nothing in it, whatever
 * still fails on a thread of the app parks that thread, and it ends after some seconds, which the watchdog counts like a
 * crash, until the verdict is there. A fault in native code before that still ends it at once.
 */
public final class RollbackWatch {
    private static final String TAG = "LumenCoreWatch";
    /** "rescue" is a word that the Core of the older images knows: a restart that nobody asked for at the remote (BootReason). */
    private static final String REASON = "lumen-core-rescue";
    /** Settings.Global: the Core whose removal has restarted the projector. It outlives the data of the app. One restart each. */
    private static final String RESTARTED = "lumen_core_rollback_restart";
    private static final long QUIET_MS = 10_000, QUIET_STEP_MS = 100, STEP_MS = 500, WATCH_MS = 30 * 60_000;

    private static final String THREAD = "lumen-core-watch";
    /** A quiet process outlives its seconds while the update is being taken away: on a slow unit that takes longer. */
    private static final long CONDEMNED_MS = 120_000;

    private static volatile boolean sQuiet;

    private RollbackWatch() {}

    /** This process only waits for the watchdog. */
    public static boolean quiet() {
        return sQuiet;
    }

    /** Application.attachBaseContext: before the providers and onCreate. True when the app must not start anything in this process. */
    public static boolean first(Application app) {
        try {
            ApplicationInfo me = app.getApplicationInfo();
            if ((me.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) return false;
            if (!me.packageName.equals(Application.getProcessName())) return false;
            String line = CoreHealth.line(me.packageName, version(app, me));
            if (line.isEmpty()) return false;
            String said = SystemProperties.get(CoreHealth.PROP_WATCH, "");
            int start = CoreHealth.start(SystemProperties.get(CoreHealth.PROP_STARTS, ""), said, line);
            SystemProperties.set(CoreHealth.PROP_STARTS, line + " " + start);
            boolean quiet = CoreHealth.quiet(start, said, line, "1".equals(SystemProperties.get("sys.boot_completed", "")));
            if (quiet) {
                Log.e(TAG, "start " + start + " of " + line + " since the last verdict: waiting for the watchdog");
                sQuiet = true;
                Thread.setDefaultUncaughtExceptionHandler((thread, fault) -> park(thread));
            }
            Thread t = new Thread(() -> watch(app, line, quiet), THREAD);
            t.setDaemon(true);
            t.start();
            return quiet;
        } catch (Throwable t) {
            Log.e(TAG, "first", t);
            return false;
        }
    }

    /**
     * The version of the code that this process runs. The package manager may name another one already, when the update is
     * taken away while the process starts.
     */
    private static long version(Application app, ApplicationInfo me) throws Exception {
        try {
            return ApplicationInfo.class.getField("longVersionCode").getLong(me);
        } catch (ReflectiveOperationException e) {
            return app.getPackageManager().getPackageInfo(me.packageName, 0).getLongVersionCode();
        }
    }

    private static void watch(Application app, String line, boolean quiet) {
        boolean older = OlderImage.here(), refused = false, watched = false;
        try {
            long begin = SystemClock.uptimeMillis();
            while (true) {
                String said = SystemProperties.get(CoreHealth.PROP_WATCH, "");
                if (older) refused = refusal(app, refused);
                if (CoreHealth.rolledBack(said, line)) {
                    if (older) leave(app, refused);
                    restart(app, line);
                    return;
                }
                if (!CoreHealth.judged(said, line)) {
                    watched = true;
                } else if (quiet) {
                    break;
                } else if (watched) {
                    SystemProperties.set(CoreHealth.PROP_STARTS, line + " 0");      // the watchdog counts anew next time
                    return;
                }                                       // else a verdict from before: the watchdog may only be about to begin
                long lived = SystemClock.uptimeMillis() - begin;
                boolean condemned = quiet && CoreHealth.condemned(SystemProperties.get(CoreHealth.PROP_ROLLBACK, ""), line);
                if (lived > (condemned ? CONDEMNED_MS : quiet ? QUIET_MS : WATCH_MS)) break;
                Thread.sleep(quiet ? QUIET_STEP_MS : STEP_MS);
            }
        } catch (Throwable t) {
            Log.e(TAG, "watch", t);
        }
        if (quiet) Process.killProcess(Process.myPid());
    }

    /** The user's refusal as it stands now. At the start the storage may be locked, and he may refuse any time later. */
    private static boolean refusal(Application app, boolean before) {
        try {
            Boolean chosen = StatisticsConsent.chosen(app);
            boolean now = chosen != null ? !chosen : before || StatisticsConsent.refused(app);
            OlderImage.remind(now);
            return now;
        } catch (Throwable t) {
            return before;
        }
    }

    private static void leave(Application app, boolean refused) {
        try {
            StatisticsConsent.leave(app, refused);
        } catch (Throwable t) {
            Log.e(TAG, "refusal for the old Core", t);        // the restart matters more
        }
    }

    /** The fault is logged already (RuntimeInit). To end the process now would leave nobody alive at the verdict. */
    private static void park(Thread thread) {
        Log.e(TAG, "parked: " + thread.getName());
        if (THREAD.equals(thread.getName())) Process.killProcess(Process.myPid());       // nobody would wait for the verdict
        while (true) {
            try {
                Thread.sleep(Long.MAX_VALUE);
            } catch (InterruptedException ignored) {
                // stays
            }
        }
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
