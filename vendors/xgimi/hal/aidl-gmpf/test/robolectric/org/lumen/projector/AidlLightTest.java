// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.Intent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.AidlTransport;
import org.lumen.projector.display.RuntimeStereoHal;
import org.lumen.projector.dream.DreamLamp;
import org.lumen.projector.dream.DreamSettings;
import org.lumen.projector.dream.IdleOwner;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.power.TimerLamp;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * Who changes the level of the light without a row of the menu: a screensaver, the end of the sleep timer, and 3D, after which the level has to be given back. On a model whose stock
 * settings do not have it (model_features.tsv LIGHT_LEVEL) none of them does, and the vendor is not even asked for it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, FakeServices.class}, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class AidlLightTest {
    /** The vendor's calls as {@link FakeServices} names them. */
    private static final String SET = "Display 6", LEVEL = "Display 7", LAMP_ON = "Display 28", FORMAT_3D = "Display 24";
    private static final int USER = 8, FADE_MS = 18_000;
    private static final AppProcess PROCESS = new AppProcess(HalController.class, Hal.class, Ui.class, DreamLamp.class, Screensaver.class, IdleOwner.class, DreamSettings.class, TimerLamp.class);

    private final Context app = new Disk(RuntimeEnvironment.getApplication());

    @After public void over() throws Exception {
        PROCESS.end();
        on("G0130");
    }

    /** What the row of the model switches off. */
    private static void on(String model) throws Exception {
        String rows = Files.readString(Path.of(System.getProperty("lumen.root"), "devices", model.toLowerCase(java.util.Locale.ROOT), "hal/model_features.tsv"));
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "rows", ClassParameter.from(String.class, rows));
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "init", ClassParameter.from(String.class, model), ClassParameter.from(String.class, "<features/>"));
    }

    /** The app starts on a projector of this model, somebody watches a screensaver, and the sleep timer ends. What went to the vendor about the light and 3D. */
    private List<String> evening(String model) throws Exception {
        on(model);
        NamedResources.use(R.class);
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        Vendor.reset();
        Vendor.keeps(SET, LEVEL);
        Vendor.ANSWERS.put(LEVEL, USER);
        Vendor.ANSWERS.put(LAMP_ON, 1);
        for (String[] p : new String[][] {{"sys.boot_completed", "1"}, {"vendor.xgimi.ledOn", "true"}, {"init.svc.bootanim", "stopped"}}) ShadowSystemProperties.override(p[0], p[1]);
        PROCESS.end();
        Hal.CONNECT_LISTENERS.clear();
        Hal.LISTENERS.clear();
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        DreamLamp.install(app);
        Screensaver.install(app, DreamLamp.LIGHT);
        ReflectionHelpers.callStaticMethod(TimerLamp.class, "install", ClassParameter.from(Context.class, app), ClassParameter.from(SafeHandler.class, SafeHandler.newThread("test-power")));
        HalController.get(app).start();
        RuntimeStereoHal.install(app);
        AppProcess.run(5_000, 100);
        for (String action : new String[] {Intent.ACTION_DREAMING_STARTED, Intent.ACTION_DREAMING_STOPPED}) {
            app.sendBroadcast(new Intent(action));
            AppProcess.run(1_000, 100);
        }
        TimerLamp.fadeDown(app, 1, FADE_MS);
        AppProcess.run(FADE_MS + 2_000, 100);
        return Vendor.calls().stream().map(c -> c.substring(c.indexOf(' ') + 1)).filter(c -> c.startsWith(SET + "(") || c.startsWith(LEVEL + "(") || c.startsWith(FORMAT_3D + "(")).toList();
    }

    @Test public void nobodyTouchesALightWhoseLevelIsNoSetting() throws Exception {
        assertThat(evening("G0113")).isEmpty();
        assertThat(Vendor.answer(LEVEL)).isEqualTo(USER);
    }

    /** The same evening on a model with the setting, so that the other test is about something. */
    @Test public void onItsSistersTheScreensaverAndTheTimerLowerIt() throws Exception {
        for (String model : new String[] {"G0130", "G0147"}) {
            List<String> calls = evening(model);
            assertThat(calls).containsAtLeast(LEVEL + "()", SET + "(" + USER + ")", SET + "(1)", FORMAT_3D + "()");
            assertThat(Vendor.answer(LEVEL)).isEqualTo(1);
        }
    }
}
