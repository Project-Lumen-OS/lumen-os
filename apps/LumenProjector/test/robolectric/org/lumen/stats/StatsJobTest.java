// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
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
}
