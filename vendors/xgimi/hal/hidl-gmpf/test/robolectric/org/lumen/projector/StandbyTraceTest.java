// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.power.MotionHold;
import org.lumen.projector.power.OtaStateReceiver;
import org.lumen.projector.power.PowerPolicy;
import org.lumen.projector.power.SleepRule;
import org.lumen.projector.power.StandbyActivity;
import org.lumen.projector.power.StandbyController;
import org.lumen.projector.power.StandbyState;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.AudioDeviceInfoBuilder;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowPowerManager;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The standby of the gmpf projectors, recorded: what Android and the vendor are asked, in which order and when, from the
 * light going off to the wake, the sleep or the power off. The order is proven on projectors: a line that changes here
 * changes when the light goes off and on.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, FakeHwBinder.class, FakeHwParcel.class,
        StandbyTraceTest.Screen.class, AndroidCalls.Lock.class, AndroidCalls.Sound.class}, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class StandbyTraceTest {
    /** Android's power service, which may give no answer about the display. */
    @Implements(PowerManager.class)
    public static class Screen extends AndroidCalls.Power {
        static boolean silent;

        @Implementation @Override protected boolean isInteractive() {
            if (silent) throw new IllegalStateException("no answer");
            return super.isInteractive();
        }
    }

    private static final String USB = "android.hardware.usb.action.USB_STATE";
    /** Light, eye light, motion triggers, the vendor's own sleep step. */
    private static final List<String> LIGHT = Arrays.asList("195", "196", "147", "148", "585", "586", "587", "588", "241");
    private static final long FRAME_MS = 20;
    private static final AppProcess PROCESS = new AppProcess(classes());

    private Disk disk;
    private Context app;

    private static Class<?>[] classes() {
        List<Class<?>> out = new ArrayList<>();
        for (String c : new String[] {"HalController", "Hal", "Ui", "power.StandbyController", "power.SleepEntry", "power.StandbyLocks", "power.StandbyWatch",
                "power.StandbyDeadline", "power.PowerOff", "power.StandbyState", "power.PowerMarks",
                "power.QuietSession", "power.MotionHold", "power.BootDark", "power.PowerPolicy", "power.LampControl", "power.VendorSleep",
                "power.StrGate", "power.UpdateBusy", "power.StandbyActivity", "power.WakeCurtain", "power.PowerActions", "power.PowerKey", "power.PowerUi", "power.TimerLamp",
                "power.SleepTimer", "power.TimerFade", "panel.LampOffHost", "cec.CecVendorWake", "cec.HdmiWake", "eye.EyeGuard", "ui.Notify"}) {
            try {
                out.add(Class.forName("org.lumen.projector." + c));
            } catch (ClassNotFoundException e) {
                throw new AssertionError(e);
            }
        }
        return out.toArray(new Class<?>[0]);
    }

    @After public void theProcessEnds() { PROCESS.end(); }

    @Before public void projector() {
        PROCESS.end();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MS));
        ShadowProcess.setPid(4321);
        NamedResources.use(R.class);
        AndroidCalls.reset();
        disk = new Disk(RuntimeEnvironment.getApplication());
        app = new AndroidCalls.App(disk);
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        ShadowSystemProperties.override("sys.boot_completed", "1");
        ShadowSystemProperties.override("vendor.xgimi.ledOn", "true");
        ShadowSystemProperties.override("init.svc.bootanim", "stopped");
        Vendor.reset();
        Vendor.keeps(195, 196);
        Vendor.keeps(585, 586);
        Vendor.keeps(587, 588);
        for (String on : new String[] {"196", "586", "588", "147"}) Vendor.ANSWERS.put(on, 1);
        usb(false);
        Screen.silent = false;
        display(true);
        shadowOf(app.getSystemService(AudioManager.class)).setIsMusicActive(true);
        sleepsLeft(15);
        try {
            ReflectionHelpers.callStaticMethod(Class.forName("org.lumen.projector.power.VendorSleep"), "onWake");      // the sleep of another test
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
        start();
    }

    /** The app's process starts, also again within a boot. */
    private void start() {
        PROCESS.end();
        Hal.CONNECT_LISTENERS.clear();
        Hal.LISTENERS.clear();
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
        Vendor.DEATHS.clear();
        HalController.get(app).start();
        AppProcess.settle();
        began();
        PowerPolicy.install(app);
        AppProcess.settle();
    }

    /** The times of both records count from now. */
    private static void began() {
        Vendor.calls();
        Vendor.began();
        AndroidCalls.calls();
        AndroidCalls.began();
    }

    private static void usb(boolean host) {
        RuntimeEnvironment.getApplication().sendStickyBroadcast(new Intent(USB).putExtra("connected", host).putExtra("configured", host));
    }

    private void display(boolean on) { ((ShadowPowerManager) shadowOf(app.getSystemService(PowerManager.class))).turnScreenOn(on); }

    private void enter(String why) { assertThat(StandbyController.enter(app, why)).isTrue(); }

    private void exit() { StandbyController.exit("power key"); }

    /** The display goes off or on, as Android tells the app. */
    private void screen(boolean on) {
        display(on);
        if (on) PowerPolicy.onScreenOn(app);
        else PowerPolicy.onScreenOff(app);
    }

    private static void run(long ms) { AppProcess.run(ms, ms <= 1_000 ? FRAME_MS : ms <= 60_000 ? 100 : 1_000); }

    /** The windows are drawn and the answers of the vendor are there. */
    private static void soon() { run(5 * FRAME_MS); }

    /** What the vendor was asked about the light since the last look. */
    private static List<String> light() {
        List<String> out = new ArrayList<>();
        for (String c : Vendor.calls()) if (LIGHT.contains(c.replaceAll("^\\d+ |\\(.*", ""))) out.add(c);
        return out;
    }

    private SharedPreferences marks() { return app.getSharedPreferences("lumen_power", Context.MODE_PRIVATE); }

    private void blackScreenInFront() { ReflectionHelpers.setStaticField(StandbyActivity.class, "sResumed", true); }

    /** The standby with a computer on the USB cable: the light is off, Android stays awake. */
    private void standbyWithUsbHost() {
        usb(true);
        soon();
        began();
        enter("power key");
        blackScreenInFront();
        soon();
    }

    /** Android goes down, whoever asked for it: the vendor gets both steps of the stock, once. */
    private List<String> goesDown(String requested) {
        ShadowSystemProperties.override("sys.shutdown.requested", requested);
        began();
        RuntimeEnvironment.getApplication().sendOrderedBroadcast(new Intent(Intent.ACTION_SHUTDOWN), null);
        run(1_000);
        List<String> out = new ArrayList<>();
        for (String c : Vendor.calls()) if (c.contains(" 241(")) out.add(c.substring(c.indexOf(' ') + 1));
        return out;
    }

    @Test public void theVendorStopsItsPartsBeforeAPowerOff() { assertThat(goesDown("0userrequested")).containsExactly("241(0, 0)", "241(0, 1)").inOrder(); }

    @Test public void theVendorStopsItsPartsBeforeARestart() { assertThat(goesDown("1lumen-ota")).containsExactly("241(1, 0)", "241(1, 1)").inOrder(); }

    @Test public void aUsbHostKeepsTheLampOnlyStandby() {
        standbyWithUsbHost();
        assertThat(StandbyState.isActive()).isTrue();
        assertThat(AndroidCalls.calls()).containsExactly("0 user activity", "0 hold z9x:standby", "0 hold z9x:quickwake", "0 window StandbyActivity",
                "0 media key 127", "0 focus", "0 broadcast STANDBY_CHANGED standby=true", "20 mute").inOrder();
        assertThat(light()).containsExactly("0 586()", "0 588()", "0 585(0)", "0 587(0)", "0 196()", "0 195(0)").inOrder();
    }

    @Test public void theWatchdogOfTheLampOnlyStandby() {
        standbyWithUsbHost();
        began();
        run(16_000);
        assertThat(light()).containsExactly("4800 196()", "15000 196()").inOrder();
        assertThat(AndroidCalls.calls()).containsExactly("4900 media key 127");
    }

    @Test public void aKeyEndsTheLampOnlyStandby() {
        standbyWithUsbHost();
        run(1_000);
        began();
        exit();
        assertThat(StandbyState.isActive()).isFalse();
        run(3_000);
        assertThat(AndroidCalls.calls()).containsExactly("0 focus back", "0 unmute", "0 let go z9x:quickwake", "0 user activity",
                "0 let go z9x:standby", "0 broadcast STANDBY_CHANGED standby=false").inOrder();
        assertThat(light()).containsExactly("0 196()", "0 147()", "0 195(1)", "1500 585(1)", "1500 587(1)").inOrder();
        assertThat(marks().getString("pw_state", "")).isEqualTo("active");
        assertThat(marks().getInt("pw_move_off", -1)).isEqualTo(0);
        assertThat(marks().getBoolean("pw_music_muted", true)).isFalse();
    }

    @Test public void withoutABlockerAndroidSleepsOnceTheLightIsOff() {
        began();
        enter("sleep timer");
        soon();
        assertThat(AndroidCalls.calls()).containsExactly("0 user activity", "0 hold z9x:standby", "0 hold z9x:quickwake", "0 window StandbyActivity",
                "0 media key 127", "0 focus", "0 broadcast STANDBY_CHANGED standby=true", "20 mute", "20 hold lumen:strprepare for 10000",
                "20 let go lumen:strprepare", "20 sleep 4 0").inOrder();
        assertThat(light()).containsExactly("0 586()", "0 588()", "0 585(0)", "0 587(0)", "0 196()", "0 195(0)", "20 241(0, 0)",
                "20 196()").inOrder();
        assertThat(marks().getString("pw_state", "")).isEqualTo("sleep");
        screen(false);
        soon();
        assertThat(StandbyState.isActive()).isFalse();
        assertThat(AndroidCalls.calls()).containsExactly("100 focus back", "100 let go z9x:standby", "100 broadcast STANDBY_CHANGED standby=false",
                "100 let go z9x:quickwake").inOrder();
        assertThat(light()).isEmpty();
        run(1_000);
        began();
        screen(true);
        run(3_000);
        assertThat(AndroidCalls.calls()).containsExactly("0 unmute");
        assertThat(light()).containsExactly("400 196()", "400 147()", "400 195(1)", "1500 585(1)", "1500 587(1)").inOrder();
    }

    @Test public void theFourthTimeTheLightComesBackWithinAnHourIsAPowerOff() {
        standbyWithUsbHost();
        began();
        for (int i = 0; i < 4; i++) {
            Vendor.ANSWERS.put("196", 1);
            run(15_000);
        }
        run(1_000);
        assertThat(light()).containsExactly("4800 196()", "15000 196()", "15000 195(0)", "30000 196()", "30000 195(0)", "45000 196()", "45000 195(0)",
                "60000 196()", "60000 195(0)").inOrder();
        assertThat(AndroidCalls.calls()).containsExactly("4900 media key 127", "60000 shutdown userrequested").inOrder();
        assertThat(StandbyState.shutdownInFlight()).isTrue();
        exit();
        assertThat(StandbyState.isActive()).isTrue();
        assertThat(marks().getString("pw_state", "")).isEqualTo("off");
    }

    @Test public void aHotProjectorPowersOff() {
        standbyWithUsbHost();
        began();
        AndroidCalls.thermal(PowerManager.THERMAL_STATUS_MODERATE);
        soon();
        assertThat(AndroidCalls.calls()).isEmpty();
        began();
        AndroidCalls.thermal(PowerManager.THERMAL_STATUS_SEVERE);
        soon();
        assertThat(AndroidCalls.calls()).containsExactly("0 shutdown userrequested");
    }

    @Test public void aPowerOffThatDoesNotComeIsAskedForAgain() {
        standbyWithUsbHost();
        AndroidCalls.shutdownFails = true;
        began();
        AndroidCalls.thermal(PowerManager.THERMAL_STATUS_SEVERE);
        soon();
        run(15 * 60_000);
        List<String> asked = new ArrayList<>();
        for (String c : AndroidCalls.calls()) if (c.contains("shutdown")) asked.add(c);
        assertThat(asked).containsExactly("0 shutdown userrequested refused", "30100 shutdown userrequested refused",
                "60100 shutdown userrequested refused", "90100 shutdown userrequested refused").inOrder();
    }

    @Test public void aLightThatDoesNotGoOffIsAPowerOffAfterAMinute() {
        Vendor.keeps(195, 0);
        Vendor.lose("196()", 1_000);
        standbyWithUsbHost();
        run(70_000);
        assertThat(AndroidCalls.calls()).containsExactly("0 user activity", "0 hold z9x:standby", "0 hold z9x:quickwake", "0 window StandbyActivity",
                "0 media key 127", "0 focus", "0 broadcast STANDBY_CHANGED standby=true", "20 mute", "5100 media key 127",
                "62100 shutdown userrequested").inOrder();
    }

    @Test public void aSoundbarIsMutedWithoutATouchOfItsOwnMute() {
        ((ShadowAudioManager) shadowOf(app.getSystemService(AudioManager.class))).setOutputDevices(
                Arrays.asList(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_HDMI_EARC).build()));
        standbyWithUsbHost();
        assertThat(sound(AndroidCalls.calls())).containsExactly("0 media key 127", "0 focus", "20 master mute on").inOrder();
        assertThat(marks().getBoolean("pw_master_muted", false)).isTrue();
        began();
        exit();
        soon();
        assertThat(sound(AndroidCalls.calls())).containsExactly("0 focus back", "0 master mute off").inOrder();
        assertThat(marks().getBoolean("pw_master_muted", true)).isFalse();
    }

    /** The calls about the sound. The mute comes with the first frame behind the black window, which holds the answer of the disk back so long. */
    private static List<String> sound(List<String> calls) {
        List<String> out = new ArrayList<>();
        for (String c : calls) if (c.matches(".*(mute|focus|media key).*")) out.add(c);
        return out;
    }

    @Test public void aMuteOfTheUserStays() {
        app.getSystemService(AudioManager.class).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
        standbyWithUsbHost();
        exit();
        soon();
        assertThat(sound(AndroidCalls.calls())).containsExactly("0 media key 127", "0 focus", "100 focus back").inOrder();
    }

    @Test public void aPlayerThatTakesTheSoundIsPausedAndLosesItAgain() {
        standbyWithUsbHost();
        run(6_000);
        began();
        ShadowAudioManager audio = shadowOf(app.getSystemService(AudioManager.class));
        audio.getLastAudioFocusRequest().listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
        app.getSystemService(AudioManager.class).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
        RuntimeEnvironment.getApplication().sendBroadcast(new Intent("android.media.STREAM_MUTE_CHANGED_ACTION")
                .putExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", AudioManager.STREAM_MUSIC));
        run(2_000);
        assertThat(sound(AndroidCalls.calls())).containsExactly("0 media key 127", "0 unmute", "0 mute", "1000 focus").inOrder();
    }

    @Test public void anAppThatStartsAgainInTheStandbyGoesBackToIt() {
        standbyWithUsbHost();
        run(1_000);
        start();
        assertThat(StandbyState.isActive()).isTrue();
        assertThat(AndroidCalls.calls()).containsExactly("0 user activity", "0 hold z9x:standby", "0 hold z9x:quickwake", "0 window StandbyActivity",
                "0 media key 127", "0 mute", "0 focus", "0 broadcast STANDBY_CHANGED standby=true").inOrder();
        assertThat(light()).containsExactly("0 586()", "0 588()", "0 196()").inOrder();
        began();
        exit();
        run(3_000);
        assertThat(sound(AndroidCalls.calls())).containsExactly("0 focus back", "0 unmute").inOrder();
        assertThat(light()).containsExactly("0 196()", "0 147()", "0 195(1)", "1500 585(1)", "1500 587(1)").inOrder();
    }

    /** Autofocus after moving that the user sets while a standby still owes the old value: the user's word stays. */
    @Test public void aTriggerThatTheUserSetIsNotGivenBack() {
        standbyWithUsbHost();
        exit();
        MotionHold.userSetFocus();
        run(3_000);
        assertThat(light()).contains("1600 585(1)");
        assertThat(marks().getInt("pw_move_off", -1)).isEqualTo(0);
    }

    @Test public void aKeystoneThatTheUserSetIsNotGivenBack() {
        standbyWithUsbHost();
        exit();
        MotionHold.userSetKeystone();
        run(3_000);
        assertThat(light()).containsNoneOf("1500 585(1)", "1600 585(1)");
        assertThat(marks().getInt("pw_move_off", -1)).isEqualTo(0);
    }

    /** The vendor keeps its switches over a power cut: whoever pulls the plug now has them back at the next start. */
    @Test public void aTriggerIsMarkedBeforeItGoesOff() {
        int[] marked = new int[1];
        Vendor.during("585(0)", () -> marked[0] = marks().getInt("pw_move_off", 0));
        standbyWithUsbHost();
        assertThat(marked[0]).isEqualTo(3);
    }

    @Test public void aTriggerThatTheVendorDidNotTakeBackIsSentAgain() {
        standbyWithUsbHost();
        Vendor.lose("585(1)", 2);
        exit();
        run(3_000);
        assertThat(marks().getInt("pw_move_off", -1)).isEqualTo(1);
        run(11_000);
        assertThat(marks().getInt("pw_move_off", -1)).isEqualTo(0);
        assertThat(Vendor.answer("586")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ the marks and their disk
    private boolean muted() { return app.getSystemService(AudioManager.class).isStreamMute(AudioManager.STREAM_MUSIC); }

    private static boolean triggersWritten(List<String> light) { return light.stream().anyMatch(c -> c.contains(" 585(") || c.contains(" 587(")); }

    /** Nobody would give it back after a power cut: the sound is not muted and the triggers stay on. The light goes off all the same. */
    @Test public void withoutAMarkTheStandbyTakesNothingThatHasToComeBack() {
        disk.full(true);
        standbyWithUsbHost();
        assertThat(sound(AndroidCalls.calls())).containsExactly("0 media key 127", "0 focus").inOrder();
        assertThat(muted()).isFalse();
        assertThat(light()).containsExactly("0 586()", "0 588()", "0 196()", "0 195(0)").inOrder();
        began();
        exit();
        run(3_000);
        assertThat(sound(AndroidCalls.calls())).containsExactly("0 focus back");
        assertThat(triggersWritten(light())).isFalse();
        disk.full(false);
        run(31_000);
        disk.powerCut();
        assertThat(marks().getBoolean("pw_music_muted", false)).isFalse();
        assertThat(marks().getInt("pw_move_off", 0)).isEqualTo(0);
    }

    @Test public void withoutAMarkASoundbarIsNotMuted() {
        ((ShadowAudioManager) shadowOf(app.getSystemService(AudioManager.class))).setOutputDevices(
                Arrays.asList(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_HDMI_EARC).build()));
        disk.full(true);
        standbyWithUsbHost();
        assertThat(AndroidCalls.masterMuted()).isFalse();
        assertThat(marks().getBoolean("pw_master_muted", false)).isFalse();
    }

    /** The light of the standby waits behind the triggers, so they do not wait for ever. A mark that comes later owes nothing. */
    @Test public void aDiskThatAnswersTooLateIsNotWaitedFor() {
        disk.late();
        standbyWithUsbHost();
        run(1_000);
        List<String> light = light();
        assertThat(triggersWritten(light)).isFalse();
        assertThat(light.stream().anyMatch(c -> c.endsWith(" 195(0)"))).isTrue();
        disk.powerCut();
        assertThat(marks().getInt("pw_move_off", 0)).isEqualTo(0);
    }

    /** What is off by now is on the disk, not only in the memory of the app. */
    @Test public void afterAPowerCutTheNextBootGivesEverythingBack() {
        standbyWithUsbHost();
        assertThat(muted()).isTrue();
        disk.powerCut();
        Vendor.ANSWERS.put("196", 1);                            // a boot lights the lamp
        marks().edit().putString("pw_boot", "the boot before").commit();
        start();
        run(3_000);
        assertThat(muted()).isFalse();
        assertThat(light()).containsExactly("1500 585(1)", "1500 587(1)").inOrder();
        disk.powerCut();
        assertThat(marks().getBoolean("pw_music_muted", true)).isFalse();
        assertThat(marks().getInt("pw_move_off", -1)).isEqualTo(0);
    }

    /** The end of the standby is not on the disk: everything is given back once more, which changes nothing. */
    @Test public void aMarkThatTheDiskDidNotLetGoIsHarmless() {
        standbyWithUsbHost();
        disk.full(true);
        exit();
        run(3_000);
        assertThat(muted()).isFalse();
        disk.powerCut();
        disk.full(false);
        assertThat(marks().getInt("pw_move_off", -1)).isEqualTo(3);
        marks().edit().putString("pw_boot", "the boot before").commit();
        start();
        run(3_000);
        assertThat(muted()).isFalse();
        assertThat(Vendor.answer("586")).isEqualTo(1);
        assertThat(Vendor.answer("588")).isEqualTo(1);
        disk.powerCut();
        assertThat(marks().getInt("pw_move_off", -1)).isEqualTo(0);
    }

    /** Else the projector would never sleep again, and nobody would hear why. */
    @Test public void aSoundThatDoesNotComeBackHoldsNoLock() {
        standbyWithUsbHost();
        began();
        AndroidCalls.soundFails = true;
        exit();
        soon();
        assertThat(AndroidCalls.calls()).containsAtLeast("0 unmute refused", "0 let go z9x:quickwake", "0 let go z9x:standby").inOrder();
        assertThat(marks().getBoolean("pw_music_muted", false)).isTrue();
        AndroidCalls.soundFails = false;
        start();
        assertThat(muted()).isFalse();
        assertThat(marks().getBoolean("pw_music_muted", true)).isFalse();
    }

    /** Uncounted, every boot would switch itself off again, and nobody could turn the projector on. */
    @Test public void aResetThatCannotBeCountedStaysOn() {
        resetInTheStandby();
        began();
        disk.full(true);
        StandbyController.onBootCompleted(app);
        run(2_000);
        assertThat(told("shutdown")).isEmpty();
        assertThat(StandbyState.isActive()).isFalse();
    }

    /** The next boot would not know that it has to be dark: the projector sleeps, and the update waits for another restart. */
    @Test public void withoutTheMarkOfTheDarkBootNoUpdateRestartsInPlaceOfTheSleep() {
        update(true);
        began();
        disk.full(true);
        enter("power key");
        soon();
        assertThat(told("reboot")).isEmpty();
        assertThat(told("sleep ")).hasSize(1);
    }

    @Test public void aSleepThatLumenDidNotStart() {
        began();
        screen(false);
        run(1_000);
        assertThat(AndroidCalls.calls()).containsExactly("0 hold z9x:sleepprep for 10000", "20 hold lumen:strprepare for 10000",
                "20 let go z9x:sleepprep", "20 let go lumen:strprepare").inOrder();
        assertThat(light()).containsExactly("0 196()", "0 195(0)", "20 241(0, 0)", "20 196()").inOrder();
        screen(true);
        soon();
        usb(true);
        run(1_000);
        began();
        screen(false);
        run(1_000);
        assertThat(AndroidCalls.calls()).containsExactly("0 hold z9x:quickwake");
        usb(false);
        run(16_000);
        assertThat(AndroidCalls.calls()).containsExactly("1000 hold lumen:strprepare for 10000", "1000 let go z9x:quickwake",
                "1000 let go lumen:strprepare").inOrder();
        assertThat(light()).containsExactly("0 196()", "0 195(0)", "1000 241(0, 0)", "1000 196()", "2900 196()").inOrder();
    }

    /** Nobody knows whether the display is on: the light may go off, never on, and the motors stay as they are. */
    @Test public void aDisplayThatCannotBeReadGetsNoLight() {
        Screen.silent = true;
        began();
        PowerPolicy.onScreenOff(app);
        run(1_000);
        assertThat(light()).containsExactly("0 196()", "0 195(0)").inOrder();
        assertWithMessage("no sleep step and no power off on a guess").that(told("shutdown")).isEmpty();
        PowerPolicy.onScreenOn(app);
        run(10_000);
        assertThat(light()).containsExactly("5000 196()");                 // the diagnostics look once after the start
        Screen.silent = false;
        screen(false);
        run(1_000);
        screen(true);
        run(3_000);
        assertThat(light()).contains("12400 195(1)");
    }

    /** The end of the standby window is on the clock of the boot, so a network that sets the time moves nothing. */
    @Test public void theStandbyWindowGoesOnAfterARestartOfTheApp() {
        ShadowSystemProperties.override("persist.lumen.allow_str", "0");
        long at = SystemClock.elapsedRealtime() + 30 * 60_000;
        enter("power key");
        soon();
        assertThat(marks().getLong("pw_deadline_elapsed", -1)).isEqualTo(at);
        run(20 * 60_000);
        start();
        began();
        heard.clear();
        run(9 * 60_000);
        assertThat(told("shutdown")).isEmpty();
        run(2 * 60_000);
        assertThat(told("shutdown")).containsExactly("shutdown userrequested");
    }

    /** The boot before ended in the standby, by a reset that nobody asked for. */
    private void resetInTheStandby() {
        marks().edit().putString("pw_state", "standby").putString("pw_boot", "the boot before").putBoolean("pw_music_muted", true)
                .putInt("pw_move_off", 3).commit();
        ShadowSystemProperties.override("sys.lumen.boot_reason", "0xF1");
        ShadowSystemProperties.override("sys.lumen.wake_name", "(null)");
        ShadowSystemProperties.override("sys.lumen.wdt_reset_chk", "pm51-wdt-reset");
        ShadowSystemProperties.override("sys.boot.reason.last", "");
        start();
    }

    @Test public void aResetInTheStandbyIsAPowerOffAgain() {
        resetInTheStandby();
        began();
        StandbyController.onBootCompleted(app);
        soon();
        assertThat(AndroidCalls.calls()).containsExactly("0 user activity", "0 hold z9x:standby", "0 hold z9x:quickwake", "0 window StandbyActivity",
                "0 media key 127", "0 focus", "0 broadcast STANDBY_CHANGED standby=true", "0 shutdown userrequested", "20 mute").inOrder();
        assertThat(light()).containsExactly("0 586()", "0 588()", "0 585(0)", "0 587(0)", "0 196()", "0 195(0)").inOrder();
        assertThat(marks().getInt("bootdark_count", 0)).isEqualTo(1);
    }

    @Test public void theThirdResetInARowStaysOn() {
        marks().edit().putInt("bootdark_count", 2).commit();
        resetInTheStandby();
        StandbyController.onBootCompleted(app);
        run(2_000);
        assertThat(AndroidCalls.calls()).containsExactly("0 unmute");
        assertThat(light()).containsExactly("1500 585(1)", "1500 587(1)").inOrder();
    }

    @Test public void theUpdateRestartsInPlaceOfTheSleepAndTheNextBootIsDark() {
        update(true);
        began();
        enter("power key");
        soon();
        assertThat(AndroidCalls.calls()).contains("20 reboot lumen-ota");
        assertThat(marks().getBoolean("pw_dark_next_boot", false)).isTrue();
        assertThat(marks().getString("pw_orderly_boot", "")).isEqualTo(Hal.bootId());
        start();
        StandbyController.onBootCompleted(app);
        soon();
        assertThat(marks().getBoolean("pw_dark_next_boot", true)).isFalse();
        assertThat(AndroidCalls.calls()).contains("20 sleep 4 0");
    }

    /** The update is gone, or Lumen OS Live runs, which a restart would end. */
    @Test public void aRequestThatIsTakenBackLeavesTheSleepASleep() {
        update(true);
        update(false);
        began();
        enter("power key");
        soon();
        assertThat(told("reboot")).isEmpty();
        assertThat(told("sleep ")).hasSize(1);
    }

    /** The Store says that an update waits for a restart, or no longer does. */
    private void update(boolean waits) {
        new OtaStateReceiver().onReceive(app, new Intent("org.lumen.projector.action.OTA_STATE").putExtra("reboot_when_off", waits));
        AppProcess.settle();
    }

    // ------------------------------------------------------------------ the limit of the stock
    /** A boot that may sleep {@code n - 1} times. */
    private static void sleepsLeft(int n) {
        ShadowSystemProperties.override("persist.xgimi.max_str_cnt", String.valueOf(n));
        Object boot = ReflectionHelpers.getStaticField(SleepRule.class, "BOOT");
        ReflectionHelpers.setField(boot, "mStrCount", 1);
        ReflectionHelpers.setField(boot, "mMax", null);
        SleepRule.woke();
    }

    private void isAPowerOff() {
        assertThat(told("shutdown")).containsExactly("shutdown userrequested");
        assertThat(told("sleep ")).isEmpty();
        assertThat(light().stream().filter(c -> c.contains("241("))).isEmpty();
        run(60_000);
        assertThat(told("sleep ")).isEmpty();
    }

    private final List<String> heard = new ArrayList<>();

    /** The calls to Android that begin with {@code what}, without their times. */
    private List<String> told(String what) {
        heard.addAll(AndroidCalls.calls());
        List<String> out = new ArrayList<>();
        for (String c : heard) if (c.substring(c.indexOf(' ') + 1).startsWith(what)) out.add(c.substring(c.indexOf(' ') + 1));
        return out;
    }

    @Test public void theLastSleepOfABootIsAPowerOff() {
        sleepsLeft(1);
        began();
        enter("sleep timer");
        soon();
        isAPowerOff();
    }

    /** A soundbar or adb puts Android to sleep. */
    @Test public void theLastSleepIsAPowerOffAlsoWhenLumenDidNotStartIt() {
        sleepsLeft(1);
        began();
        screen(false);
        run(1_000);
        isAPowerOff();
    }

    @Test public void everySleepCountsOnceWhoeverStartsIt() {
        sleepsLeft(3);
        for (int n = 1; n < 3; n++) {
            began();
            enter("power key");
            soon();
            screen(false);
            run(1_000);
            assertWithMessage("sleep " + n).that(light().stream().filter(c -> c.contains("241(0, 0)")).count()).isEqualTo(1);
            screen(true);
            run(3_000);
        }
        began();
        heard.clear();
        screen(false);
        run(1_000);
        isAPowerOff();
    }

    /** A power off would leave Lumen OS Live for the system of the vendor. */
    @Test public void lumenOsLiveSleeps() {
        sleepsLeft(1);
        ShadowSystemProperties.override("ro.gsid.image_running", "1");
        began();
        enter("sleep timer");
        soon();
        assertThat(told("sleep ")).containsExactly("sleep 4 0");
        assertThat(told("shutdown")).isEmpty();
    }
}
