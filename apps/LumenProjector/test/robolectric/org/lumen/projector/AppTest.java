// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Looper;
import android.os.UserManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.android.RollbackWatch;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.ProjectorModules;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The one process of every projector app, with the parts of a family that the test makes up. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class AppTest {
    private final Application android = RuntimeEnvironment.getApplication();
    private final List<String> did = new ArrayList<>();
    private boolean ours = true;
    private Runnable gate;

    /** A family whose start waits for {@link #gate} when {@link #gated} is set. */
    private boolean gated;

    private final ProjectorModules family = new ProjectorModules() {
        @Override public void vendorStart(Context app) { did.add("vendor"); }

        @Override public boolean ours(Context app) { return ours; }

        @Override public void processStart(App app) {
            did.add("process");
            throw new IllegalStateException("a family whose own start fails");
        }

        @Override public void whenReady(App app, Runnable start) {
            if (gated) gate = start;
            else start.run();
        }

        @Override public List<ModuleStep> steps(App app) {
            return Arrays.asList(ModuleStep.of("one", () -> did.add("one")), ModuleStep.of("bad", () -> { throw new NoClassDefFoundError("a part that fails"); }),
                    ModuleStep.of("two", () -> did.add("two")));
        }

        @Override public void started(App app) { did.add("started"); }

        @Override public void bootHeard(Context c) { did.add("boot heard"); }

        @Override public void bootCompleted(Context c) { did.add("boot completed"); }

        @Override public void screenOff(Context c) { did.add("off"); }

        @Override public void screenOn(Context c) { did.add("on"); }
    };

    private App app;

    @Before public void theAppBeforeItsStart() {
        app = new App();
        ReflectionHelpers.callInstanceMethod(app, "attachBaseContext", ClassParameter.from(Context.class, android));
        ReflectionHelpers.setField(app, "modules", family);
    }

    private void send(String action) {
        android.sendBroadcast(new Intent(action));
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void onePartThatFailsStopsNoOther() {
        app.onCreate();
        assertThat(did).containsExactly("vendor", "process", "one", "two", "started").inOrder();
    }

    @Test public void theDisplayIsHeardOnceThePartsRun() {
        gated = true;
        app.onCreate();
        did.clear();
        send(Intent.ACTION_SCREEN_OFF);
        assertThat(did).isEmpty();
        gate.run();
        gate.run();
        assertThat(did).containsExactly("one", "two", "started").inOrder();
        did.clear();
        send(Intent.ACTION_SCREEN_OFF);
        send(Intent.ACTION_SCREEN_ON);
        assertThat(did).containsExactly("off", "on").inOrder();
    }

    /** The power key of the Play 6 works before its gate opens. */
    @Test public void aFamilyMayAskForTheDisplayEarlier() {
        gated = true;
        app.onCreate();
        app.listenToScreen();
        gate.run();
        did.clear();
        send(Intent.ACTION_SCREEN_OFF);
        assertThat(did).containsExactly("off");
    }

    @Test public void whatWaitsForTheUserStartsAtTheUnlock() {
        shadowOf(app.getSystemService(UserManager.class)).setUserUnlocked(false);
        gated = true;
        app.onCreate();
        assertThat(app.unlocked()).isFalse();
        app.atUnlock(gate);
        did.clear();
        send(Intent.ACTION_USER_UNLOCKED);
        send(Intent.ACTION_USER_UNLOCKED);
        assertThat(did).containsExactly("one", "two", "started").inOrder();
    }

    /** A Lumen Core from the Store that keeps failing: the projector still needs its vendor until the watchdog has taken the app away. */
    @Test public void aProcessThatWaitsForTheWatchdogOnlyStartsTheVendor() {
        ReflectionHelpers.setField(app, "quiet", true);
        app.onCreate();
        app.onConfigurationChanged(new Configuration());
        assertThat(did).containsExactly("vendor");
    }

    @Test public void onAnotherProjectorNothingStarts() {
        ours = false;
        app.onCreate();
        send(Intent.ACTION_SCREEN_OFF);
        assertThat(did).containsExactly("vendor");
        assertThat(app.dlpImageLine()).isNull();
    }

    /** The auto keystone screen of the MT9681 family kept the old language until the next restart. */
    @Test public void aNewLanguageIsTakenOnce() {
        app.onCreate();
        Configuration c = new Configuration(app.getResources().getConfiguration());
        c.setLocale(Locale.JAPANESE);
        app.onConfigurationChanged(c);
        assertThat(ReflectionHelpers.<Object>getField(app, "locales")).isEqualTo(c.getLocales());
    }

    /** The receiver of the app itself: the family of this test's app is the MT9681 one, and Android's unit is none of its projectors. */
    @Test public void aBootOnAnotherProjectorIsNone() {
        assertThat(RollbackWatch.quiet()).isFalse();
        new BootReceiver().onReceive(android, new Intent(Intent.ACTION_BOOT_COMPLETED));
        new BootReceiver().onReceive(android, new Intent(Intent.ACTION_USER_PRESENT));
        assertThat(android.getSystemService(JobScheduler.class).getAllPendingJobs()).isEmpty();
    }
}
