// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.open;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.net.Uri;

import java.util.concurrent.Executor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.files.R;
import org.lumen.files.model.OpenWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeLock;
import org.lumen.testkit.FakeLock.Says;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** A file of a drive opens in another app: a child that may use Files does not get past the lock of that app. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class OpenerDoorTest {
    private static final OpenWith.App FILMS = new OpenWith.App("com.films", "com.films.Main", "Films", 0);
    private static final Uri FILE = Uri.parse("content://org.lumen.files.local/drive/film.mkv");

    private final Application app = RuntimeEnvironment.getApplication();
    private final Executor before = Opener.door;
    private Activity files;

    @Before public void aDrive() {
        NamedResources.use(R.class);
        Opener.door = Runnable::run;
        files = Robolectric.buildActivity(Activity.class).setup().get();
    }

    @After public void end() { Opener.door = before; }

    private Intent open() {
        assertThat(Opener.withApp(files, FILE, "video/x-matroska", FILMS)).isTrue();
        AppProcess.settle();
        return shadowOf(app).getNextStartedActivity();
    }

    @Test public void withoutALockTheAppOpensAtOnce() {
        FakeLock.install(app, FakeLock.OFF, Says.NOTHING);
        assertThat(open().getComponent().getPackageName()).isEqualTo("com.films");
        assertThat(FakeLock.CALLS).isEmpty();
    }

    @Test public void theAppIsAskedForAtTheDoor() {
        FakeLock.install(app, FakeLock.ACTS, Says.ASKED);
        assertThat(open()).isNull();
        assertThat(FakeLock.CALLS).containsExactly("start com.films");
        assertThat(FakeLock.then.getData()).isEqualTo(FILE);
        assertWithMessage("it can still read the file then").that(FakeLock.then.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0);
        FakeLock.says = Says.NOTHING;
        assertWithMessage("nobody knows whether it may").that(open()).isNull();
        FakeLock.says = Says.OPEN;
        assertThat(open().getComponent().getPackageName()).isEqualTo("com.films");
    }
}
