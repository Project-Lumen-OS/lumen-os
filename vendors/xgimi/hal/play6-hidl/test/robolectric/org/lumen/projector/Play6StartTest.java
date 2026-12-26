// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.UserManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.host.ModuleStep;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** When the parts of the app start on the Play 6, whose vendor takes no call before its own start is over, and in which order. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class Play6StartTest {
    private App app;
    private int opened;

    @Before public void aBoot() {
        app = new App();
        ReflectionHelpers.callInstanceMethod(app, "attachBaseContext", ClassParameter.from(Context.class, RuntimeEnvironment.getApplication()));
        ReflectionHelpers.setStaticField(Hal.class, "sHal", null);
        ShadowSystemProperties.override("sys.boot_completed", "");
        ShadowSystemProperties.override("init.svc.bootanim", "running");
        user(false);
    }

    private void user(boolean unlocked) { shadowOf(app.getSystemService(UserManager.class)).setUserUnlocked(unlocked); }

    private void run(long ms) { shadowOf(Hal.worker().getLooper()).idleFor(Duration.ofMillis(ms)); }

    @Test public void theGateOpensTwoSecondsAfterTheLastOfItsConditions() throws Exception {
        CountDownLatch over = new CountDownLatch(1);
        Thread handshake = new Thread(() -> {
            try {
                over.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "lumen-boot");
        handshake.start();
        Family.modules().whenReady(app, () -> opened++);
        run(60_000);
        ShadowSystemProperties.override("sys.boot_completed", "1");
        run(10_000);
        ShadowSystemProperties.override("init.svc.bootanim", "stopped");
        run(10_000);
        user(true);
        run(10_000);
        assertThat(opened).isEqualTo(0);
        over.countDown();
        handshake.join();
        run(2_400);
        assertThat(opened).isEqualTo(0);
        run(200);
        assertThat(opened).isEqualTo(1);
        run(60_000);
        assertThat(opened).isEqualTo(1);
    }

    /** A hook that comes after the connection would wait for the next one, which may never come. */
    @Test public void everyHookIsThereBeforeTheConnection() {
        List<String> order = new ArrayList<>();
        for (ModuleStep s : Family.modules().steps(null)) order.add(s.name);
        int hal = order.indexOf("Hal");
        for (String hook : new String[] {"Probe", "Play6AdjustSession", "AmbientLight", "SpeakerMode", "Play6Peq", "LensWatcher",
                "Battery", "Play6AudioPath", "EyeGuard", "Play6Hdmi", "SetupEvents", "CecVendorWake", "ProjectorMenu.installInputs", "GmpfTvEvents", "AiScenePolicy"}) {
            assertWithMessage(hook).that(order).contains(hook);
            assertWithMessage(hook + " before the connection").that(order.indexOf(hook)).isLessThan(hal);
        }
        assertThat(order.indexOf("Play6AudioPath")).isLessThan(order.indexOf("SoundOutput"));
        for (String later : new String[] {"AndroidBoot", "RemotePairing", "setup hand-off", "Play6Sleep gate"}) assertWithMessage(later).that(order.indexOf(later)).isGreaterThan(hal);
        assertThat(order).containsNoDuplicates();
    }
}
