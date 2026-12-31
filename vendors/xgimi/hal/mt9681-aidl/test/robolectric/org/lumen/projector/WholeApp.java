// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.provider.Settings;

import org.lumen.hdmi.HdmiApp;
import org.lumen.menu.Model;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.testkit.FakeAudio;
import org.lumen.testkit.NamedResources;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * The whole projector app of an MT9681 model after a boot, as Android starts it, over {@link FakeVendor}, with Lumen Home in front. A test over it needs among its shadows FakeVendor,
 * WordParcel, NamedResources, NoVirtualDevices and FakeAudio, and classes of its own.
 */
final class WholeApp {
    private WholeApp() {}

    /** {@code answers}: what the vendor process begins with. */
    static void start(Application system, String model, Stock firmware, Runnable answers) throws Exception {
        NamedResources.use(R.class);
        for (String p : new String[] {"sys.boot_completed", "vender.xgimi.audio.ready"}) ShadowSystemProperties.override(p, "1");
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(system.getContentResolver(), flag, 1);
        FakeAudio.of(system).connect(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", "speaker");
        HdmiApp.install(system);
        FakeVendor.start(firmware);
        FakeVendor.isWilling();
        answers.run();
        Mt9681Unit.start(system, Model.of(model), firmware.version);
        MenuOnScreen.install(system, Model.of(model).json);
        Screen.show(system, Screen.HOME);
        App app = new App();
        ReflectionHelpers.callInstanceMethod(app, "attachBaseContext", ClassParameter.from(Context.class, system));
        app.onCreate();
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
    }

    static void ends() {
        HdmiApp.forget();
        FakeVendor.gone();
        Mt9681Unit.stop();
    }
}
