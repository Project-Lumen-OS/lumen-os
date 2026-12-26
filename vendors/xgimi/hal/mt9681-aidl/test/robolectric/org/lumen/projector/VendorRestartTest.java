// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.provider.Settings;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmi.HdmiApp;
import org.lumen.menu.Model;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.geometry.Focuser;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.panel.FocusCard;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeAudio;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.WordParcel;
import org.lumen.xgimi.audio.MediaPath;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.ArrayList;
import java.util.List;

/**
 * The control program of the vendor ends and starts again under a whole app, on an RS30 Pro Flagship with a console on HDMI 2 and a curve of the user on the
 * speaker. The new process has the input of the apps, a muted path of the sound and no curve, and it knows nobody whom it could tell anything.
 */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w1920dp-h1080dp-mdpi", shadows = {FakeVendor.class, WordParcel.class, NamedResources.class, NoVirtualDevices.class, FakeAudio.class},
        instrumentedPackages = "classes.of.a.vendor.restart")
public final class VendorRestartTest {
    private static final String MODEL = "g0171";
    private static final Stock FIRMWARE = Stock.RS30_FLAGSHIP;
    private static final int STANDARD = 20, HARMAN = 2;

    private final Application system = RuntimeEnvironment.getApplication();

    @After public void nothingLeft() {
        HdmiApp.forget();
        FakeVendor.gone();
        Mt9681Unit.stop();
    }

    /** What a vendor process begins with. */
    private static void fresh() {
        FakeVendor.answers("getCurrentInputSource", 0);
        FakeVendor.answers("getAudioOutput", MediaPath.SWITCHING);
        FakeVendor.answers("getSoundeffect", STANDARD);
        FakeVendor.answers("getSoundProcessType", HARMAN);
    }

    private void appStarts() throws Exception {
        NamedResources.use(R.class);
        for (String p : new String[] {"sys.boot_completed", "vender.xgimi.audio.ready"}) ShadowSystemProperties.override(p, "1");
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(system.getContentResolver(), flag, 1);
        FakeAudio.of(system).connect(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", "speaker");
        system.createDeviceProtectedStorageContext().getSharedPreferences("lumen_eq", 0).edit().putInt("preset_" + STANDARD, PeqProfile.BASS).commit();
        HdmiApp.install(system);
        FakeVendor.start(FIRMWARE);
        FakeVendor.isWilling();
        fresh();
        Mt9681Unit.start(system, Model.of(MODEL), FIRMWARE.version);
        MenuOnScreen.install(system, Model.of(MODEL).json);
        Screen.show(system, Screen.HOME);
        App app = new App();
        ReflectionHelpers.callInstanceMethod(app, "attachBaseContext", ClassParameter.from(Context.class, system));
        app.onCreate();
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
    }

    /** The calls that say to the vendor who listens, which input and which path are used, and the curve. */
    private static List<String> told() {
        List<String> out = new ArrayList<>(FakeVendor.asked());
        out.removeIf(c -> !c.matches("(setFocusCallback|setGmTvCallback|setAudioCallback|switchInputSource|setAudioOutput|SetPEQEnable)\\b.*"));
        out.replaceAll(c -> c.contains("Callback") ? c.split(" ")[0] : c);
        return out;
    }

    /** The key up falls into the gap between the two processes, and then the tries of its stop end: the new one hears it all the same, once. */
    @Test public void aMotorThatRanUnderTheOldOneIsStopped() throws Exception {
        appStarts();
        AppProcess.run(200_000, 1_000);
        FakeVendor.asked();
        Focuser.LENS.start(FocusCard.LEFT);
        AppProcess.settle();
        FakeVendor.die();
        fresh();
        Focuser.LENS.stop();
        AppProcess.run(150_000, 1_000);
        FakeVendor.asked();
        FakeVendor.again(FIRMWARE);
        AppProcess.run(20_000, 100);
        List<String> focus = new ArrayList<>(FakeVendor.asked());
        focus.removeIf(c -> !c.startsWith("manualFocus"));
        assertThat(focus).containsExactly("manualFocus 2");
        system.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        AppProcess.run(5_000, 100);
        assertWithMessage("a stop too many would end an autofocus").that(FakeVendor.asked()).doesNotContain("manualFocus 2");
    }

    @Test public void theNewProcessHearsWhatTheOldOneKnew() throws Exception {
        appStarts();
        AppProcess.run(200_000, 1_000);
        assertWithMessage("the start").that(told()).containsAtLeast("setFocusCallback", "setGmTvCallback", "setAudioCallback", "setAudioOutput 0", "SetPEQEnable 1").inOrder();
        HdmiApp.shows(system, 2);
        AppProcess.run(20_000, 100);
        assertThat(told()).containsExactly("switchInputSource 2");

        FakeVendor.die();
        fresh();
        AppProcess.run(7_000, 100);
        assertWithMessage("nobody is there").that(told()).isEmpty();
        FakeVendor.again(FIRMWARE);
        AppProcess.run(20_000, 100);
        List<String> again = told();
        assertThat(again).containsAtLeast("setFocusCallback", "setGmTvCallback", "setAudioCallback", "switchInputSource 2", "setAudioOutput 0", "SetPEQEnable 1").inOrder();
        assertWithMessage("" + again).that(again).containsNoDuplicates();
    }
}
