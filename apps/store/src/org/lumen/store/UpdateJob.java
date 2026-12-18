// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

/**
 * Once a day on any network: the catalog again, so the Updates tab is current when the user opens the Store. It installs
 * nothing (2026-12-15: no update installs without the user's confirmation on its page, Engine.checkDaily).
 */
public final class UpdateJob extends JobService {
    static final int ID = 7201;
    private volatile Thread worker;

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(ID) != null) return;
        js.schedule(new JobInfo.Builder(ID, new ComponentName(c, UpdateJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(24 * 60 * 60 * 1000L, 4 * 60 * 60 * 1000L)
                .setPersisted(true).build());
        Log.i(Installer.TAG, "daily check scheduled");
    }

    @Override public boolean onStartJob(JobParameters params) {
        // "No contact with Lumen servers" (lumen-privacy NoContact): no daily check at all, the job stays scheduled
        if (org.lumen.privacy.NoContact.on(this)) return false;
        worker = new Thread(() -> {
            Engine.get(this).checkDaily();
            jobFinished(params, false);
        }, "store-daily");
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        Thread t = worker;
        if (t != null) t.interrupt();
        return true;
    }
}
