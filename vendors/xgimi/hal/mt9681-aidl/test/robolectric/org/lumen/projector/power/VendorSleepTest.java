// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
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
import org.lumen.testkit.Disk;
import org.lumen.testkit.FakeCec;
import org.lumen.testkit.WordParcel;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPowerManager;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** One sleep of an MT9681 projector from its first call to the wake: what the HDMI devices hear, what the vendor, and when it is a power off. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeVendor.class, WordParcel.class, AndroidCalls.Power.class})
public final class VendorSleepTest {
    private static final String LIMIT = "persist.xgimi.max_str_cnt", LIVE = "ro.gsid.image_running", OTA = "xgimi.ota.update.onboot";
    /** The stock asks first whether something must stay reachable. */
    private static final List<String> READS = List.of("getPJlinkEnable", "getConsoleEnable", "getBootMode", "getConsoleType");
    private static final List<String> STR = List.of("goToSleep 0,0", "getScreenOnOff", "setScreenOnOff 0");

    private final Application app = RuntimeEnvironment.getApplication();
    private FakeCec cec;

    @Before public void anX50() {
        for (String[] p : new String[][] {{LIMIT, "15"}, {LIVE, "0"}, {OTA, "0"}}) ShadowSystemProperties.override(p[0], p[1]);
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
        ReflectionHelpers.setStaticField(SleepRule.class, "sEnd", null);
        SleepRule.woke();
        ReflectionHelpers.setStaticField(VendorSleep.class, "sPrepared", false);
        ReflectionHelpers.setStaticField(VendorSleep.class, "sPoweringOff", false);
        ReflectionHelpers.setStaticField(VendorSleep.class, "sOwed", 0);
    }

    private static void shows(int port) { ReflectionHelpers.setField(InputWindow.get(), "session", port); }

    /** What came to the vendor, once every thread has done its work. */
    private static List<String> asked() throws InterruptedException {
        AppProcess.settle();
        // the worker of the power actions has the same name, and never ends; that of a test with other shadows is a HandlerThread of another class loader
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if ("lumen-halt".equals(t.getName()) && !HandlerThread.class.getName().equals(t.getClass().getName())) t.join(60_000);
        }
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

    @Test public void aProjectorWithAnUpdateSleepsForReal() throws Exception {
        FakeVendor.answers("getPJlinkEnable", 1);
        ShadowSystemProperties.override(OTA, "2");
        lumenSleeps();
        assertThat(asked()).containsExactlyElementsIn(and(READS, STR)).inOrder();
    }

