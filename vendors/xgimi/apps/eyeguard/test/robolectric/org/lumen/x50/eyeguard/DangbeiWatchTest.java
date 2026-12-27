// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Intent;
import android.content.pm.ApplicationInfo;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.GmpfHash;
import org.lumen.hal.HashRule;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/**
 * The whole app on a Dangbei S9 Ultra Max with its stock v6.9.26, as a dump of a unit has it: the detector and the start of the RS30, and an interface of the vendor
 * with an answer of its own. The first image for this projector knew the answer of the RS30 Flagships alone, told the vendor nothing and kept the picture off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, Stage.Clock.class, Vendor.Services.class})
public final class DangbeiWatchTest {
    private static final String PERSON = "sys.lumen.eyecard";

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
        vendor = Vendor.start(GmpfHash.DANGBEI);
        set("ro.lumen.device", "g0153");
        set("ro.boot.xgimi.modelname", "G0153");
        set("ro.xgimi.modelname", "G0153");
        set(HashRule.FIRMWARE_PROP, "v6.9.26");
        set("ro.boottime.xgimi_middle", "4477212332");
        set("init.svc_debug_pid.xgimi_middle", "468");
        set("init.svc.bootanim", "running");
        set("sys.lumen.nui", "bad:bin/nativeui");                               // the drawer of the stock is not needed: Lumen answers the vendor
        set("sys.lumen.nui_fifo", "ready");
        stage = new Stage(app);
    }

    @After
    public void nothingElseWasSentToTheVendor() {
        assertThat(Vendor.ALLOWED).containsAtLeastElementsIn(Set.copyOf(vendor.sent()));
        stage.over();
    }

    private static void set(String property, String value) { ShadowSystemProperties.override(property, value); }

    /** The app starts during the animation of the boot, which ends then. */
    private void boot() {
        App.start(app, App.fit());
        stage.run(8_000);
        set("init.svc.bootanim", "stopped");
        set("sys.boot_completed", "1");
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        stage.run(20_000);
    }

    private void shows(Class<?> window, long within) {
        assertWithMessage(window.getSimpleName() + " within " + within + " ms").that(stage.until(() -> window.isInstance(stage.front()), within)).isTrue();
    }

    @Test
    public void theVendorIsToldOfTheStartAndLooksForPeople() {
        boot();
        List<String> told = vendor.sent().stream().filter(c -> !c.startsWith(Vendor.DISPLAY) && !c.equals("ISystemManager 33")).collect(Collectors.toList());
        assertThat(told).containsExactly("ISystemManager 32(1)", "ISystemManager 36(1)", "IPowerManager 2(0)", "ISystemManager 32(2)", "IPowerManager 2(1)").inOrder();
        stage.later(600_000);
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
        assertThat(stage.starts).isEqualTo(0);
        set(PERSON, "1");
        shows(PersonActivity.class, 400);
        assertThat(stage.words()).isEqualTo(texts.get("lumen_eye_person"));
        set(PERSON, "0");
        shows(Stage.TheApp.class, 400);
    }

    /** The dump has the switch off in the store that the vendor shares with Lumen. It is the choice of the user, as on every model, and the menu of Lumen takes it back. */
    @Test
    public void aSwitchThatIsOffStaysOffUntilTheMenuOfLumenTurnsItOn() {
        vendor.eyeSwitch = false;
        boot();
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
        assertThat(stage.starts).isEqualTo(0);
        vendor.eyeSwitch = true;
        set(StockSwitch.PROP, "true");
        stage.run(5_000);
        set(PERSON, "1");
        shows(PersonActivity.class, 400);
    }

    /** The answer of the RS30 Flagships is not that of this firmware: nothing is sent, and nobody would look for people. */
    @Test
    public void anInterfaceThatIsNotTheOneOfItsFirmwareIsToldNothing() {
        vendor = Vendor.start(GmpfHash.RS30);
        App.start(app, App.fit());
        shows(CoverActivity.class, 3_000);
        set("init.svc.bootanim", "stopped");
        set("sys.boot_completed", "1");
        stage.run(12_000);
        assertThat(stage.words()).isEqualTo(texts.get("eye_firmware").replace("%1$s", "v6.9.26"));
        assertThat(vendor.sent()).isEmpty();
    }
}
