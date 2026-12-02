// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;

import java.util.Collections;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * HomeScreen on Android 14 (Robolectric): the home screen is in front exactly when the task list's top activity is
 * the default home activity, an activity-alias counted as the target it runs (BACK over the home screen, OkHold).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class HomeScreenTest {
    private static final Intent HOME = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
    }

    private void home(String pkg, String name, String target) {
        ResolveInfo ri = new ResolveInfo();
        ri.activityInfo = new ActivityInfo();
        ri.activityInfo.packageName = pkg;
        ri.activityInfo.name = name;
        ri.activityInfo.targetActivity = target;
        ri.match = 0x108000;   // IntentFilter.MATCH_CATEGORY_EMPTY | MATCH_ADJUSTMENT_NORMAL: a default match
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(HOME, ri);
    }

    @SuppressWarnings("deprecation")
    private void top(String pkg, String cls) {
        ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
        t.topActivity = new ComponentName(pkg, cls);
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(Collections.singletonList(t));
    }

    @Test
    public void homeInFront() {
        home("org.lumen.home", "org.lumen.home.HomeActivity", null);
        top("org.lumen.home", "org.lumen.home.HomeActivity");
        assertThat(HomeScreen.inFront(app)).isTrue();
    }

    @Test
    public void anotherAppInFront() {
        home("org.lumen.home", "org.lumen.home.HomeActivity", null);
        top("org.lumen.play", "org.lumen.play.Player");
        assertThat(HomeScreen.inFront(app)).isFalse();
    }

    @Test
    public void anotherActivityOfTheHomeAppIsNotHome() {
        home("org.lumen.home", "org.lumen.home.HomeActivity", null);
        top("org.lumen.home", "org.lumen.home.SettingsActivity");
        assertThat(HomeScreen.inFront(app)).isFalse();
    }

    @Test
    public void anAliasRunsAsItsTarget() {
        home("org.lumen.home", "org.lumen.home.Launcher", "org.lumen.home.HomeActivity");
        top("org.lumen.home", "org.lumen.home.HomeActivity");
        assertThat(HomeScreen.inFront(app)).isTrue();
        top("org.lumen.home", "org.lumen.home.Launcher");
        assertThat(HomeScreen.inFront(app)).isFalse();
    }

    @Test
    public void noTaskNoHome() {
        home("org.lumen.home", "org.lumen.home.HomeActivity", null);
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(Collections.emptyList());
        assertThat(HomeScreen.inFront(app)).isFalse();
    }

    @Test
    public void noHomeActivity() {
        top("org.lumen.home", "org.lumen.home.HomeActivity");
        assertThat(HomeScreen.inFront(app)).isFalse();
    }

    @Test
    public void noContext() {
        assertThat(HomeScreen.inFront(null)).isFalse();
    }
}
