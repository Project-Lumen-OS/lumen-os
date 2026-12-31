// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.battery.Battery;
import org.lumen.projector.cec.CecPolicy;
import org.lumen.projector.cec.CecVendorWake;
import org.lumen.projector.cec.HdmiWake;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.panel.LampOffHost;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.Stay;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.lumen.testkit.FakeCec;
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
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The lamp-only standby of the Play 6, recorded: what Android and the light are asked, from the power key to the wake or the power off. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, LampStandbyTest.Light.class,
        AndroidCalls.Power.class, AndroidCalls.Lock.class, AndroidCalls.Sound.class})
public final class LampStandbyTest {
    private static final long FRAME_MS = 20;
    private static final AppProcess PROCESS = new AppProcess(Ui.class, LampStandby.class, StandbyState.class, PowerMarks.class,
            QuietSession.class, Play6Sleep.class, PowerUi.class, PowerActions.class,
            PowerKey.class, SleepTimer.class, TimerFade.class, WakeCurtain.class, OverlayHost.class, OverlayPanelHost.class, LampOffHost.class,
            Notify.class, EyeGuard.class, Battery.class, CecPolicy.class, CecVendorWake.class, HdmiWake.class, HeatEnd.class, SleepRule.class);

    /** The lamp of the projector: it does what it is asked at once. */
    @Implements(Lamp.class)
    public static class Light {
        @Implementation public static void off(String why, Lamp.Done done) { AndroidCalls.add("light off: " + why); if (done != null) done.done(false); }

        @Implementation public static void on(String why, Lamp.Done done) { AndroidCalls.add("light on: " + why); if (done != null) done.done(true); }

        @Implementation protected static void awaitOn(String why, Lamp.Done done) { on(why, done); }
    }

    private Disk disk;
    private Context app;

    @After public void theProcessEnds() { PROCESS.end(); }

