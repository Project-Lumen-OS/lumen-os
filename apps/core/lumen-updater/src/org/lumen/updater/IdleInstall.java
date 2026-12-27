// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.ActivityManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.util.Log;

import org.json.JSONException;

import java.util.List;

/**
 * Install automatically: a downloaded, verified update installs by itself only in the idle window.
 * Stock installs its downloaded update when the projector is switched off and holds its update notices while a film
 * plays; here a JobScheduler job runs only while Android counts the projector idle (the screen off or the screensaver
 * for a while: the idle window of background dexopt), and even then only when the launcher is the activity under the
 * screensaver and nothing plays (AutoMode.idleFree, a whitelist: never during a film, music, a game or an HDMI source).
 * The package's sha256 goes into the log and the notification and becomes the confirmed package of this install
 * (Newest.confirmed), so a newer build found at the install's last check waits for the next idle window. update_engine
 * writes the other half in the background and the new version starts at the next restart the user makes (no restart
 * by itself); an install in the recovery (a restart at once) never starts alone (AutoMode.installsAlone). The last
 * copy of such an install (InstallJob.finish, a full-screen notice for seconds) waits for the same window.
 */
final class IdleInstall {
    private IdleInstall() {}

    /** The idle job (CheckJob's ids are 7701..7707). */
    static final int JOB = 7708;
    /** The activity Android runs a screensaver in (its task stands over the one the user left). */
    static final String DREAM = "android.service.dreams.DreamActivity";

    private static volatile String sLastWait = "";

    /** Install automatically: wait for the next idle window (a pending job stays as it is). */
    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(JOB) != null) return;
        js.schedule(new JobInfo.Builder(JOB, new ComponentName(c, CheckJob.class))
                .setRequiresDeviceIdle(true)
                .setPersisted(true).build());
        Log.i(Ota.TAG, "auto install: waits for the idle window");
    }

    /** Another mode: no install by itself. */
    static void cancel(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js != null) js.cancel(JOB);
    }

    /** The idle job: true = done (or nothing to install), false = again at the next idle window. */
    static boolean run(Context c) {
        Store st = Store.get(c);
        if (!AutoMode.installsAlone(st.autoMode(), Ota.T.install.installsAfterRestart)) return true;
        UpdateState s = st.state();
        if (s == UpdateState.AVAILABLE || s == UpdateState.DOWNLOADING || s == UpdateState.PAUSED) return false;
        if (s != UpdateState.DOWNLOADED) return true;
        if (!free(c)) return false;
        UpdateManifest m;
        UpdateManifest.Pkg p;
        try {
            m = new UpdateManifest(st.manifestJson());
            p = UpdateManifest.Pkg.parse(st.packageJson());
        } catch (JSONException e) {
            return true;
        }
        Log.i(Ota.TAG, "auto install (Install automatically, idle window): Lumen OS " + m.version + " sha256 " + p.sha256);
        st.setConfirmedSha(p.sha256);
        st.setAutoSha(p.sha256);
        UpdateNotices.result(c, c.getString(R.string.n_auto_title, m.version),
                c.getString(R.string.avail_sha256, p.sha256));
        UpdateService.start(c, UpdateService.ACTION_INSTALL, false);
        return true;
    }

    /** The idle window is free now: the launcher in front (under the screensaver) and nothing playing. */
    static boolean free(Context c) {
        AudioManager am = c.getSystemService(AudioManager.class);
        boolean playing = am != null && am.isMusicActive();
        ComponentName home = home(c), front = front(c);
        String h = home == null ? null : home.flattenToString(), f = front == null ? null : front.flattenToString();
        boolean ok = AutoMode.idleFree(h, f, playing);
        String why = ok ? "" : "front " + f + ", playing " + playing;
        if (!why.equals(sLastWait)) {
            sLastWait = why;
            if (!ok) Log.i(Ota.TAG, "auto install waits: " + why);
        }
        return ok;
    }

    /** The default home activity (Lumen Home or another launcher; visible through the manifest's HOME query). */
    private static ComponentName home(Context c) {
        ResolveInfo ri = c.getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        if (ri == null || ri.activityInfo == null) return null;
        // an activity-alias runs as its target: that is the class the task list reports
        String cls = ri.activityInfo.targetActivity != null ? ri.activityInfo.targetActivity : ri.activityInfo.name;
        return new ComponentName(ri.activityInfo.packageName, cls);
    }

    /** The activity in front, the one under the screensaver while it shows (REAL_GET_TASKS: every app's task). */
    @SuppressWarnings("deprecation")
    static ComponentName front(Context c) {
        try {
            List<ActivityManager.RunningTaskInfo> t = c.getSystemService(ActivityManager.class).getRunningTasks(3);
            if (t == null) return null;
            for (ActivityManager.RunningTaskInfo i : t) {
                if (i.topActivity != null && !DREAM.equals(i.topActivity.getClassName())) return i.topActivity;
            }
            return null;
        } catch (Throwable e) {
            return null;
        }
    }
}
