// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.media.AudioManager;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.SleepSource;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.picture.PictureModes;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeCec;
import org.lumen.testkit.WordParcel;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** One sleep of an MT9681 projector from its first call to the wake: what the HDMI devices hear, what the vendor, and when it is a power off. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeVendor.class, WordParcel.class, AndroidCalls.Power.class})
public final class VendorSleepTest {
    private static final String LIMIT = "persist.xgimi.max_str_cnt", LIVE = "ro.gsid.image_running", HOT = "sys.xgimi.xrm.temperature_err", OTA = "xgimi.ota.update.onboot";
    /** The stock asks first whether something must stay reachable. */
    private static final List<String> READS = List.of("getPJlinkEnable", "getConsoleEnable", "getBootMode", "getConsoleType");
    private static final List<String> STR = List.of("goToSleep 0,0", "getScreenOnOff", "setScreenOnOff 0");

    private final Application app = RuntimeEnvironment.getApplication();
    private FakeCec cec;

    @Before public void anX50() {
        for (String[] p : new String[][] {{LIMIT, "15"}, {LIVE, "0"}, {HOT, "false"}, {OTA, "0"}}) ShadowSystemProperties.override(p[0], p[1]);
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0111");
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        FakeVendor.start(Stock.X50_V1338);
        FakeVendor.answers("getScreenOnOff", 1);
        cec = new FakeCec(app);
        SleepSource.setVendorPrepare(VendorSleep::beforeSleep);
        boot();
        AndroidCalls.reset();
    }

    @After public void over() {
        SleepSource.setVendorPrepare(null);
        ModelMenu.use(Map.of());
        shows(InputWindow.NONE);
        FakeVendor.gone();
        boot();
    }

    /** Nothing is left of the sleeps before. */
    private static void boot() {
        AppProcess.settle();
        Object boot = ReflectionHelpers.getStaticField(SleepRule.class, "BOOT");
        ReflectionHelpers.setField(boot, "mStrCount", 1);
        ReflectionHelpers.setField(boot, "mMax", null);
        SleepRule.woke();
        ReflectionHelpers.setStaticField(VendorSleep.class, "sPrepared", false);
        ReflectionHelpers.setStaticField(VendorSleep.class, "sPoweringOff", false);
    }

    private static void shows(int port) { ReflectionHelpers.setField(InputWindow.get(), "session", port); }

    /** What came to the vendor, once every thread has done its work. */
    private static List<String> asked() throws InterruptedException {
        AppProcess.settle();
        // the worker of the power actions has the same name, and never ends
        for (Thread t : Thread.getAllStackTraces().keySet()) if ("lumen-halt".equals(t.getName()) && !(t instanceof HandlerThread)) t.join(60_000);
        return FakeVendor.asked();
    }

    /** Android's part, without its times. */
    private static List<String> android() {
        List<String> out = new ArrayList<>();
        for (String c : AndroidCalls.calls()) out.add(c.substring(c.indexOf(' ') + 1));
        return out;
    }

    private void lumenSleeps() { SleepSource.goToSleep(app, PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0); }

