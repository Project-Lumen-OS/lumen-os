// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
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
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** "Open" on the page of an app of the Store: a child that may use the Store does not get past the lock of that app. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class OpenerDoorTest {
    private static final String FILMS = "com.films";

    private final Application app = RuntimeEnvironment.getApplication();
    private final Executor before = Opener.door;
    private Activity store;

    @Before public void anInstalledApp() throws Exception {
        NamedResources.use(R.class);
        ComponentName main = new ComponentName(FILMS, FILMS + ".Main");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(main);
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        f.addCategory(Intent.CATEGORY_LAUNCHER);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(main, f);
        Opener.door = Runnable::run;
        store = Robolectric.buildActivity(Activity.class).setup().get();
    }

    @After public void end() { Opener.door = before; }

    /** The package that the button has started, null for none. */
    private String open() {
        assertThat(Opener.run(store, Actions.Action.OPEN, ModulePackage.of(store, FILMS, true, null))).isTrue();
        AppProcess.settle();
        Intent i = shadowOf(app).getNextStartedActivity();
        return i == null ? null : i.getComponent().getPackageName();
    }

    @Test public void withoutALockTheAppOpensAtOnce() {
        FakeLock.install(app, FakeLock.OFF, Says.NOTHING);
        assertThat(open()).isEqualTo(FILMS);
        assertWithMessage("nobody waits for Lumen Home").that(FakeLock.CALLS).isEmpty();
    }

    @Test public void theAppIsAskedForAtTheDoor() {
        FakeLock.install(app, FakeLock.ACTS, Says.ASKED);
        assertThat(open()).isNull();
        assertThat(FakeLock.CALLS).containsExactly("start " + FILMS);
        assertThat(FakeLock.then.getComponent().getPackageName()).isEqualTo(FILMS);
        FakeLock.says = Says.NOTHING;
        assertWithMessage("nobody knows whether it may").that(open()).isNull();
        FakeLock.says = Says.OPEN;
        assertThat(open()).isEqualTo(FILMS);
    }
}
