// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.content.Intent;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.net.Uri;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeCec;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

/** The HDMI viewer while its input has no picture: what it says, what OK does, and when it goes back to the home screen. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-xhdpi", shadows = {NamedResources.class, NoVirtualDevices.class, ViewerTest.Ports.class, ViewerTest.Inputs.class, ViewerTest.Picture.class, ViewerTest.Cec.class})
public final class ViewerTest {
    @Implements(value = PortState.class, isInAndroidSdk = false)
    public static final class Ports {
        static PortState.Snapshot now;
        /** Who asked on the main thread. The framework may let each question wait for seconds. */
        static final List<String> onMain = new ArrayList<>();

        @Implementation protected static PortState.Snapshot of(Context c, String input) {
            if (Looper.getMainLooper().isCurrentThread()) onMain.add(input);
            return now;
        }

        @Implementation protected static List<PortState.Snapshot> all(Context c) {
            if (Looper.getMainLooper().isCurrentThread()) onMain.add("all");
            return List.of(now);
        }
    }

    /** Ports, and the input "box" of a CEC device on the first one. */
    @Implements(value = HdmiInputs.class, isInAndroidSdk = false)
    public static final class Inputs {
        static boolean boxGone;

        @Implementation protected static TvInputManager tim(Context c) { return null; }
        @Implementation protected static boolean there(Context c, String input) { return !boxGone || !"box".equals(input); }
        /** The framework knows the port of a box only while it lists the box. */
        @Implementation protected static String stateInputId(Context c, String input) { return "box".equals(input) && !boxGone ? "in1" : input; }
        @Implementation protected static int portOf(TvInputInfo info) { return 1; }
        @Implementation protected static boolean isOurPortInput(Context c, String input) { return true; }
        @Implementation protected static String labelOf(Context c, String input) { return "HDMI 1"; }
    }

    @Implements(TvView.class)
    public static final class Picture extends org.robolectric.shadows.ShadowViewGroup {
        static final List<String> calls = new ArrayList<>();
        static TvView.TvInputCallback callback;

        @Implementation protected void setCallback(TvView.TvInputCallback c) { callback = c; }
        @Implementation protected void tune(String input, Uri channel) { calls.add("tune " + input); }
        @Implementation(methodName = "reset") protected void noInput() { calls.add("reset"); }
    }

    @Implements(value = CecHelper.class, isInAndroidSdk = false)
    public static final class Cec {
        static final List<Integer> woken = new ArrayList<>();

        @Implementation protected static void deviceSelect(Context c, int device, int port) { woken.add(port); }
    }

    private ActivityController<PassthroughActivity> viewer;

    @Before public void aConsoleThatSleeps() {
        NamedResources.use(R.class);
        Picture.calls.clear();
        Cec.woken.clear();
        Ports.onMain.clear();
        Inputs.boxGone = false;
        ReflectionHelpers.<Map<?, ?>>getStaticField(Waking.class, "DEVICES").clear();
        console(PortState.ASLEEP, HdmiControlManager.POWER_STATUS_STANDBY);
        viewer = Robolectric.buildActivity(PassthroughActivity.class,
                input("in1")).setup();
        AppProcess.settle();
    }

    private static Intent input(String id) { return new Intent(Intent.ACTION_VIEW, Uri.parse("content://android.media.tv/passthrough/" + id)); }

    @After public void gone() {
        viewer.close();
        assertThat(Ports.onMain).isEmpty();
    }

    private static void port(int state) {
        Ports.now = new PortState.Snapshot();
        Ports.now.port = 1;
        Ports.now.portLabel = "HDMI 1";
        Ports.now.state = state;
    }

    /** The port with the console on it, as the framework lists it. */
    private static void console(int state, int power) {
        port(state);
        Ports.now.device = FakeCec.device(4, 1, HdmiDeviceInfo.DEVICE_PLAYBACK, "Console").toBuilder().setDevicePowerStatus(power).build();
        Ports.now.title = "Console";
    }

    /** The session has its stream open, and the vendor says that nothing comes from the source. */
    private static void sendsNothing(String input) {
        Picture.callback.onVideoAvailable(input);
        Picture.callback.onVideoUnavailable(input, TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN);
        AppProcess.settle();
    }

    private static void pass(long ms) { AppProcess.run(ms, 250); }

    /** The port has changed, as the framework tells it. */
    private void changed() {
        PortState.changed(viewer.get(), "test");
        pass(1_000);
    }

    /** The texts on the screen. */
    private List<String> says() {
        List<String> out = new ArrayList<>();
        collect(viewer.get().getWindow().getDecorView(), out);
        return out;
    }

    private static void collect(View v, List<String> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView) out.add(((TextView) v).getText().toString());
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collect(((ViewGroup) v).getChildAt(i), out);
    }

    private void ok() {
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) viewer.get().dispatchKeyEvent(new KeyEvent(action, KeyEvent.KEYCODE_DPAD_CENTER));
        AppProcess.settle();
    }

    @Test public void okWakesTheConsole() {
        assertThat(Picture.calls).containsExactly("tune in1");
        assertThat(says()).containsAtLeast("state_asleep", "state_press_ok_wake");
        ok();
        assertThat(Cec.woken).containsExactly(1);
        assertThat(says()).contains("state_waking");
        pass(16_000);
        assertWithMessage("it did not wake").that(says()).containsAtLeast("state_asleep", "state_press_ok_wake");
    }

    /** Its cable has 5 V again, so the stream opens, and it sends nothing before it has started. */
    @Test public void aConsoleThatStartsIsNotWithoutASignal() {
        ok();
        port(PortState.NO_SIGNAL);
        Picture.callback.onVideoAvailable("in1");
        AppProcess.settle();
        assertThat(says()).doesNotContain("state_waking");
        Picture.callback.onVideoUnavailable("in1", TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN);
        AppProcess.settle();
        assertThat(says()).contains("state_waking");
        pass(16_000);
        assertThat(says()).contains("status_no_signal");
    }

    /** The user goes on to another input, where nobody woke anything, and back. */
    @Test public void onlyTheInputOfTheWokenConsoleIsTurningOn() {
        ok();
        port(PortState.NO_SIGNAL);
        Ports.now.port = 2;
        Ports.now.portLabel = "HDMI 2";
        viewer.newIntent(input("in2"));
        sendsNothing("in2");
        assertThat(says()).containsAtLeast("status_no_signal", "HDMI 2");
        assertThat(says()).doesNotContain("state_waking");
        console(PortState.NO_SIGNAL, HdmiControlManager.POWER_STATUS_ON);
        viewer.newIntent(input("in1"));
        sendsNothing("in1");
        assertThat(says()).contains("state_waking");
    }

    /** It gave a picture, and somebody switched it off. */
    @Test public void aConsoleThatSleepsAgainIsNotTurningOn() {
        ok();
        console(PortState.ON, HdmiControlManager.POWER_STATUS_ON);
        Picture.callback.onVideoAvailable("in1");
        changed();
        console(PortState.ASLEEP, HdmiControlManager.POWER_STATUS_STANDBY);
        Picture.callback.onVideoUnavailable("in1", TvInputManager.VIDEO_UNAVAILABLE_REASON_NOT_CONNECTED);
        changed();
        assertThat(says()).containsAtLeast("state_asleep", "state_press_ok_wake");
        assertThat(says()).doesNotContain("state_waking");
    }

    /** Lumen Home opens the input of the console itself, and the session has HDMI-CEC select it, which wakes it. Nobody has pressed OK. */
    @Test public void aConsoleWhoseInputWasOpenedIsTurningOn() {
        selected(HdmiControlManager.POWER_STATUS_STANDBY);
        assertThat(says()).contains("state_waking");
        port(PortState.NO_SIGNAL);
        sendsNothing("in1");
        assertThat(says()).contains("state_waking");
        pass(16_000);
        assertThat(says()).contains("status_no_signal");
    }

    @Test public void aConsoleThatWasOnIsNotTurningOn() {
        selected(HdmiControlManager.POWER_STATUS_ON);
        port(PortState.NO_SIGNAL);
        sendsNothing("in1");
        assertThat(says()).contains("status_no_signal");
    }

    /** What the session of the console's own input does, with the console as the framework lists it. */
    private void selected(int power) {
        console(PortState.ASLEEP, power);
        new FakeCec(RuntimeEnvironment.getApplication()).sources.add(Ports.now.device);
        ReflectionHelpers.setStaticField(CecHelper.class, "sDeviceList", null);
        CecHelper.route(viewer.get(), Ports.now.device.getId(), 1);
        pass(1_000);
        assertThat(Cec.woken).containsExactly(1);
    }

    /** the viewer goes and comes back while the console wakes: the end of that time has gone with it, so it must not say so for ever */
    @Test public void theWakingEndsWithTheViewer() {
        ok();
        assertThat(says()).contains("state_waking");
        viewer.pause().stop();
        assertThat(Picture.calls.get(Picture.calls.size() - 1)).isEqualTo("reset");
        viewer.restart().resume();
        pass(16_000);
        assertThat(says()).contains("state_asleep");
        assertThat(says()).doesNotContain("state_waking");
    }

    @Test public void theBannerNamesTheInputForAMoment() {
        assertThat(says()).containsAtLeast("Console", "HDMI 1 · state_standby");
        pass(5_000);
        assertThat(says()).doesNotContain("HDMI 1 · state_standby");
        assertThat(says()).contains("state_asleep");
    }

    @Test public void aPulledCableLeadsHome() {
        port(PortState.DISCONNECTED);
        changed();
        assertThat(says()).containsAtLeast("status_device_disconnected", "HDMI 1 · status_returning_home");
        pass(5_000);
        assertWithMessage("a source may be slow after a start").that(viewer.get().isFinishing()).isFalse();
        pass(10_000);
        assertThat(viewer.get().isFinishing()).isTrue();
    }

    /** A box goes to sleep, takes the projector along and leaves the bus. Its input is gone when the projector is woken: the port is shown, not an error for ever. */
    @Test public void aBoxThatLeftWhileTheProjectorSlept() {
        viewer.newIntent(input("box"));
        assertWithMessage("the port, for the next start").that(Prefs.getString(viewer.get(), Prefs.LAST_INPUT)).isEqualTo("in1");
        viewer.pause().stop();
        Inputs.boxGone = true;
        port(PortState.DISCONNECTED);
        Picture.calls.clear();
        viewer.restart().resume();
        assertThat(Picture.calls).containsExactly("tune in1");
        pass(1_000);
        assertThat(says()).containsAtLeast("status_device_disconnected", "HDMI 1 · status_returning_home");
        pass(20_000);
        assertThat(viewer.get().isFinishing()).isTrue();
    }

    @Test public void aBoxThatIsStillThereKeepsItsInput() {
        viewer.newIntent(input("box"));
        viewer.pause().stop();
        Picture.calls.clear();
        viewer.restart().resume();
        Picture.callback.onConnectionFailed("box");
        pass(2_000);
        assertThat(Picture.calls).containsExactly("tune box", "tune box");
    }

    /** It leaves between two looks: the first refusal leads to the port. */
    @Test public void aRefusedBoxThatIsGone() {
        viewer.newIntent(input("box"));
        Inputs.boxGone = true;
        Picture.calls.clear();
        Picture.callback.onConnectionFailed("box");
        assertThat(Picture.calls).containsExactly("tune in1");
        assertThat(says()).doesNotContain("status_failed");
    }

    @Test public void aCableThatIsBackKeepsTheViewer() {
        port(PortState.DISCONNECTED);
        changed();
        port(PortState.NO_SIGNAL);
        changed();
        assertThat(says()).containsAtLeast("status_no_signal", "HDMI 1");
        pass(60_000);
        assertThat(viewer.get().isFinishing()).isFalse();
    }

    @Test public void withoutTheSettingItStays() {
        Prefs.set(viewer.get(), Prefs.RETURN_HOME, false);
        port(PortState.DISCONNECTED);
        changed();
        assertThat(says()).containsAtLeast("status_device_disconnected", "HDMI 1");
        pass(60_000);
        assertThat(viewer.get().isFinishing()).isFalse();
    }

    /** The framework answers late while the vendor's HDMI-CEC is busy. The picture has come meanwhile: no card over it, and nobody goes home. */
    @Test public void aLateAnswerSaysNothingOverThePicture() {
        port(PortState.DISCONNECTED);
        PortState.changed(viewer.get(), "test");
        Picture.callback.onVideoAvailable("in1");
        AppProcess.settle();
        pass(60_000);
        assertThat(says()).doesNotContain("status_device_disconnected");
        assertThat(viewer.get().isFinishing()).isFalse();
    }

    /** The stream is open, and then the session hears that nothing comes from the source. The first sign of a signal takes the card away, without a look at the port. */
    @Test public void aSourceThatSendsNothing() {
        port(PortState.NO_SIGNAL);
        Picture.callback.onVideoAvailable("in1");
        AppProcess.settle();
        assertThat(says()).doesNotContain("status_no_signal");
        Picture.callback.onVideoUnavailable("in1", TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN);
        AppProcess.settle();
        assertThat(says()).containsAtLeast("status_no_signal", "HDMI 1");
        pass(60_000);
        assertThat(viewer.get().isFinishing()).isFalse();
        Picture.callback.onVideoAvailable("in1");
        assertThat(says()).doesNotContain("status_no_signal");
    }

    /** Another input is opened before the first one was read: the banner is that of the new one, and it comes though a name changed after it was asked for. */
    @Test public void theBannerIsThatOfTheInputOnScreen() {
        pass(5_000);
        viewer.newIntent(input("in2"));
        port(PortState.ON);
        Ports.now.title = "Player";
        Picture.callback.onVideoAvailable("in2");
        AppProcess.settle();
        assertThat(says()).containsAtLeast("Player", "HDMI 1");
        assertThat(says()).doesNotContain("Console");
    }
}
