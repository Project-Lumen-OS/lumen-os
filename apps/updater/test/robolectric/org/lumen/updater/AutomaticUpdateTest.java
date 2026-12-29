// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.stats.Ping;
import org.robolectric.Robolectric;
import org.robolectric.shadows.ShadowJobService;
import org.robolectric.shadows.ShadowSystemProperties;

/**
 * What the updater does by itself in each of its modes: it looks for updates, tells, loads and installs no more than the
 * user has chosen, never while somebody watches or listens, and it never restarts the projector.
 */
public final class AutomaticUpdateTest extends OnAProjector {
    private static final int CHECK = 7701;
    private static final ComponentName HOME = new ComponentName("org.lumen.home", "org.lumen.home.HomeActivity");
    private static final ComponentName FILM = new ComponentName("org.lumen.play", "org.lumen.play.PlayerActivity");

    @Before
    public void aHomeScreen() throws Exception {
        shadowOf(p.app.getPackageManager()).addActivityIfNotPresent(HOME);
        IntentFilter home = new IntentFilter(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.addCategory(Intent.CATEGORY_DEFAULT);
        shadowOf(p.app.getPackageManager()).addIntentFilterForActivity(HOME, home);
        inFront(HOME);
        p.store().setFirmwareConsent(true);
    }

    private void inFront(ComponentName... tasks) {
        List<ActivityManager.RunningTaskInfo> all = new java.util.ArrayList<>();
        for (ComponentName t : tasks) {
            ActivityManager.RunningTaskInfo i = new ActivityManager.RunningTaskInfo();
            i.topActivity = t;
            all.add(i);
        }
        shadowOf(p.app.getSystemService(ActivityManager.class)).setTasks(all);
    }

    private JobScheduler jobs() { return p.app.getSystemService(JobScheduler.class); }

    /** Android runs the job {@code id}. @return Android has to run it again */
    private boolean run(int id) {
        CheckJob job = Robolectric.buildService(CheckJob.class).create().get();
        ShadowJobService ran = shadowOf(job);
        if (!job.onStartJob(new JobParameters(null, null, id, new PersistableBundle(), null, null, 0, false, false, false, null, null, null))) return false;
        p.until("the end of the job", ran::getIsJobFinished);
        return ran.getIsRescheduleNeeded();
    }

    private void inMode(int mode) { p.store().setAutoMode(mode); }

    private void loaded(String version) {
        p.release(version, null).publish();
        Checker.check(p.app);
        p.ask(UpdateService.ACTION_DOWNLOAD, false);
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
    }

    private String told(String what) {
        Notification n = shadowOf(p.app.getSystemService(NotificationManager.class)).getNotification(UpdateNotices.RESULT);
        return n == null ? "nothing" : n.extras.getCharSequence(what).toString();
    }

    @Test
    public void itLooksEverySixHours() {
        CheckJob.schedule(p.app);
        JobInfo check = jobs().getPendingJob(CHECK);
        assertThat(check.getIntervalMillis()).isEqualTo(6 * 3600 * 1000L);
        assertThat(check.isPersisted()).isTrue();
    }

    /** An updater from before looked once a day: its job is still there after the update of the app. */
    @Test
    public void anOlderJobIsReplaced() {
        jobs().schedule(new JobInfo.Builder(CHECK, new ComponentName(p.app, CheckJob.class)).setPeriodic(24 * 3600 * 1000L).build());
        CheckJob.schedule(p.app);
        assertThat(jobs().getPendingJob(CHECK).getIntervalMillis()).isEqualTo(6 * 3600 * 1000L);
    }

    @Test
    public void offAsksNobody() {
        p.release("1.0.11", null).publish();
        inMode(AutoMode.OFF);
        run(CHECK);
        assertThat(p.github.asked).isEmpty();
    }

    /** What a projector does whose user never chose. */
    /** Who wants no updates is still counted, once a day, as the switch of the statistics says. */
    @Test
    public void offStillSendsTheStatistics() {
        String server = Ping.URLS[0];
        Ping.URLS[0] = "https://127.0.0.1:1/ping";                     // a test is no projector: nothing gets out
        try {
            inMode(AutoMode.OFF);
            run(CHECK);
            assertWithMessage("the setup is not over").that(Store.get(p.app).statsTry()).isEqualTo(0);
            ShadowSystemProperties.override(StatisticsConsent.APPS_PROP, p.app.getPackageName());
            for (String flag : new String[] {Settings.Secure.USER_SETUP_COMPLETE, Settings.Secure.TV_USER_SETUP_COMPLETE})
                Settings.Secure.putInt(p.app.getContentResolver(), flag, 1);
            run(CHECK);
            assertThat(Store.get(p.app).statsTry()).isGreaterThan(0);
        } finally {
            Ping.URLS[0] = server;
            ShadowSystemProperties.override(StatisticsConsent.APPS_PROP, "");
        }
    }

    /** The end of the first setup is a start for the statistics. Android runs the job when there is a network, however late that is. */
    @Test
    public void theEndOfTheSetupStartsTheStatistics() {
        shadowOf(p.app).grantPermissions(Ota.PERM_STATE);
        Bundle said = Robolectric.setupContentProvider(StateProvider.class, "org.lumen.updater").call("setup_over", null, null);
        assertThat(said.getBoolean("ok")).isTrue();
        JobInfo stats = jobs().getAllPendingJobs().stream().filter(j -> j.getId() == 7707).findFirst().get();
        assertThat(stats.getNetworkType()).isEqualTo(JobInfo.NETWORK_TYPE_ANY);
        assertThat(stats.getMaxExecutionDelayMillis()).isEqualTo(0);
    }

    @Test
    public void itOnlyTells() {
        p.release("1.0.11", null).publish();
        run(CHECK);
        assertThat(p.store().state()).isEqualTo(UpdateState.AVAILABLE);
        assertThat(told(Notification.EXTRA_TITLE)).isEqualTo("avail_title");
        assertThat(shadowOf(p.app).getNextStartedService()).isNull();
        assertThat(jobs().getPendingJob(IdleInstall.JOB)).isNull();
    }

    @Test
    public void itLoadsAndDoesNotInstall() {
        p.release("1.0.11", null).publish();
        inMode(AutoMode.DOWNLOAD);
        run(CHECK);
        p.deliver();
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
        assertThat(p.engine).isEmpty();
        assertThat(jobs().getPendingJob(IdleInstall.JOB)).isNull();
    }

    /** A download that was paused is of a version that has been replaced: only the new one is loaded. */
    @Test
    public void aPausedDownloadGoesOnWithTheNewestVersion() {
        FakeGitHub.Release old = p.release("1.0.11", null).publish();
        inMode(AutoMode.DOWNLOAD);
        Checker.check(p.app);
        p.store().setState(UpdateState.PAUSED);
        FakeGitHub.Release newer = p.release("1.0.12", null).publish();
        run(CHECK);
        p.deliver();
        p.until("the end of the service", p::idle);
        assertThat(p.files()).contains(newer.full);
        assertThat(p.github.asked).doesNotContain(old.full);
    }

    // ------------------------------------------------------------------ Install automatically
    @Test
    public void itInstallsOnlyWhileNobodyIsThere() {
        inMode(AutoMode.INSTALL);
        p.release("1.0.11", null).publish();
        run(CHECK);
        JobInfo install = jobs().getPendingJob(IdleInstall.JOB);
        assertWithMessage("Android waits until the projector is idle").that(install.isRequireDeviceIdle()).isTrue();
        p.deliver();
        p.until("the end of the service", p::idle);

        inFront(FILM, HOME);
        assertWithMessage("a film: another time").that(run(IdleInstall.JOB)).isTrue();
        inFront(HOME);
        shadowOf(p.app.getSystemService(AudioManager.class)).setIsMusicActive(true);
        assertWithMessage("music: another time").that(run(IdleInstall.JOB)).isTrue();
        assertThat(shadowOf(p.app).getNextStartedService()).isNull();
        shadowOf(p.app.getSystemService(AudioManager.class)).setIsMusicActive(false);

        // the screensaver stands over the home screen
        inFront(new ComponentName("org.lumen.home", IdleInstall.DREAM), HOME);
        assertThat(run(IdleInstall.JOB)).isFalse();
        assertThat(told(Notification.EXTRA_TITLE)).isEqualTo("n_auto_title");
        p.deliver();
        p.waitForInstall(1);
        p.ends(Ota.ERR_UPDATED_BUT_NOT_ACTIVE);
        p.until(UpdateState.READY);
        p.until("the end of the service", p::idle);
        assertWithMessage("the user restarts").that(shadowOf(p.app.getSystemService(PowerManager.class)).getTimesRebooted()).isEqualTo(0);
    }

    /** The last seconds of an install cover the whole screen, so they wait too. */
    @Test
    public void theLastCopyWaitsForTheEndOfTheFilm() {
        inMode(AutoMode.INSTALL);
        loaded("1.0.11");
        assertThat(run(IdleInstall.JOB)).isFalse();
        p.deliver();
        p.waitForInstall(1);
        inFront(FILM, HOME);
        p.ends(Ota.ERR_UPDATED_BUT_NOT_ACTIVE);
        p.until("the wait", () -> p.store().finishDue());
        Projector.pass(1000);
        assertThat(Projector.notices()).isEmpty();
        assertThat(p.copies).isEmpty();
        assertThat(p.store().state()).isEqualTo(UpdateState.INSTALLING);
        inFront(HOME);
        p.until(UpdateState.READY);
        assertThat(p.copies).hasSize(1);
    }

    /** In its log and its notice stood 1.0.11. The version that came since waits for the next time. */
    @Test
    public void aNewerVersionWaitsForTheNextTime() {
        inMode(AutoMode.INSTALL);
        loaded("1.0.11");
        FakeGitHub.Release newer = p.release("1.0.12", null).publish();
        run(IdleInstall.JOB);
        p.deliver();
        p.until("the end of the service", p::idle);
        assertThat(p.engine).isEmpty();
        assertThat(p.files()).contains(newer.full);
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
    }

    /** The user has taken the choice back while the job waited. */
    @Test
    public void anotherModeInstallsNothing() {
        loaded("1.0.11");
        for (int mode : new int[] {AutoMode.OFF, AutoMode.NOTIFY, AutoMode.DOWNLOAD}) {
            inMode(mode);
            assertWithMessage("mode %s", mode).that(run(IdleInstall.JOB)).isFalse();
            assertWithMessage("mode %s", mode).that(shadowOf(p.app).getNextStartedService()).isNull();
        }
    }
}
