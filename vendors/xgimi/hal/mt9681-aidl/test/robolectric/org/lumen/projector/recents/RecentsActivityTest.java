// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.recents;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Looper;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.projector.home.HomeSearch;
import org.lumen.testkit.FakeLock;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The long press of Home, here on the MT9681 family, whose eye cover is an activity that others can lie on. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class RecentsActivityTest {
    private Application app;

    @Before
    public void aProjectorWithAnApp() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(new ComponentName(app, RecentsActivity.class));
        setup(1);
        under("org.example.films");
    }

    private void setup(int done) {
        Settings.Secure.putInt(app.getContentResolver(), "user_setup_complete", done);
        Settings.Secure.putInt(app.getContentResolver(), "tv_user_setup_complete", done);
    }

    private void under(String pkg) {
        List<ActivityManager.RunningTaskInfo> tasks = new ArrayList<>();
        for (ComponentName c : new ComponentName[] {new ComponentName(app, RecentsActivity.class), new ComponentName(pkg, pkg + ".Main")}) {
            ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
            t.topActivity = c;
            tasks.add(t);
        }
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(tasks);
    }

    /** An assist as SystemUI sends it: 5 is the long press of Home, 0 any other. */
    private RecentsActivity assist(int type) {
        return Robolectric.buildActivity(RecentsActivity.class, new Intent(Intent.ACTION_ASSIST).putExtra("invocation_type", type)).create().get();
    }

    @Test
    public void theLongPressShowsTheRecentApps() {
        assertThat(assist(RecentsActivity.TYPE_HOME_LONG_PRESS).isFinishing()).isFalse();
    }

    @Test
    public void anyOtherAssistIsLumenHomesSearch() {
        assertThat(assist(0).isFinishing()).isTrue();
        assertThat(shadowOf(app).getNextStartedActivity().getPackage()).isEqualTo(HomeSearch.PKG);
    }

    @Test
    public void nothingOpensOverTheEyeCover() {
        under("org.lumen.x50.eyeguard");
        assertThat(assist(RecentsActivity.TYPE_HOME_LONG_PRESS).isFinishing()).isTrue();
        assertThat(assist(0).isFinishing()).isTrue();
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
    }

    /** An app that a parent had opened with the password is no open door for the child. */
    @Test
    public void anAppComesBackThroughTheChildLock() throws Exception {
        String films = "org.example.films";
        RecentsModel.Card card = new RecentsModel.Card(films, new ComponentName(films, films + ".Main"));
        FakeLock.install(app, FakeLock.OFF, FakeLock.Says.NOTHING);
        RecentsActivity a = assist(RecentsActivity.TYPE_HOME_LONG_PRESS);
        a.onOpen(card);
        assertThat(a.isFinishing()).isTrue();
        assertThat(FakeLock.CALLS).isEmpty();
        FakeLock.install(app, FakeLock.ACTS, FakeLock.Says.ASKED);
        a = assist(RecentsActivity.TYPE_HOME_LONG_PRESS);
        a.onOpen(card);
        assertThat(a.isFinishing()).isFalse();
        while (!a.isFinishing()) {
            Thread.sleep(1);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertThat(FakeLock.CALLS).containsExactly("start " + films);
        assertThat(FakeLock.then.getComponent().getPackageName()).isEqualTo(films);
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
    }

    @Test
    public void nothingOpensOverTheFirstSetup() {
        setup(0);
        assertThat(assist(RecentsActivity.TYPE_HOME_LONG_PRESS).isFinishing()).isTrue();
    }
}