    /** Its end is on the way: neither a deep sleep nor one with the light alone may take its place, on both ways and in Lumen OS Live too. */
    @Test public void aHotProjectorTurnsOffInsteadOfItsSleep() throws Exception {
        ShadowSystemProperties.override(LIVE, "1");
        FakeVendor.answers("getPJlinkEnable", 1);
        SleepRule.noMoreSleep("too hot");
        SleepSource.beforeSleep(app);
        isAPowerOff();
        boot();
        SleepRule.noMoreSleep("too hot");
        VendorSleep.onScreenOff(app);
        isAPowerOff();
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

    // ------------------------------------------------------------------ what a sleep with the light alone owes
    private final Disk disk = new Disk(app);

    private SharedPreferences marks() { return disk.createDeviceProtectedStorageContext().getSharedPreferences("lumen_sleep", Context.MODE_PRIVATE); }

    private boolean muted() { return app.getSystemService(AudioManager.class).isStreamMute(AudioManager.STREAM_MUSIC); }

    private static String heard() { return String.join("\n", AndroidCalls.calls()); }

    /** The light goes, the CPU stays up. */
    private void lightAlone() throws Exception {
        FakeVendor.answers("getPJlinkEnable", 1);
        FakeVendor.answers("getScreenOnOff", 1);
        AndroidCalls.reset();
        VendorSleep.onScreenOff(disk);
        assertThat(asked()).contains("goToSleep 4,2");
        FakeVendor.answers("getScreenOnOff", 0);
        FakeVendor.answers("getHumanDetectScreenOnOff", 1);
    }

    @Test @Config(shadows = {AndroidCalls.Lock.class, AndroidCalls.Sound.class})
    public void whatItOwesIsOnTheDiskAndGoesWithTheWake() throws Exception {
        lightAlone();
        assertThat(muted()).isTrue();
        disk.powerCut();
        assertThat(marks().getBoolean("light_standby", false)).isTrue();
        VendorSleep.onScreenOn(disk);
        assertThat(asked()).containsAtLeast("wakeUp 2", "setScreenOnOff 1").inOrder();
        assertThat(muted()).isFalse();
        assertThat(heard()).contains("let go lumen:x50lightstandby");
        disk.powerCut();
        assertThat(marks().contains("light_standby")).isFalse();
    }

    /** Nobody would unmute it after a crash. The player is paused in its place, and the light goes off and comes back as ever. */
    @Test @Config(shadows = {AndroidCalls.Lock.class, AndroidCalls.Sound.class})
    public void withoutItsMarkNothingIsMuted() throws Exception {
        shadowOf(app.getSystemService(AudioManager.class)).setIsMusicActive(true);
        disk.full(true);
        lightAlone();
        assertThat(muted()).isFalse();
        String sleep = heard();
        assertThat(sleep).contains("media key 127");
        assertThat(sleep).doesNotContain("mute");
        VendorSleep.onScreenOn(disk);
        assertThat(asked()).containsAtLeast("wakeUp 2", "setScreenOnOff 1").inOrder();
        String wake = heard();
        assertThat(wake).contains("let go lumen:x50lightstandby");
        assertThat(wake).doesNotContain("mute");
    }

    @Test @Config(shadows = {AndroidCalls.Lock.class, AndroidCalls.Sound.class})
    public void aDiskThatAnswersTooLateHoldsNoSleepUp() throws Exception {
        disk.late();
        lightAlone();
        assertThat(muted()).isFalse();
        disk.powerCut();
        assertThat(marks().contains("light_standby")).isFalse();
    }

    /** The lock stayed for ever, and the projector never slept again. */
    @Test @Config(shadows = {AndroidCalls.Lock.class, AndroidCalls.Sound.class})
    public void aSoundThatDoesNotComeBackHoldsNoLockAndStaysOwed() throws Exception {
        lightAlone();
        heard();
        AndroidCalls.soundFails = true;
        VendorSleep.onScreenOn(disk);
        asked();
        assertThat(heard()).contains("let go lumen:x50lightstandby");
        assertThat(marks().getBoolean("light_standby", false)).isTrue();
        AndroidCalls.soundFails = false;
        VendorSleep.onScreenOn(disk);
        assertWithMessage("the vendor is awake already").that(asked()).doesNotContain("wakeUp 2");
        assertThat(muted()).isFalse();
        assertThat(marks().contains("light_standby")).isFalse();
    }

    /** The app started again when the display was on already: nobody told it of the wake. */
    @Test @Config(shadows = {AndroidCalls.Lock.class, AndroidCalls.Sound.class})
    public void theNextStartGivesBackWhatIsLeft() throws Exception {
        ShadowPowerManager power = shadowOf(app.getSystemService(PowerManager.class));
        lightAlone();
        boot();
        power.turnScreenOn(false);
        VendorSleep.onStart(disk);
        assertWithMessage("still asleep").that(asked()).isEmpty();
        assertThat(muted()).isTrue();
        power.turnScreenOn(true);
        VendorSleep.onStart(disk);
        assertThat(asked()).contains("wakeUp 2");
        assertThat(muted()).isFalse();
        VendorSleep.onStart(disk);
        assertThat(asked()).isEmpty();
    }

    /** After a power cut the vendor is awake by itself, and only the sound is owed. */
    @Test @Config(shadows = {AndroidCalls.Lock.class, AndroidCalls.Sound.class})
    public void theNextBootGivesTheSoundAloneBack() throws Exception {
        lightAlone();
        disk.powerCut();
        boot();
        marks().edit().putString("light_standby_boot", "the boot before").commit();
        VendorSleep.onStart(disk);
        assertThat(asked()).doesNotContain("wakeUp 2");
        assertThat(muted()).isFalse();
        assertThat(marks().contains("light_standby")).isFalse();
    }

    /** The vendor did not take the sleep: the CPU is let go, and the suspend takes the light down. */
    @Test @Config(shadows = {AndroidCalls.Lock.class, AndroidCalls.Sound.class})
    public void aSleepThatTheVendorDidNotTakeHoldsNoLock() throws Exception {
        FakeVendor.answers("getPJlinkEnable", 1);
        FakeVendor.loses("goToSleep", true);
        AndroidCalls.reset();
        VendorSleep.onScreenOff(disk);
        asked();
        FakeVendor.loses("goToSleep", false);
        assertThat(heard()).containsMatch("hold lumen:x50lightstandby(?s:.*)let go lumen:x50lightstandby");
        assertThat(muted()).isFalse();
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