    @Before public void projector() {
        PROCESS.end();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MS));
        NamedResources.use(R.class);
        AndroidCalls.reset();
        disk = new Disk(RuntimeEnvironment.getApplication());
        app = new AndroidCalls.App(disk);
        ((ShadowPowerManager) shadowOf(app.getSystemService(android.os.PowerManager.class))).turnScreenOn(true);
        shadowOf(app.getSystemService(AudioManager.class)).setIsMusicActive(true);
        start();
    }

    private void start() {
        PROCESS.end();
        Play6Sleep.install(app);
        AppProcess.settle();
    }

    private static void run(long ms) { AppProcess.run(ms, ms <= 1_000 ? FRAME_MS : ms <= 60_000 ? 100 : 1_000); }

    /** The projector stands by, and the times count from its begin. */
    private void standby() {
        AndroidCalls.calls();
        AndroidCalls.began();
        LampStandby.enter(app, "power key");
        run(5 * FRAME_MS);
    }

    private static void adapter(boolean plugged) {
        ReflectionHelpers.setStaticField(Battery.class, "sStable", ReflectionHelpers.callConstructor(Battery.State.class,
                ClassParameter.from(Integer.class, 64), ClassParameter.from(int.class, 64), ClassParameter.from(Boolean.class, plugged),
                ClassParameter.from(Boolean.class, false), ClassParameter.from(Integer.class, null), ClassParameter.from(Integer.class, null),
                ClassParameter.from(Boolean.class, false)));
    }

    private boolean key(int code, int action) {
        long now = SystemClock.uptimeMillis();
        return PowerUi.onGlobalKey(app, new KeyEvent(5, now, action, code, 0), false);
    }

    /** The mute comes with the first frame behind the black window, which holds the answer of the disk back so long. */
    @Test public void theLightGoesOffAndAndroidStaysAwake() {
        standby();
        assertThat(AndroidCalls.calls()).containsExactly("0 hold p6:standby for 7800000", "0 media key 127", "0 focus", "0 light off: standby",
                "0 broadcast STANDBY_CHANGED standby=true", "20 mute").inOrder();
    }

    @Test public void anyKeyBringsThePictureBackAndDoesNoMore() {
        standby();
        AndroidCalls.calls();
        AndroidCalls.began();
        assertThat(key(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_DOWN)).isTrue();
        run(5 * FRAME_MS);
        assertThat(AndroidCalls.calls()).containsExactly("0 focus back", "0 unmute", "0 let go p6:standby", "0 light on: standby exit",
                "0 broadcast STANDBY_CHANGED standby=false").inOrder();
        assertThat(key(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_UP)).isTrue();
    }

    @Test public void onTheBatteryItPowersOffAfterAQuarterOfAnHour() {
        adapter(false);
        standby();
        run(14 * 60_000);
        AndroidCalls.calls();
        run(2 * 60_000);
        assertThat(AndroidCalls.calls()).containsExactly("900100 focus back", "900100 unmute", "900100 let go p6:standby",
                "900100 broadcast STANDBY_CHANGED standby=false", "902100 shutdown userrequested").inOrder();
    }

    @Test public void onTheAdapterItPowersOffAfterTwoHours() {
        adapter(true);
        standby();
        run(119 * 60_000);
        AndroidCalls.calls();
        run(2 * 60_000);
        assertThat(AndroidCalls.calls()).containsExactly("7200100 focus back", "7200100 unmute", "7200100 let go p6:standby",
                "7200100 broadcast STANDBY_CHANGED standby=false", "7202100 shutdown userrequested").inOrder();
    }

    // ------------------------------------------------------------------ the guard of the vendor over the heat goes on in it
    /** What came since the last look, without its times. */
    private static String came() { return String.join("\n", AndroidCalls.calls()); }

    /** The window of the warning took the place of the one that waits for a key, which is how the standby knows that somebody is back: a projector without a fan lit up at night. */
    @Test public void aProjectorThatIsTooHotTurnsOffWithoutItsLight() {
        standby();
        AndroidCalls.calls();
        HeatEnd.get(app).in(HeatFault.FAN, 15);
        run(14_000);
        assertThat(StandbyState.isActive()).isTrue();
        String calls = came();
        assertThat(calls).doesNotContain("light on");
        assertThat(calls).doesNotContain("shutdown");
        run(2_000);
        calls = came();
        assertThat(calls).contains("shutdown userrequested");
        assertThat(calls).doesNotContain("light on");
        assertThat(key(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_DOWN)).isTrue();        // while Android goes down
        run(1_000);
        assertThat(came()).doesNotContain("light on");
    }

    /** Whoever comes back meanwhile gets his picture, and reads why it goes again. */
    @Test public void aKeyBringsThePictureAndTheWarning() {
        standby();
        HeatEnd.get(app).in(HeatFault.HOT, 15);
        run(3_000);
        assertThat(OverlayHost.get(app).current()).isNotInstanceOf(HeatNotice.class);
        key(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_DOWN);
        run(2_000);
        assertThat(came()).contains("light on: standby exit");
        assertThat(OverlayHost.get(app).current()).isInstanceOf(HeatNotice.class);
    }

    /** The ambient light without a colour and the speaker mode: the page gives the lamp back when its window closes. */
    @Test public void aPageWithoutLightStaysDarkToo() {
        SharedPreferences file = LampLoan.file(app, "a_page");
        LampLoan loan = new LampLoan("LumenLamp", "a page");
        loan.recover(() -> file, () -> true);
        OverlayHost.get(app).show(new Panel() {
            @Override protected View onCreateView(Context c) { return new View(c); }

            @Override protected Stay stay() { return Stay.OPEN; }

            @Override protected void onDismissed() { loan.giveBack(file, "end"); }
        });
        loan.putOut(file);
        run(200);
        assertThat(came()).contains("light off: a page");
        HeatEnd.get(app).in(HeatFault.HOT, 15);
        run(16_000);
        String calls = came();
        assertThat(calls).contains("shutdown userrequested");
        assertThat(calls).doesNotContain("light on");
        loan.giveBack(file, "the test is over");
    }

    @Test public void aMuteOfTheUserStays() {
        app.getSystemService(AudioManager.class).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
        standby();
        key(PowerKey.KEYCODE, KeyEvent.ACTION_DOWN);
        run(5 * FRAME_MS);
        assertThat(app.getSystemService(AudioManager.class).isStreamMute(AudioManager.STREAM_MUSIC)).isTrue();
    }

    /** AudioService sends a mute of the stream to a soundbar as a toggle, so that one gets none. */
    @Test public void aSoundbarGetsNoMuteToggle() {
        ((ShadowAudioManager) shadowOf(app.getSystemService(AudioManager.class))).setOutputDevices(
                Arrays.asList(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_HDMI_ARC).build()));
        standby();
        assertThat(AndroidCalls.calls()).contains("20 master mute on");
        assertThat(app.getSystemService(AudioManager.class).isStreamMute(AudioManager.STREAM_MUSIC)).isFalse();
        key(PowerKey.KEYCODE, KeyEvent.ACTION_DOWN);
        assertThat(AndroidCalls.masterMuted()).isFalse();
    }

    @Test public void anAppThatStartsAgainGivesTheSoundBack() {
        standby();
        start();
        assertThat(app.getSystemService(AudioManager.class).isStreamMute(AudioManager.STREAM_MUSIC)).isTrue();
        Play6Sleep.onGateOpen(app);
        AppProcess.settle();
        assertThat(app.getSystemService(AudioManager.class).isStreamMute(AudioManager.STREAM_MUSIC)).isFalse();
    }

    // ------------------------------------------------------------------ the mark of the mute and its disk
    private boolean muted() { return app.getSystemService(AudioManager.class).isStreamMute(AudioManager.STREAM_MUSIC); }

    private boolean marked() { return app.getSharedPreferences("lumen_power", Context.MODE_PRIVATE).getBoolean("pw_music_muted", false); }

    @Test public void withoutItsMarkTheSoundIsNotMuted() {
        disk.full(true);
        standby();
        assertThat(AndroidCalls.calls()).containsExactly("0 hold p6:standby for 7800000", "0 media key 127", "0 focus", "0 light off: standby",
                "0 broadcast STANDBY_CHANGED standby=true").inOrder();
        assertThat(marked()).isFalse();
        key(PowerKey.KEYCODE, KeyEvent.ACTION_DOWN);
        run(5 * FRAME_MS);
        assertThat(String.join("\n", AndroidCalls.calls())).doesNotContain("mute");
    }

    /** The power goes between the mark and the mute: the sound of the user is given back all the same, which changes nothing. */
    @Test public void aPowerCutBetweenTheMarkAndTheMute() {
        LampStandby.enter(app, "power key");
        shadowOf(PowerMarks.worker().getLooper()).idle();
        assertThat(marked()).isTrue();
        assertThat(muted()).isFalse();
        disk.powerCut();
        start();
        assertThat(marked()).isTrue();
        AndroidCalls.calls();
        Play6Sleep.onGateOpen(app);
        run(5 * FRAME_MS);                                        // the main thread waits for the frame of a window
        assertThat(String.join("\n", AndroidCalls.calls())).contains(" unmute");
        assertThat(muted()).isFalse();
        disk.powerCut();
        assertThat(marked()).isFalse();
    }

    /** A key that comes before the answer of the disk ends the standby, and nothing is muted after it. */
    @Test public void aStandbyThatIsOverBeforeItsMarkMutesNothing() {
        LampStandby.enter(app, "power key");
        LampStandby.exit(app, "key");
        run(5 * FRAME_MS);
        assertThat(String.join("\n", AndroidCalls.calls())).doesNotContain(" mute");
        assertThat(muted()).isFalse();
        assertThat(marked()).isFalse();
        LampStandby.enter(app, "power key");
        run(5 * FRAME_MS);
        assertThat(muted()).isTrue();
        assertThat(marked()).isTrue();
    }

    @Test public void aSoundThatDoesNotComeBackHoldsNoLockAndStaysOwed() {
        standby();
        AndroidCalls.soundFails = true;
        AndroidCalls.calls();
        key(PowerKey.KEYCODE, KeyEvent.ACTION_DOWN);
        run(5 * FRAME_MS);
        String calls = String.join("\n", AndroidCalls.calls());
        assertThat(calls).contains("unmute refused");
        assertThat(calls).contains("let go p6:standby");
        assertThat(marked()).isTrue();
        AndroidCalls.soundFails = false;
        start();
        Play6Sleep.onGateOpen(app);
        AppProcess.settle();
        assertThat(muted()).isFalse();
        assertThat(marked()).isFalse();
    }

    // ------------------------------------------------------------------ HDMI-CEC: a console and a soundbar

    private FakeCec devices() {
        FakeCec cec = new FakeCec(RuntimeEnvironment.getApplication());
        cec.sources.add(FakeCec.device(4, 1, HdmiDeviceInfo.DEVICE_PLAYBACK, "PS5"));
        CecPolicy.install(app, why -> LampStandby.exitForCec(app, why));
        return cec;
    }

    /** org.lumen.tvinput has seen the device with this type become the active source. */
    private boolean asks(int type) {
        Bundle ex = new Bundle();
        ex.putInt("la", 4);
        ex.putInt("type", type);
        ex.putInt("port", 1);
        ex.putString("osd", "PS5");
        boolean accepted = CecPolicy.onWakeRequest(ex).getBoolean("accepted");
        run(5 * FRAME_MS);
        return accepted;
    }

    /** Android stays awake here, so it tells them nothing itself. */
    @Test public void theHdmiDevicesGoOffWithTheLight() {
        FakeCec cec = devices();
        standby();
        run(1_000);
        assertThat(cec.taken()).containsExactly("select 0", "standby 5", "standby 4").inOrder();
        cec.systemAudio = false;
        key(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_DOWN);
        run(5_000);
        assertThat(cec.taken()).containsExactly("system audio true");
    }

    @Test public void theyStayOnWithTheSwitchOff() {
        FakeCec cec = devices();
        cec.settings.put(FakeCec.STANDBY, 0);
        standby();
        run(1_000);
        assertThat(cec.taken()).isEmpty();
    }

    @Test public void aConsoleBringsThePictureBack() {
        devices();
        standby();
        AndroidCalls.calls();
        assertThat(asks(HdmiDeviceInfo.DEVICE_PLAYBACK)).isTrue();
        assertThat(StandbyState.isActive()).isFalse();
        assertThat(String.join(" ", AndroidCalls.calls())).contains("light on");
        assertThat(HdmiWake.active()).isTrue();
        key(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_DOWN);
        assertThat(HdmiWake.active()).isFalse();
    }

    @Test public void nobodyElseDoes() {
        FakeCec cec = devices();
        standby();
        assertThat(asks(HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM)).isFalse();
        cec.settings.put(FakeCec.WAKE, 0);
        assertThat(asks(HdmiDeviceInfo.DEVICE_PLAYBACK)).isFalse();
        cec.settings.put(FakeCec.WAKE, 1);
        cec.settings.put(FakeCec.CEC, 0);
        assertThat(asks(HdmiDeviceInfo.DEVICE_PLAYBACK)).isFalse();
        cec.settings.put(FakeCec.CEC, 1);
        StandbyState.shutdownAsked(60_000);
        assertThat(asks(HdmiDeviceInfo.DEVICE_PLAYBACK)).isFalse();
        assertThat(StandbyState.isActive()).isTrue();
    }

    @Test public void aProjectorThatIsOnTakesTheDeviceAndMarksNothing() {
        devices();
        assertThat(asks(HdmiDeviceInfo.DEVICE_PLAYBACK)).isTrue();
        assertThat(HdmiWake.active()).isFalse();
    }

    /** STR: the message of Android needs the CPU for a moment, without a device it does not. */
    @Test public void theCpuWaitsForTheMessageOfAndroid() {
        FakeCec cec = devices();
        AndroidCalls.calls();
        AndroidCalls.began();
        CecPolicy.onScreenOff();
        AppProcess.settle();
        assertThat(AndroidCalls.calls()).containsExactly("0 hold lumen:cecstandby for 2000");
        CecPolicy.onScreenOn();
        assertThat(AndroidCalls.calls()).containsExactly("0 let go lumen:cecstandby");
        cec.settings.put(FakeCec.STANDBY, 0);
        CecPolicy.onScreenOff();
        AppProcess.settle();
        assertThat(AndroidCalls.calls()).containsExactly("0 hold lumen:cecstandby for 2000", "0 let go lumen:cecstandby").inOrder();
    }

    @Test public void aSleepOfAndroidEndsTheStandbyWithoutTheLight() {
        standby();
        AndroidCalls.calls();
        LampStandby.onScreenOff(app);
        List<String> calls = AndroidCalls.calls();
        assertThat(calls).containsExactly("100 focus back", "100 unmute", "100 let go p6:standby",
                "100 broadcast STANDBY_CHANGED standby=false").inOrder();
    }

    // ------------------------------------------------------------------ the deep sleep, which only a test unit has
    /** A boot that may sleep {@code n - 1} times. */
    private static void sleepsLeft(int n) {
        ShadowSystemProperties.override("persist.lumen.p6.str", "1");
        ShadowSystemProperties.override("persist.xgimi.max_str_cnt", String.valueOf(n));
        Object boot = ReflectionHelpers.getStaticField(SleepRule.class, "BOOT");
        ReflectionHelpers.setField(boot, "mStrCount", 1);
        ReflectionHelpers.setField(boot, "mMax", null);
        SleepRule.woke();
        ReflectionHelpers.setStaticField(Hal.class, "sGateOpen", true);
    }

    @Test public void theLightGoesOffBeforeTheDeepSleep() {
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        sleepsLeft(15);
        AndroidCalls.calls();
        AndroidCalls.began();
        new Play6Sleep().sleep(app, "power key");
        AppProcess.settle();
        assertThat(AndroidCalls.calls()).containsExactly("0 light off: before STR", "0 sleep 4 1").inOrder();
    }

    @Test public void theLastDeepSleepOfABootIsAPowerOff() {
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        for (Runnable way : new Runnable[] {() -> new Play6Sleep().sleep(app, "power key"), () -> Play6Sleep.onScreenOff(app)}) {
            start();
            sleepsLeft(1);
            AndroidCalls.calls();
            way.run();
            run(2_000);
            String calls = String.join("\n", AndroidCalls.calls());
            assertThat(calls).contains("shutdown userrequested");
            assertThat(calls).doesNotContain("sleep 4");
            assertThat(calls).doesNotContain("before STR");
        }
        sleepsLeft(15);
    }
}
