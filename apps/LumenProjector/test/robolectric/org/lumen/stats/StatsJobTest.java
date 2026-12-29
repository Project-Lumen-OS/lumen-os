// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.os.PersistableBundle;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** Who sends the statistics of a projector: its updater, or the projector app where there is none. Never both. */
@RunWith(RobolectricTestRunner.class)
public final class StatsJobTest {
    private static final String UPDATER = "org.lumen.updater";
    private final Application app = RuntimeEnvironment.getApplication();

    private List<Integer> jobs() {
        List<Integer> ids = new ArrayList<>();
        for (JobInfo j : app.getSystemService(JobScheduler.class).getAllPendingJobs()) ids.add(j.getId());
        return ids;
    }

    private void installUpdater() {
        PackageInfo p = new PackageInfo();
        p.packageName = UPDATER;
        shadowOf(app.getPackageManager()).installPackage(p);
    }

    @Test public void aProjectorWithoutAnUpdaterSendsAfterTheStartAndOnceADay() {
        StatsJob.schedule(app);
        assertThat(jobs()).containsExactly(StatsJob.JOB_BOOT, StatsJob.JOB_DAILY);
        // a deadline would run it without a network, and the start would not be told
        assertThat(app.getSystemService(JobScheduler.class).getPendingJob(StatsJob.JOB_BOOT).getMaxExecutionDelayMillis()).isEqualTo(0);
    }

    /** The daily job outlives a restart, so an update of a version that sent twice has to take it away. */
    @Test public void withAnUpdaterTheProjectorAppSendsNothing() {
        StatsJob.schedule(app);
        installUpdater();
        StatsJob.schedule(app);
        assertThat(jobs()).isEmpty();
    }

    @Test public void anUpdaterThatIsSwitchedOffSendsNothingEither() {
        installUpdater();
        app.getPackageManager().setApplicationEnabledSetting(UPDATER, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0);
        StatsJob.schedule(app);
        assertThat(jobs()).containsExactly(StatsJob.JOB_BOOT, StatsJob.JOB_DAILY);
    }

    /** Nobody may tell the end of the setup (a projector app without a bridge for it): the run after the start waits for it by itself. */
    @Test public void theRunAfterTheStartWaitsForTheEndOfTheSetup() {
        assertThat(ran(StatsJob.JOB_BOOT)).isTrue();
        for (String flag : new String[] {Settings.Secure.USER_SETUP_COMPLETE, Settings.Secure.TV_USER_SETUP_COMPLETE})
            Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        assertThat(ran(StatsJob.JOB_BOOT)).isFalse();
    }

    /** @return Android has to run it again */
    private static boolean ran(int id) {
        StatsJob job = Robolectric.buildService(StatsJob.class).create().get();
        if (!job.onStartJob(new JobParameters(null, null, id, new PersistableBundle(), null, null, 0, false, false, false, null, null, null))) return false;
        assertThat(shadowOf(job).getIsJobFinished()).isFalse();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(shadowOf(job).getIsJobFinished()).isTrue();
        return shadowOf(job).getIsRescheduleNeeded();
    }
}