    private static List<String> and(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    // ------------------------------------------------------------------ the order
    @Test public void theVendorSleepsBeforeAndroidAndOnlyOnce() throws Exception {
        lumenSleeps();
        assertThat(asked()).containsExactlyElementsIn(and(READS, STR)).inOrder();
        assertThat(android()).containsExactly("sleep " + PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON + " 0");
        VendorSleep.onScreenOff(app);
        assertThat(asked()).isEmpty();
    }

    /** A soundbar or adb puts Android to sleep: the vendor hears of it when the display goes off. */
    @Test public void aSleepThatLumenDidNotStart() throws Exception {
        VendorSleep.onScreenOff(app);
        assertThat(asked()).containsExactlyElementsIn(and(READS, STR)).inOrder();
    }

    @Test public void aLightThatIsOffAlreadyIsLeftAlone() throws Exception {
        FakeVendor.answers("getScreenOnOff", 0);
        lumenSleeps();
        assertThat(asked()).containsExactlyElementsIn(and(READS, List.of("goToSleep 0,0", "getScreenOnOff"))).inOrder();
    }

    /** As the stock, which goes to its home screen first: one message to the devices, and none of ours after it. */
    @Test public void theDevicesHearThatTheTvIsTheSourceAgain() {
        shows(1);
        lumenSleeps();
        assertThat(cec.taken()).containsExactly("select 0");
        shows(InputWindow.NONE);
        lumenSleeps();
        assertThat(cec.taken()).isEmpty();
        shows(1);
        cec.settings.put(FakeCec.CEC, 0);
        lumenSleeps();
        assertThat(cec.taken()).isEmpty();
    }

    @Test public void aVendorThatDoesNotAnswerHoldsNoSleepUp() {
        FakeVendor.gone();
        lumenSleeps();
        assertThat(android()).containsExactly("sleep " + PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON + " 0");
    }

    // ------------------------------------------------------------------ the limit of the stock
    private void isAPowerOff() throws Exception {
        assertThat(asked()).containsExactlyElementsIn(READS).inOrder();
        assertThat(VendorSleep.poweringOff()).isTrue();
        assertThat(android()).contains("shutdown userrequested");
    }

    @Test public void theLastSleepOfABootIsAPowerOffOnBothWays() throws Exception {
        ShadowSystemProperties.override(LIMIT, "1");
        SleepSource.beforeSleep(app);
        isAPowerOff();
        boot();
        VendorSleep.onScreenOff(app);
        isAPowerOff();
    }

    @Test public void theFifteenthSleepOfABootIsAPowerOff() throws Exception {
        for (int n = 1; n < 15; n++) {
            lumenSleeps();
            VendorSleep.onScreenOff(app);
            assertWithMessage("sleep " + n).that(asked()).contains("goToSleep 0,0");
            VendorSleep.onScreenOn(app);
            asked();
        }
        android();
        SleepSource.beforeSleep(app);
        isAPowerOff();
    }

    /** A power off would leave Lumen OS Live for the system of the vendor. */
    @Test public void lumenOsLiveSleeps() throws Exception {
        ShadowSystemProperties.override(LIMIT, "1");
        ShadowSystemProperties.override(LIVE, "1");
        lumenSleeps();
        assertThat(asked()).containsExactlyElementsIn(and(READS, STR)).inOrder();
        assertThat(VendorSleep.poweringOff()).isFalse();
    }

    /** Both steps of the stock, with the mode of a restart or of a power off, and nothing on a model whose stock nobody has read. */
    @Test public void beforeThePowerGoesTheVendorStopsItsParts() throws Exception {
        List<String> faults = new ArrayList<>();
        ModelMenu.use(ModelMenu.parse("G0111\ttraits\thalt_stop\nG0100\ttraits\taf_tips\n", PictureModes.parse("")));
        VendorSleep.halt(false, faults::add);
        assertThat(asked()).containsExactly("goToSleep 0,0", "goToSleep 0,1").inOrder();
        VendorSleep.halt(true, faults::add);
        assertThat(asked()).containsExactly("goToSleep 1,0", "goToSleep 1,1").inOrder();
        assertThat(faults).isEqualTo(Arrays.asList(null, null));
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0100");
        VendorSleep.halt(false, faults::add);
        assertThat(asked()).isEmpty();
        assertThat(faults.get(2)).contains("G0100");
    }

    // ------------------------------------------------------------------ a projector that must stay reachable
    /** Its network or its serial port still answers, so the chip stays awake. The limit does not count here. */
    @Test public void withTheRemoteControlOfAnInstallerOnlyTheLightGoes() throws Exception {
        ShadowSystemProperties.override(LIMIT, "1");
        int[][] flags = {                                                          // PJLink, the serial control, its kind, the boot mode, the light alone
                {1, 0, 0, 0, 1}, {0, 1, 2, 0, 1}, {0, 0, 0, 1, 1}, {0, 0, 0, 2, 1}, {1, 1, 2, 1, 1}, {0, 1, 0, 0, 0}, {0, 1, 1, 0, 0}, {0, 0, 2, 0, 0}};
        for (int[] f : flags) {
            boot();
            for (int i = 0; i < READS.size(); i++) FakeVendor.answers(READS.get(i), f[i == 2 ? 3 : i == 3 ? 2 : i]);
            SleepSource.beforeSleep(app);
            VendorSleep.onScreenOff(app);
            List<String> got = asked();
            String what = java.util.Arrays.toString(f) + " " + got;
            assertWithMessage(what).that(got.contains("goToSleep 4,2")).isEqualTo(f[4] == 1);
            assertWithMessage(what).that(got).doesNotContain("goToSleep 0,0");
            assertWithMessage(what).that(VendorSleep.poweringOff()).isEqualTo(f[4] == 0);
            VendorSleep.onScreenOn(app);
            assertWithMessage(what).that(asked().contains("wakeUp 2")).isEqualTo(f[4] == 1);
        }
    }

    @Test public void aHotProjectorAndOneWithAnUpdateSleepForReal() throws Exception {
        for (String[] p : new String[][] {{HOT, "true", "false"}, {OTA, "2", "0"}}) {
            boot();
            FakeVendor.answers("getPJlinkEnable", 1);
            ShadowSystemProperties.override(p[0], p[1]);
            lumenSleeps();
            assertWithMessage(p[0]).that(asked()).containsExactlyElementsIn(and(READS, STR)).inOrder();
            ShadowSystemProperties.override(p[0], p[2]);
        }
    }

    /** Woken within the seconds before the suspend: nothing has started the vendor again, so its light is given back. */
    @Test public void aWakeWithoutASuspendBringsTheLightBack() throws Exception {
        lumenSleeps();
        VendorSleep.onScreenOff(app);
        asked();
        FakeVendor.answers("getScreenOnOff", 0);
        FakeVendor.answers("getHumanDetectScreenOnOff", 1);
        VendorSleep.onScreenOn(app);
        assertThat(asked()).contains("setScreenOnOff 1");
    }

    /** Its process starts again just then: the projector stayed awake in the dark, and without a sound after the sleep with the light alone. */
    @Test public void aVendorThatDoesNotAnswerAtTheWakeIsAskedAgain() throws Exception {
        AudioManager sound = app.getSystemService(AudioManager.class);
        for (int lightAlone = 0; lightAlone < 2; lightAlone++) {
            boot();
            FakeVendor.answers("getPJlinkEnable", lightAlone);
            FakeVendor.answers("getScreenOnOff", 1);
            VendorSleep.onScreenOff(app);
            asked();
            assertThat(sound.isStreamMute(AudioManager.STREAM_MUSIC)).isEqualTo(lightAlone == 1);
            FakeVendor.answers("getScreenOnOff", 0);
            FakeVendor.answers("getHumanDetectScreenOnOff", 1);
            for (String call : new String[] {"wakeUp", "getScreenOnOff"}) FakeVendor.loses(call, true);
            VendorSleep.onScreenOn(app);
            AppProcess.run(3_000, 500);
            assertThat(asked()).doesNotContain("setScreenOnOff 1");
            assertThat(sound.isStreamMute(AudioManager.STREAM_MUSIC)).isFalse();
            for (String call : new String[] {"wakeUp", "getScreenOnOff"}) FakeVendor.loses(call, false);
            AppProcess.run(3_000, 500);
            List<String> got = asked();
            assertThat(got).contains("setScreenOnOff 1");
            assertThat(got.contains("wakeUp 2")).isEqualTo(lightAlone == 1);
            AppProcess.run(5_000, 500);
            assertWithMessage("once").that(asked()).isEmpty();
        }
    }

    @Test public void theNextSleepEndsTheTries() throws Exception {
        VendorSleep.onScreenOff(app);
        asked();
        FakeVendor.answers("getScreenOnOff", 0);
        FakeVendor.loses("getScreenOnOff", true);
        VendorSleep.onScreenOn(app);
        asked();
        VendorSleep.onScreenOff(app);
        FakeVendor.loses("getScreenOnOff", false);
        AppProcess.run(5_000, 500);
        assertThat(asked()).doesNotContain("setScreenOnOff 1");
    }
}
