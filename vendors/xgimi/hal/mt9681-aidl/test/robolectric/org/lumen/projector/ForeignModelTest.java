// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.picture.PictureModes;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.WordParcel;
import org.lumen.x50.projector.KeyReceiver;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * The start of the projector app of the MT9681 family in an image of another model, on a unit of another model, or with a vendor partition of
 * another one: the numbers of the calls may mean something else there, so its vendor does not even hear which interface is asked for.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeVendor.class, WordParcel.class, NamedResources.class, NoVirtualDevices.class}, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class ForeignModelTest {
    private final Application system = RuntimeEnvironment.getApplication();
    private App app;

    @Before public void aVendor() {
        NamedResources.use(R.class);
        FakeVendor.start(Stock.X50_V1338);
    }

    @After public void nothingLeft() {
        FakeVendor.gone();
        ModelMenu.use(Map.of());
    }

    /** The process starts, a boot ends, somebody uses the remote, and five minutes go by. */
    private void start(String image, String unit, String vendor) {
        ShadowSystemProperties.override("ro.lumen.device", image);
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", unit);
        ShadowSystemProperties.override("ro.xgimi.modelname", vendor);
        app = new App();
        ReflectionHelpers.callInstanceMethod(app, "attachBaseContext", ClassParameter.from(Context.class, system));
        ModelMenu.use(ModelMenu.parse("G0111\tlight\tlamp\nG0111\tproven\tzoom projection.mode projection.rear keystone.manual keystone.restore\n", PictureModes.parse("picture.mode\tai\t10\n")));
        app.onCreate();
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED));
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        Screen.show(system, Screen.HOME);
        long at = SystemClock.uptimeMillis();
        for (int key : new int[] {KeyEvent.KEYCODE_FOCUS, KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_STB_POWER}) {
            for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                new KeyReceiver().onReceive(app, new Intent(Intent.ACTION_GLOBAL_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(at, at + 50, action, key, 0)));
            }
        }
        AppProcess.run(300_000, 1_000);
    }

    @Test public void anotherModelHearsNothing() {
        String[][] units = {{"g0111", "G0170", ""}, {"g0170", "G0111", ""}, {"g0111", "", ""}, {"", "G0111", ""}, {"g0111", "G0111", "G0170"}, {"g0082", "G0082", "G0082"},
                {"g0130", "G0130", ""}};
        for (String[] u : units) {
            start(u[0], u[1], u[2]);
            String what = "image " + u[0] + " on " + u[1] + " with the vendor of " + u[2];
            assertWithMessage(what).that(FakeVendor.asked()).isEmpty();
            assertWithMessage(what + ", the guard").that(FakeVendor.guardQuestions()).isEqualTo(0);
            assertWithMessage(what + ", a page").that(Screen.started(system)).isEmpty();
            assertWithMessage(what + ", the statistics").that(system.getSystemService(JobScheduler.class).getAllPendingJobs().stream()
                    .filter(j -> j.getService().getClassName().startsWith("org.lumen.stats."))).isEmpty();
            assertWithMessage(what + ", a receiver").that(shadowOf(system).getRegisteredReceivers().stream()
                    .filter(r -> r.getBroadcastReceiver().getClass().getName().startsWith("org.lumen."))).isEmpty();
        }
    }

    /** The same start on its own projector, so that the silence above means something. */
    @Test public void itsOwnModelIsAsked() {
        start("g0111", "G0111", "G0111");
        assertThat(FakeVendor.guardQuestions()).isGreaterThan(0);
        assertThat(FakeVendor.asked()).isNotEmpty();
        assertThat(system.getSystemService(JobScheduler.class).getAllPendingJobs().stream().map(j -> j.getService().getClassName())).contains("org.lumen.stats.StatsJob");
    }
}
