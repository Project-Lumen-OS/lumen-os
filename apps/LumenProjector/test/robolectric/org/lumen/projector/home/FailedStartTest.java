// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.os.DropBoxManager;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivityManager;
import org.robolectric.shadows.ShadowPackageManager;

/** Apps that crash on a projector: who is in front, whose process runs, and whether the home screen has to come back. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class FailedStartTest {
    private static final String APP = "com.example.films", OTHER = "com.example.sync", HOME = "org.lumen.home";
    private static final int UID = 10_085;

    private final Application app = RuntimeEnvironment.getApplication();
    private final ShadowActivityManager am = shadowOf(app.getSystemService(ActivityManager.class));

    @Before public void aProjectorWithTheHomeScreen() {
        NamedResources.use(R.class);
        AppProcess.quit("lumen-failed-start");
        installed(APP);
        ComponentName home = installed(HOME);
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_HOME);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(home, f);
        runs(HOME);
        FailedStart.install(app);
        AppProcess.settle();
    }

    private ComponentName installed(String pkg) {
        ActivityInfo a = new ActivityInfo();
        a.packageName = pkg;
        a.name = pkg + ".Main";
        a.processName = pkg;
        a.applicationInfo = new ApplicationInfo();
        a.applicationInfo.packageName = pkg;
        a.applicationInfo.uid = pkg.equals(HOME) ? 10_040 : UID;
        ShadowPackageManager pm = shadowOf(app.getPackageManager());
        pm.addOrUpdateActivity(a);
        return new ComponentName(pkg, a.name);
    }

    private void front(String pkg) {
        ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
        t.topActivity = new ComponentName(pkg, pkg + ".Main");
        am.setTasks(List.of(t));
    }

    private void runs(String... processes) {
        List<ActivityManager.RunningAppProcessInfo> all = new ArrayList<>();
        for (String p : processes) {
            ActivityManager.RunningAppProcessInfo i = new ActivityManager.RunningAppProcessInfo(p, 100 + all.size(), new String[] {p});
            i.uid = p.equals(HOME) ? 10_040 : UID;
            all.add(i);
        }
        am.setProcesses(all);
    }

    /** The process {@code name} crashes, and the system tells of it. */
    private void crash(String name) {
        ApplicationExitInfo e = new ApplicationExitInfo();
        e.setProcessName(name);
        e.setReason(ApplicationExitInfo.REASON_CRASH);
        e.setTimestamp(System.currentTimeMillis());
        am.addApplicationExitInfo(e);
        app.sendBroadcast(new Intent(DropBoxManager.ACTION_DROPBOX_ENTRY_ADDED).putExtra(DropBoxManager.EXTRA_TAG, "data_app_crash"));
        AppProcess.settle();
    }

    private boolean homeAfter(long ms) {
        AppProcess.run(ms, 250);
        Intent i = shadowOf(app).getNextStartedActivity();
        return i != null && i.hasCategory(Intent.CATEGORY_HOME);
    }

    @Test public void anAppThatCrashesBeforeItsWindowGivesTheScreenBack() {
        front(APP);
        crash(APP);
        assertThat(homeAfter(4_500)).isTrue();                    // before Android gives up a key that finds no window
        front(HOME);
        assertThat(homeAfter(60_000)).isFalse();
    }

    /** Android starts it again after a crash, up to three times. */
    @Test public void anAppThatComesUpAfterAllKeepsTheScreen() {
        front(APP);
        crash(APP);
        AppProcess.run(2_000, 250);
        runs(HOME, APP);
        assertThat(homeAfter(60_000)).isFalse();
    }

    @Test public void aCrashInTheBackgroundLeavesTheAppInFrontAlone() {
        front(APP);
        runs(HOME, APP);
        crash(OTHER);
        assertThat(homeAfter(60_000)).isFalse();
    }

    /** An app is just starting, its process is not there yet, and another one crashes. */
    @Test public void anAppThatHasNotCrashedIsWaitedFor() {
        front(APP);
        crash(OTHER);
        assertThat(homeAfter(60_000)).isFalse();
    }

    /** A service that crashes over and over: each time it is told of, and it must hide nobody. */
    @Test public void aLoopOfCrashesInTheBackgroundHidesNoFailedStart() {
        front(APP);
        crash(APP);
        for (int i = 0; i < 3; i++) {
            AppProcess.run(1_000, 250);
            crash(OTHER);
        }
        assertThat(homeAfter(1_500)).isTrue();
    }

    @Test public void theHomeScreenAndADarkScreenAreLeftToAndroid() {
        front(HOME);
        runs();
        crash(HOME);
        assertThat(homeAfter(60_000)).isFalse();
        front(APP);
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(false);
        crash(APP);
        assertThat(homeAfter(60_000)).isFalse();
    }
}
