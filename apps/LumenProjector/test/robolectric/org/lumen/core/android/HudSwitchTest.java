// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Binder;
import android.os.Looper;
import android.view.View;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.CoreCalls;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.R;
import org.lumen.projector.ui.CoreOverlay;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.Panel;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.OwnWindows;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/**
 * "Once the Picture HUD is on it cannot be switched off, only a restart takes it away": the switch of its module through Lumen Core to the window
 * over the picture, the same on every projector. The module itself, against Core: lumen-modules.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class HudSwitchTest {
    private static final String MODULE = "org.lumen.module.picturehud", LINE = "LumenHud", TEXT = "HDR10+ | Laser 553/1000 (L=0.55)";
    private static final int UID = 10050;
    private static final CoreCalls.Caller HUD = new CoreCalls.Caller(true, false, "hud", UID, MODULE);

    private final ModuleRuns runs = new ModuleRuns();
    private Application app;

    @Before public void aProjectorWithTheModule() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        for (Class<?> c : new Class<?>[] {OverlayHost.class, CoreOverlay.class}) ReflectionHelpers.setStaticField(c, "sInstance", null);
        PackageInfo module = new PackageInfo();
        module.packageName = MODULE;
        module.applicationInfo = new ApplicationInfo();
        module.applicationInfo.packageName = MODULE;
        module.applicationInfo.uid = UID;
        shadowOf(app.getPackageManager()).installPackage(module);
        runs.attach(app);
        OverlayCaps.install(app, runs);
    }

    @After public void theModuleIsGone() throws InterruptedException {
        row(false);
        for (Class<?> c : new Class<?>[] {OverlayHost.class, CoreOverlay.class}) ReflectionHelpers.setStaticField(c, "sInstance", null);
    }

    /** The user's switch: what ModuleMenu makes of the row's value. */
    private void row(boolean on) throws InterruptedException {
        runs.apply(on ? Set.of(MODULE) : Set.of());
        undone();
    }

    /** Core has come to every undo that is on its way. */
    private static void undone() throws InterruptedException {
        CountDownLatch heard = new CountDownLatch(1);
        ReflectionHelpers.<Executor>getStaticField(CoreHolder.class, "GONE").execute(heard::countDown);
        heard.await();
        idle();
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); }

    /** The module gives its line, as it does four times a second. */
    private static Map<String, Object> line() {
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_TEXT, TEXT);
        Map<String, Object> r = CoreHolder.calls().call(HUD, CoreProtocol.CAP_HUD + "." + CoreProtocol.HUD_LINE, a);
        idle();
        return r;
    }

    private static String onScreen() {
        View v = OwnWindows.of(LINE);
        return v == null ? null : ReflectionHelpers.getField(v, "line");
    }

    @Test public void theSwitchWorksAtOnceInBothDirections() throws InterruptedException {
        for (int evening = 0; evening < 3; evening++) {
            row(true);
            line();
            assertThat(onScreen()).isEqualTo(TEXT);
            row(false);
            assertThat(onScreen()).isNull();
            assertThat(line().get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_ROW_OFF);      // a call that was on its way
            assertThat(onScreen()).isNull();
        }
    }

    private static void session(String verb, Object token) {
        Map<String, Object> a = new HashMap<>();
        if (token != null) a.put(CoreProtocol.KEY_TOKEN, token);
        assertThat(CoreHolder.calls().call(HUD, CoreProtocol.CAP_SESSION + "." + verb, a).get(CoreProtocol.KEY_OK)).isEqualTo(true);
    }

    /** Android tells the end of a service on the main thread, here when the next process of the module gives the line already. */
    @Test public void aLateWordOfTheOldProcessDoesNotTakeTheLineOfTheNew() throws InterruptedException {
        row(true);
        ServiceConnection run = shadowOf(app).getBoundServiceConnections().get(0);
        ComponentName service = new ComponentName(MODULE, MODULE + ".Run");
        session("open", new Binder());
        line();
        session("open", new Binder());
        line();
        run.onServiceDisconnected(service);
        undone();
        assertThat(onScreen()).isEqualTo(TEXT);
        session("close", null);
        undone();
        assertThat(onScreen()).isNull();
        line();
        run.onServiceDisconnected(service);
        undone();
        assertThat(onScreen()).isNull();                                      // a module without a session: nothing else tells its end
    }

    /** The switch is in the menu, which hides the line while it is open. */
    @Test public void aLineThatTheMenuHidIsNotBackAfterIt() throws InterruptedException {
        row(true);
        line();
        for (boolean on : new boolean[] {true, false}) {
            Panel menu = new Panel() {
                @Override protected View onCreateView(Context c) { return new View(c); }
            };
            OverlayHost.get(app).show(menu);
            idle();
            assertThat(onScreen()).isNull();
            if (!on) row(false);
            menu.dismiss();
            idle();
            assertThat(onScreen()).isEqualTo(on ? TEXT : null);
        }
    }
}
