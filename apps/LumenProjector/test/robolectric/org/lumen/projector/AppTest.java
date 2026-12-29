// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.android.RollbackWatch;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.PartsStart;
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
            return Arrays.asList(ModuleStep.of("one", () -> {
                        did.add("one");
                        new Handler(Looper.getMainLooper()).post(() -> did.add("what one left for later"));
                    }), ModuleStep.of("bad", () -> { throw new NoClassDefFoundError("a part that fails"); }),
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

    /** The classes stay for the next test, and no key of it waits for this process. */
    @After public void theProcessEnds() { ReflectionHelpers.setStaticField(PartsStart.class, "sWaiting", null); }

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    private void send(String action) {
        android.sendBroadcast(new Intent(action));
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void onePartThatFailsStopsNoOther() {
        app.onCreate();
        idle();
        assertThat(did).containsExactly("vendor", "process", "one", "two", "started", "what one left for later").inOrder();
    }

    /** All parts in one piece kept the thread for seconds, and Android stopped the app when a key came. */
    @Test public void eachPartIsAMessageOfItsOwn() {
        app.onCreate();
        assertThat(did).containsExactly("vendor", "process").inOrder();       // the process has started, with everything still to come
        PartsStart.then(() -> did.add("a key"));
        shadowOf(Looper.getMainLooper()).runOneTask();
        assertThat(did).containsExactly("vendor", "process", "one").inOrder();
        shadowOf(Looper.getMainLooper()).runOneTask();
        shadowOf(Looper.getMainLooper()).runOneTask();
        assertThat(did).containsExactly("vendor", "process", "one", "two").inOrder();
        assertThat(PartsStart.expects()).isTrue();
        idle();
        assertThat(did).containsExactly("vendor", "process", "one", "two", "started", "a key", "what one left for later").inOrder();
        PartsStart.then(() -> did.add("the next key"));
        assertThat(did).contains("the next key");
    }

    @Test public void theDisplayIsHeardOnceThePartsRun() {
        gated = true;
        app.onCreate();
        did.clear();
        send(Intent.ACTION_SCREEN_OFF);
        assertThat(did).isEmpty();
        gate.run();
        gate.run();
        idle();
        assertThat(did).containsExactly("one", "two", "started", "what one left for later").inOrder();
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
        idle();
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
        PartsStart.then(() -> did.add("a key"));                       // the start picture is gone, the user not unlocked yet
        did.clear();
        send(Intent.ACTION_USER_UNLOCKED);
        send(Intent.ACTION_USER_UNLOCKED);
        assertThat(did).containsExactly("one", "two", "started", "a key", "what one left for later").inOrder();
    }

    /** A Lumen Core from the Store that keeps failing: the projector still needs its vendor until the watchdog has taken the app away. */
    @Test public void aProcessThatWaitsForTheWatchdogOnlyStartsTheVendor() {
        ReflectionHelpers.setField(app, "quiet", true);
        app.onCreate();
        app.onConfigurationChanged(new Configuration());
        idle();
        assertThat(did).containsExactly("vendor");
        assertThat(PartsStart.expects()).isFalse();
    }

    @Test public void onAnotherProjectorNothingStarts() {
        ours = false;
        app.onCreate();
        send(Intent.ACTION_SCREEN_OFF);
        assertThat(did).containsExactly("vendor");
    }

    /** The auto keystone screen of the MT9681 family kept the old language until the next restart. */
    @Test public void aNewLanguageIsTakenOnce() {
        app.onCreate();
        Configuration c = new Configuration(app.getResources().getConfiguration());
        c.setLocale(Locale.JAPANESE);
        app.onConfigurationChanged(c);
        assertThat(ReflectionHelpers.<Object>getField(app, "locales")).isEqualTo(c.getLocales());
    }

    /** The projector app of the Z9X never did it: with its updater switched off nobody counted the projector. */
    @Test public void everyProjectorAppSendsTheStatisticsWhereNoUpdaterDoes() {
        assertThat(RollbackWatch.quiet()).isFalse();
        new BootReceiver().onReceive(android, new Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED));
        new BootReceiver().onReceive(android, new Intent(Intent.ACTION_USER_PRESENT));
        idle();
        assertThat(android.getSystemService(JobScheduler.class).getAllPendingJobs()).isEmpty();
        new BootReceiver().onReceive(android, new Intent(Intent.ACTION_BOOT_COMPLETED));
        idle();
        assertThat(android.getSystemService(JobScheduler.class).getAllPendingJobs().stream().map(j -> j.getService().getClassName()).distinct().toList())
                .containsExactly("org.lumen.stats.StatsJob");
    }
}
