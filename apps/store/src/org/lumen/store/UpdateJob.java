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
 * Once a day on any network: the catalog again, then what it marks automatic (a required module missing, an update of
 * an installed module or preinstalled app), only while nothing plays; otherwise the job asks to run again later.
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
        worker = new Thread(() -> {
            boolean waited = Engine.get(this).runAutomatic(() -> Playback.active(this));
            jobFinished(params, waited);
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
