// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;

import java.util.concurrent.Executor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeLock;
import org.lumen.testkit.FakeLock.Says;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The app keys of a remote that nobody gave an app: what they open by themselves goes through the child lock as its tile does. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NamedResources.class)
public final class AppSlotsTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final Executor before = AppSlots.door;

    @Before public void theStoreIsThere() throws Exception {
        NamedResources.use(R.class);
        AppSlots.door = Runnable::run;
        ComponentName store = new ComponentName(AppSlots.PLAY_STORE, AppSlots.PLAY_STORE + ".Main");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(store);
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(store, f);
    }

    @After public void end() { AppSlots.door = before; }

    private String key() {
        AppSlots.launch(app, 1);
        AppProcess.settle();
        Intent i = shadowOf(app).getNextStartedActivity();
        return i == null ? null : i.getComponent().getPackageName();
    }

    @Test public void theKeyAsksTheLock() {
        FakeLock.install(app, FakeLock.OFF, Says.NOTHING);
        assertThat(key()).isEqualTo(AppSlots.PLAY_STORE);
        assertThat(FakeLock.CALLS).isEmpty();
        FakeLock.sign(app, FakeLock.ACTS);
        assertWithMessage("nobody knows whether it may").that(key()).isNull();
        FakeLock.says = Says.ASKED;
        assertWithMessage("the password screen starts it").that(key()).isNull();
        assertThat(FakeLock.then.getComponent().getPackageName()).isEqualTo(AppSlots.PLAY_STORE);
        FakeLock.says = Says.OPEN;
        assertThat(key()).isEqualTo(AppSlots.PLAY_STORE);
        assertThat(FakeLock.CALLS).containsExactly("start " + AppSlots.PLAY_STORE, "start " + AppSlots.PLAY_STORE, "start " + AppSlots.PLAY_STORE);
    }
}
