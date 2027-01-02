// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.UserManager;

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
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowSystemProperties;

/**
 * The whole app on an X50 Ultra, which follows a person with a mask: a program of the vendor (hd_server2) looks for people, and the drawer of the stock
 * (nativeui) draws. Android starts the app, a vendor service answers it, and the properties change as the vendor and init change them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, Stage.Clock.class, Vendor.Services.class})
public final class X50WatchTest {
    private Application app;
    private Stage stage;
    private Vendor vendor;
    private Map<String, String> texts;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        texts = AppTexts.of(new File(System.getProperty("eyeguard.res")), "strings.xml", "");
        NamedResources.texts(texts);
        app = RuntimeEnvironment.getApplication();
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_PERSISTENT;
        vendor = Vendor.start(GmpfHash.X50);
        set("ro.lumen.device", "g0111");
        set("ro.boot.xgimi.modelname", "G0111");
        set("ro.boottime.xgimi_middle", "50000000");
        set("init.svc_debug_pid.xgimi_middle", "453");
        set("init.svc.bootanim", "stopped");
        set("sys.boot_completed", "1");
        set("sys.lumen.nui", "ok");
        drawer("running");
        stage = new Stage(app);
    }

    @After
    public void nothingElseWasSentToTheVendor() {
        assertThat(Vendor.ALLOWED).containsAtLeastElementsIn(Set.copyOf(vendor.sent()));
        stage.over();
    }

    private static void set(String property, String value) { ShadowSystemProperties.override(property, value); }

    private static void drawer(String state) { set("init.svc.nativeui", state); }

    /** init starts the detector of the vendor as this process, or it is gone ("" ). */
    private static void detector(String pid) {
        set("init.svc.hd_server2", pid.isEmpty() ? "stopped" : "running");
        set("init.svc_debug_pid.hd_server2", pid);
        if (!pid.isEmpty()) set("ro.boottime.hd_server2", "9000000000");
    }

    private void start() {
        App.start(app, App.fit());
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
    }

    /** The projector runs for minutes and guards. */
    private void runs() {
        detector("3059");
        start();
        stage.run(15_000);
        stage.later(600_000);
        pictureOn();
        assertThat(stage.starts).isEqualTo(0);
    }

    private void pictureOn() {
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
        assertThat(stage.theAppRuns()).isTrue();
    }

    private void covered(long within, String words) {
        assertWithMessage("covered within " + within + " ms").that(stage.until(() -> stage.front() instanceof CoverActivity, within)).isTrue();
        stage.run(1_000);
        assertThat(stage.words()).isEqualTo(words);
        assertThat(stage.theAppRuns()).isFalse();
    }

    private String because(String reason) { return String.format(texts.get("eye_blanked"), texts.get(reason)); }

    /** The user moves the switch in the menu, which tells the vendor first and writes the property then. */
    private void eyeProtection(boolean on) {
        vendor.eyeSwitch = on;
        set(StockSwitch.PROP, String.valueOf(on));
    }

    /** What it was told of the start: the questions for the switch and the mode left out. */
    private List<String> told() { return vendor.sent().stream().filter(c -> !c.startsWith(Vendor.DISPLAY)).collect(Collectors.toList()); }

    // ------------------------------------------------------------------ the boot
    /** Without these words in this order the vendor never starts to look for people. */
    @Test
    public void aBootTellsTheVendorWhatTheStockTellsAndThePictureStaysOn() {
        UserManager users = app.getSystemService(UserManager.class);
        shadowOf(users).setUserUnlocked(false);
        set("init.svc.bootanim", "running");
        set("sys.boot_completed", "");
        drawer("");
        App.start(app, App.fit());                                                 // before the first unlock
        stage.run(5_000);
        assertThat(told()).containsExactly("ISystemManager 33", "ISystemManager 32(1)", "ISystemManager 36(1)", "IPowerManager 2(0)").inOrder();
        detector("2949");
        drawer("running");
        stage.run(5_000);
        assertThat(told()).hasSize(4);
        set("init.svc.bootanim", "stopped");
        stage.run(3_000);
        assertThat(told().subList(4, told().size())).containsExactly("ISystemManager 32(2)");
        shadowOf(users).setUserUnlocked(true);
        set("sys.boot_completed", "1");
        start();
        stage.run(3_000);
        assertThat(told().subList(5, told().size())).containsExactly("IPowerManager 2(1)", "ISystemManager 33").inOrder();
        stage.run(30_000);
        stage.later(300_000);
        pictureOn();
        assertThat(stage.starts).isEqualTo(0);
        assertThat(told().stream().filter(c -> !c.equals("ISystemManager 33")).count()).isEqualTo(5);
        // what a problem report shows of it
        List<String> log = ShadowLog.getLogsForTag("LumenEye").stream().map(l -> l.msg).collect(Collectors.toList());
        assertThat(log).containsAtLeast("hal setBootAnimState(1) -> done", "hal goToBootCompleted(0) -> true", "hal setBootAnimState(2) -> done", "hal goToBootCompleted(1) -> true").inOrder();
    }

    /** It has arrived, so it is not sent again. The vendor knows it, and people are looked for. */
    @Test
    public void aSignalThatTheVendorAnswersWithAnErrorIsSentOnce() {
        vendor.errors.add(32);
        detector("2949");
        start();
        stage.run(20_000);
        assertThat(told()).containsExactly("ISystemManager 36(1)", "IPowerManager 2(0)", "ISystemManager 32(2)", "IPowerManager 2(1)", "ISystemManager 33").inOrder();
        pictureOn();
        assertThat(stage.starts).isEqualTo(0);
    }

    /** Signal, drawer and answer were right in one boot, but nobody looked for people. */
    @Test
    public void aDetectorThatNeverStartsCoversThePicture() {
        start();
        stage.run(28_000);
        pictureOn();
        covered(5_000, because("eye_reason_detector_missing"));
    }

    /** Another firmware, whose calls nobody has compared: it is told nothing, and nobody knows whether it looks for people. */
    @Test
    public void aVendorOfAnotherKindIsToldNothingAndThePictureIsCovered() {
        vendor = Vendor.start(GmpfHash.HB);
        set(HashRule.FIRMWARE_PROP, "v9.9.9");
        detector("2949");
        start();
        covered(3_000, null);
        stage.run(12_000);
        assertThat(stage.words()).isEqualTo(texts.get("eye_firmware").replace("%1$s", "v9.9.9"));      // a restart alone would not help
        assertThat(vendor.sent()).isEmpty();
    }

    @Test
    public void aSwitchThatCannotBeReadIsNoSwitchOff() {
        vendor.errors.add(62);
        detector("2949");
        set(StockSwitch.PROP, "false");
        start();
        stage.run(10_000);
        pictureOn();
        covered(5_000, because("eye_reason_no_answer"));
    }

    // ------------------------------------------------------------------ the detector
    /** The vendor starts it again by itself, and 12 s later the picture is there without a restart of the projector. */
    @Test
    public void aDetectorThatRestartsOnceGivesThePictureBackByItself() {
        runs();
        detector("26132");
        covered(2_500, texts.get("eye_blanked_restart"));
        assertThat(stage.until(() -> stage.front() instanceof Stage.TheApp, 16_000)).isTrue();
        stage.run(20_000);
        pictureOn();
        assertThat(stage.starts).isEqualTo(1);
    }

    /** Each time the picture was there again, so nobody has to restart the projector after the third time either. */
    @Test
    public void theThirdRestartInTenMinutesIsOneLikeTheFirst() {
        runs();
        for (int n = 1; n <= 3; n++) {
            detector("50" + n);
            covered(2_500, texts.get("eye_blanked_restart"));
            assertThat(stage.until(() -> stage.front() instanceof Stage.TheApp, 16_000)).isTrue();
            stage.run(5_000);
            pictureOn();
            assertThat(stage.starts).isEqualTo(n);
        }
    }

    /** It ends every 5 s. The cover stays all the time, and its words ask for a restart when nothing has come back for 42 s. */
    @Test
    public void aDetectorThatKeepsStoppingAsksForARestart() {
        runs();
        detector("501");
        covered(2_500, texts.get("eye_blanked_restart"));
        for (int pid = 502; pid <= 508; pid++) {
            stage.run(5_000);
            detector(String.valueOf(pid));
            assertWithMessage("" + pid).that(stage.words()).isEqualTo(texts.get("eye_blanked_restart"));
        }
        stage.run(5_000);
        detector("509");
        stage.run(5_000);
        detector("510");
        covered(50, because("eye_reason_detector_unsteady"));
        assertThat(stage.until(() -> stage.front() instanceof Stage.TheApp, 16_000)).isTrue();
        assertThat(stage.starts).isEqualTo(1);
    }

    // ------------------------------------------------------------------ the mask
    @Test
    public void withoutItsMaskTheFollowModeIsCovered() {
        runs();
        drawer("stopped");
        covered(3_500, String.format(texts.get("eye_blanked_mask"), texts.get("eye_reason_down")));
        drawer("running");
        assertThat(stage.until(() -> stage.front() instanceof Stage.TheApp, 4_000)).isTrue();
    }

    /** There the vendor turns the whole picture off for a person and needs no mask. */
    @Test
    public void theOtherModeNeedsNoMask() {
        vendor.mode = 1;
        runs();
        drawer("stopped");
        stage.run(20_000);
        pictureOn();
        assertThat(stage.starts).isEqualTo(0);
        assertThat(vendor.sent()).contains("IDisplayManager 127");
    }

    // ------------------------------------------------------------------ the switch of the user
    /** Off, the vendor stops its detector and its drawer. On again, it needs some seconds for both. */
    @Test
    public void theSwitchOfTheUserNeverTurnsThePictureOff() {
        set(StockSwitch.PROP, "true");
        runs();
        eyeProtection(false);
        stage.run(1_500);
        detector("");
        drawer("stopped");
        stage.run(20_000);
        stage.later(600_000);
        pictureOn();
        drawer("running");
        eyeProtection(true);
        stage.run(5_000);
        detector("9001");
        stage.run(20_000);
        pictureOn();
        assertThat(stage.starts).isEqualTo(0);
    }

    @Test
    public void switchedOnWithoutADetectorThePictureIsCovered() {
        set(StockSwitch.PROP, "true");
        runs();
        eyeProtection(false);
        stage.run(1_500);
        detector("");
        stage.run(5_000);
        eyeProtection(true);
        stage.run(40_000);
        pictureOn();
        covered(5_000, because("eye_reason_detector_unsteady"));
        eyeProtection(false);                                                      // the gear opens the switch over the cover
        assertThat(stage.until(() -> stage.front() instanceof Stage.TheApp, 5_000)).isTrue();
    }

    /** The property is that of one system, and the user has switched on in the other one since. */
    @Test
    public void anOldPropertyOfThisSystemSaysNothing() {
        set(StockSwitch.PROP, "false");
        runs();
        assertThat(vendor.sent()).contains("IDisplayManager 62");
    }
}
