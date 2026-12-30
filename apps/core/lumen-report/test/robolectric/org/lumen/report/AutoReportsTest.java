// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.os.DropBoxManager;
import android.provider.Settings;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.testkit.PrefsDisk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowSystemProperties;

/** A projector that has stopped can do it again while the report about that is made. What the report is about is still there at the next start. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class AutoReportsTest {
    /** When the image was made, and how long each start has gone on when the app looks. */
    private static final long IMAGE = 1_000, UP = 25_000;

    private final Application app = RuntimeEnvironment.getApplication();
    private final File alive = new File(app.getFilesDir(), AliveWatch.MARKER), pending = new File(app.getFilesDir(), AliveWatch.PENDING);
    /** What the reports that were begun are about: the starts that stopped, or the app. */
    private final List<String> begun = new ArrayList<>();
    private int starts;

    @Before public void aProjectorThatSendsReports() {
        ShadowSystemProperties.override(StatisticsConsent.APPS_PROP, app.getPackageName());
        for (String flag : new String[] {Settings.Secure.USER_SETUP_COMPLETE, Settings.Secure.TV_USER_SETUP_COMPLETE})
            Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        assertThat(StatisticsConsent.set(app, true)).isTrue();
        start();
        assertThat(AutoReports.scan(app, this::made)).isFalse();                // the first look only remembers the time
        assertThat(begun).isEmpty();
    }

    /** The next start, a minute after the one before, which was on until its end. */
    private void start() { start(IMAGE + 3_600_000 + starts * 60_000); }

    /** The next start behind a pulled plug: the clock has fallen back to the time of the image. */
    private void startWithoutClock() { start(IMAGE + 20_000); }

    /** Only what lies on the disk is left of the start before. */
    private void start(long clock) {
        PrefsDisk.powerCut();
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, ++starts);
        Alive.bootCheck(alive, pending, "boot-" + starts, UP, clock, IMAGE, "reboot", "reboot", "reboot", "");
        AliveFile.write(alive, new Alive(Alive.UP, "start", clock, UP, "boot-" + starts, "", false).line());
    }

    private void switchedOff() { AliveFile.write(alive, new Alive(Alive.CLEAN, "shutdown", IMAGE, UP, "boot-" + starts, "", false).line()); }

    private void begins(List<Incident> pick, boolean again) {
        begun.add((again ? "again " : "") + pick.stream().map(i -> i.boot.isEmpty() ? i.process : i.boot).collect(Collectors.joining(" ")));
    }

    private File made(File dir, List<Incident> pick, boolean again) throws IOException {
        begins(pick, again);
        return Files.writeString(new File(dir, "lumen-report.zip").toPath(), "zip").toFile();
    }

    /** This start ends while the report waits for the logs. */
    private File stops(File dir, List<Incident> pick, boolean again) {
        begins(pick, again);
        throw new AssertionError("the end of this start");
    }

    @Test public void aFreezeIsReportedAlsoWhenTheNextStartEndsDuringTheWait() {
        start();
        assertThat(AutoReports.scan(app, this::stops)).isFalse();
        startWithoutClock();
        assertThat(AutoReports.scan(app, this::made)).isTrue();
        assertThat(begun).containsExactly("boot-1", "again boot-1").inOrder();
        assertThat(ReportSender.queued(app)).isEqualTo(1);
        assertThat(ReportPrefs.powerCuts(app)).isEqualTo(new int[] {1, 0});
        assertThat(pending.exists()).isFalse();
        start();
        assertThat(AutoReports.scan(app, this::made)).isFalse();                // one a day
        assertThat(begun).hasSize(2);
        assertThat(pending.exists()).isFalse();
    }

    @Test public void aProjectorThatFreezesAgainAndAgainGetsItsReportOut() {
        start();
        assertThat(AutoReports.scan(app, this::stops)).isFalse();
        start();
        assertThat(AutoReports.scan(app, this::made)).isTrue();
        assertThat(begun).containsExactly("boot-1", "again boot-2").inOrder();
        assertThat(ReportSender.queued(app)).isEqualTo(1);
        assertThat(pending.exists()).isFalse();
    }

    @Test public void aPulledPlugIsCountedOnce() {
        start();
        startWithoutClock();
        assertThat(AutoReports.scan(app, this::stops)).isFalse();
        assertThat(AutoReports.scan(app, this::stops)).isFalse();
        assertThat(begun).containsExactly("boot-1", "again boot-1").inOrder();
        assertThat(ReportPrefs.powerCuts(app)).isEqualTo(new int[] {1, 0});
    }

    @Test public void aReportThatNeverGetsToItsEndIsGivenUp() {
        start();
        for (int i = 0; i < AutoReports.TRIES; i++) assertThat(AutoReports.scan(app, this::stops)).isFalse();
        assertThat(pending.exists()).isTrue();
        assertThat(AutoReports.scan(app, this::made)).isFalse();
        assertThat(begun).hasSize(AutoReports.TRIES);
        assertThat(pending.exists()).isFalse();
        start();
        assertThat(AutoReports.scan(app, this::made)).isTrue();                 // the next freeze has a report of its own
        assertThat(begun.get(AutoReports.TRIES)).isEqualTo("boot-2");
    }

    @Test public void aCrashIsReportedAlsoWhenTheStartEndsDuringTheWait() {
        ShadowSystemClock.advanceBy(Duration.ofHours(1));
        Shadows.shadowOf(app.getSystemService(DropBoxManager.class)).addData("system_app_crash", System.currentTimeMillis() - 1_000,
                "Process: org.lumen.home\n\njava.lang.IllegalStateException\n".getBytes(StandardCharsets.UTF_8));
        assertThat(AutoReports.scan(app, this::stops)).isFalse();
        switchedOff();
        start();
        assertThat(AutoReports.scan(app, this::made)).isTrue();
        assertThat(begun).containsExactly("org.lumen.home", "again org.lumen.home").inOrder();
        assertThat(AutoReports.scan(app, this::made)).isFalse();
        assertThat(begun).hasSize(2);
    }

    @Test public void whoSwitchesTheReportsOffHearsNothingOfItLater() {
        start();
        assertThat(AutoReports.scan(app, this::stops)).isFalse();
        assertThat(StatisticsConsent.set(app, false)).isTrue();
        assertThat(AutoReports.scan(app, this::made)).isFalse();
        assertThat(pending.exists()).isFalse();
        assertThat(StatisticsConsent.set(app, true)).isTrue();
        assertThat(AutoReports.scan(app, this::made)).isFalse();
        assertThat(begun).containsExactly("boot-1");
    }
}
