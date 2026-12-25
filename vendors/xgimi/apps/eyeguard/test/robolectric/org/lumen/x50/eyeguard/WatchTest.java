// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Intent;
import android.content.pm.ApplicationInfo;

import java.io.File;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.GmpfHash;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/**
 * The whole app on an RS30 Pro Flagship: Android starts it, a vendor service answers it, and the properties change as the
 * vendor, init and the fifo script change them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, Stage.Clock.class, Vendor.Services.class})
public final class WatchTest {
    private static final String PERSON = "sys.lumen.eyecard", VENDOR_PID = "init.svc_debug_pid.xgimi_middle";

    private Application app;
    private Stage stage;
    private Vendor vendor;
    private Map<String, String> texts;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        texts = AppTexts.of(new File(System.getProperty("eyeguard.res")), "strings.xml", "");
        texts.putAll(AppTexts.of(new File(System.getProperty("eye.res")), "lumen_eye_strings.xml", ""));
        NamedResources.texts(texts);
        app = RuntimeEnvironment.getApplication();
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_PERSISTENT;
        vendor = Vendor.start(GmpfHash.RS30);
        set("ro.lumen.device", "g0171");
        set("ro.boot.xgimi.modelname", "G0171");
        set("ro.boottime.xgimi_middle", "50000000");
        set(VENDOR_PID, "453");
        set("init.svc.bootanim", "stopped");
        set("sys.boot_completed", "1");
        set("sys.lumen.nui", "ok");
        set("sys.lumen.nui_fifo", "ready");
        stage = new Stage(app);
    }

    @After
    public void nothingElseWasSentToTheVendor() {
        assertThat(Vendor.ALLOWED).containsAtLeastElementsIn(Set.copyOf(vendor.sent()));
        stage.over();
    }

    private static void set(String property, String value) { ShadowSystemProperties.override(property, value); }

    /** The app from the start of its process until detection is armed and any first notice would be out. */
    private void boot() {
        App.start(app, App.fit());
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        stage.run(20_000);
        assertThat(vendor.bootAnim).isEqualTo(Handshake.BOOT_ANIM_STOPPED);
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
        assertThat(stage.starts).isEqualTo(0);
    }

    private void shows(Class<?> window, long within) {
        assertWithMessage(window.getSimpleName() + " within " + within + " ms").that(stage.until(() -> window.isInstance(stage.front()), within)).isTrue();
    }

    @Test
    public void aPersonNearTheLensIsToldAtOnceAndTheAppBelowGoesOn() {
        boot();
        set(PERSON, "1");
        shows(PersonActivity.class, 400);
        assertThat(stage.words()).isEqualTo(texts.get("lumen_eye_person"));
        stage.run(30_000);
        assertThat(stage.theAppRuns()).isTrue();
        assertThat(stage.starts).isEqualTo(1);
        set(PERSON, "0");
        shows(Stage.TheApp.class, 400);
        assertThat(stage.has(PersonActivity.class)).isFalse();
    }

    /** The other kind of detector: the light stays on, and its vendor wants a silhouette drawn. */
    @Test
    public void aPersonWhoseSilhouetteTheVendorWantsIsCoveredToo() {
        boot();
        set(PERSON, "clear");
        stage.run(5000);
        assertThat(stage.starts).isEqualTo(0);
        set(PERSON, "mask");
        shows(PersonActivity.class, 400);
        set(PERSON, "clear");
        shows(Stage.TheApp.class, 400);
    }

    @Test
    public void homeDuringAPersonBringsTheWindowBack() {
        boot();
        set(PERSON, "1");
        shows(PersonActivity.class, 400);
        stage.run(5000);
        stage.open(Stage.Home.class);
        shows(PersonActivity.class, 3000);
        set(PERSON, "0");
        shows(Stage.Home.class, 400);
        stage.run(10_000);
        assertThat(stage.front()).isInstanceOf(Stage.Home.class);
    }

    /** The vendor's control program is another one than at the start: nobody knows whether it still looks for people. */
    @Test
    public void whatIsNotGuardedIsCoveredWithItsReasonUntilItIsGuardedAgain() {
        boot();
        set(PERSON, "1");
        shows(PersonActivity.class, 400);
        set(VENDOR_PID, "999");
        shows(CoverActivity.class, 2000);
        stage.run(2000);
        assertThat(stage.words()).isEqualTo(String.format(texts.get("eye_blanked"), texts.get("eye_reason_restarted")));
        assertThat(stage.theAppRuns()).isFalse();
        assertThat(stage.has(PersonActivity.class)).isFalse();
        stage.open(Stage.Home.class);
        shows(CoverActivity.class, 4000);

        set(VENDOR_PID, "453");
        shows(PersonActivity.class, 5000);                                     // still somebody there
        assertThat(stage.has(CoverActivity.class)).isFalse();
        set(PERSON, "0");
        shows(Stage.Home.class, 400);
        stage.run(70_000);
        assertThat(stage.front()).isInstanceOf(Stage.Home.class);
    }

    /** Switched off by the user there is nothing to guard and nobody to tell, as on stock. */
    @Test
    public void switchedOffNothingIsCovered() {
        boot();
        set(PERSON, "1");
        shows(PersonActivity.class, 400);
        vendor.eyeSwitch = false;
        set(StockSwitch.PROP, "false");                                        // the menu writes it after the vendor's switch
        shows(Stage.TheApp.class, 3000);
        set(VENDOR_PID, "999");
        stage.run(30_000);
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
    }

    /** An image of this family on another projector: nothing there can guard, so nothing gives the picture back. */
    @Test
    public void onAnotherProjectorThePictureStaysCovered() {
        set("ro.boot.xgimi.modelname", "G0082");
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        shows(CoverActivity.class, 2000);
        assertThat(stage.words()).isEqualTo(texts.get("eye_foreign"));
        stage.open(Stage.Home.class);
        shows(CoverActivity.class, 4000);
        assertThat(vendor.sent()).isEmpty();
    }

    /** Any other image leaves the app idle. */
    @Test
    public void onAnotherImageItDoesNothing() {
        set("ro.lumen.device", "g0082");
        set("ro.boot.xgimi.modelname", "G0082");
        App.start(app, App.fit());
        set(PERSON, "1");
        stage.run(10_000);
        assertThat(stage.starts).isEqualTo(0);
    }
}
