// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.chipvolume.StockVolume;
import org.lumen.jmgo.power.DlpLight;
import org.lumen.jmgo.shark.SharkHidl;
import org.lumen.projector.audio.JmgoPeq;
import org.lumen.projector.dream.JmgoDreamLight;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.host.CommonSteps;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.light.JmgoGuard;
import org.lumen.projector.light.JmgoHeat;
import org.lumen.projector.panel.JmgoSensorReader;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.power.HeatEnd;
import org.lumen.projector.power.JmgoLampOff;
import org.lumen.projector.power.JmgoSleep;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.PowerKey;
import org.lumen.projector.power.ScreenState;
import org.lumen.projector.remote.JmgoRemoteHost;
import org.lumen.projector.remote.JmgoRemoteMic;
import org.lumen.projector.sys.AndroidBoot;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.voice.AssistantHost;
import org.lumen.remote.RemotePairing;
import org.lumen.sensors.SensorPanel;
import org.lumen.voice.Assistant;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * The parts of the projector app on the JMGO HIDL family: the shared ones that this stock has too (the overlay windows, the menu, the power
 * key with its menu and the sleep timer, the power-on sound, the screensaver, the pairing of the remote, the voice, Lumen Core, what Android needs after a boot) and JMGO's own, the DLP light
 * of the stock's sleep and wake ({@link DlpLight}) and the guard over the heat ({@link JmgoGuard}). A part that JMGO's stock has and Lumen does not drive yet is not here.
 */
final class JmgoModules implements ProjectorModules {
    /** The vendor's services (SharkHidl of jmgo-shark, TvBinder of jmgo-tv) need no handshake and no connection: each call finds its own by itself. */
    @Override public void processStart(App app) {}

    @Override public List<ModuleStep> steps(App app) {
        return Arrays.asList(
                ModuleStep.of("OverlayHost", () -> OverlayHost.get(app)),
                ModuleStep.of("picture modes", () -> PictureModes.load(() -> app.getAssets().open(PictureModes.ASSET))),
                CommonSteps.menuKeys(app),
                // before everything that plays: the chip has the level, as MediaTek's policy manager of the stock gives it
                ModuleStep.of("StockVolume", () -> StockVolume.install(app)),
                CommonSteps.bootSound(app),
                ModuleStep.of("JmgoPeq", () -> JmgoPeq.install(app)),
                ModuleStep.of("DlpLight", () -> DlpLight.get(app)),
                // a light that Turn off screen has off stays the user's over a restart of the app
                ModuleStep.of("JmgoLampOff", () -> JmgoLampOff.get(app)),
                // before the display is listened to: the power key hears of it too, and it needs the path of this step
                ModuleStep.of("PowerActions", () -> PowerActions.install(app, new JmgoSleep())),
                // before its state is read: a display that goes off or on behind that read is heard. The app would listen only behind all parts
                ModuleStep.of("display", () -> app.listenToScreen()),
                // behind JmgoLampOff, for a light that the user has off is no unfinished wake
                ModuleStep.of("light of the start", () -> DlpLight.get(app).onStart(ScreenState.now(app).isOff(), () -> ScreenState.now(app).isOn(),
                        () -> JmgoSleep.goToSleep(app), JmgoLampOff.get(app).isOff())),
                // after the power actions: what follows a screensaver is their sleep
                ModuleStep.of("Screensaver", () -> Screensaver.install(app, JmgoDreamLight.of(app))),
                // after what waits for its first look
                ModuleStep.of("JmgoGuard", () -> JmgoGuard.install(app)),
                ModuleStep.of("RemotePairing", () -> RemotePairing.install(app, new JmgoRemoteHost())),
                ModuleStep.of("JmgoRemoteMic", () -> JmgoRemoteMic.install(app)),
                ModuleStep.of("Assistant", () -> Assistant.install(app, new AssistantHost(false))),
                ModuleStep.of("SensorPanel", () -> SensorPanel.install(app, new JmgoSensorReader(JmgoHeat.of(app, new SharkHidl()), DlpLight.get(app).thread(), r -> Ui.main().post(r)))),
                CommonSteps.lumenCore(app));
    }

    @Override public void bootCompleted(Context c) {
        AndroidBoot.run(c, "boot completed");
        ModuleStep.run("volume", () -> StockVolume.onBootCompleted(c));
        ModuleStep.run("heat end", () -> HeatEnd.get(c).bootCompleted());
    }

    /** The panels close, then the light goes off (stock: before Android sleeps). From here on the sleep has it, and its wake lights it. */
    @Override public void screenOff(Context c) {
        ModuleStep.run("heat guard", () -> guard(c, JmgoGuard::stop));
        ModuleStep.run("overlays", () -> OverlayHost.get(c).onScreenOff());
        ModuleStep.run("light off", () -> DlpLight.get(c).onScreenOff(() -> ScreenState.now(c).isOn()));
        ModuleStep.run("turn off screen", () -> JmgoLampOff.get(c).onSleep());
        ModuleStep.run("power key", () -> PowerKey.onScreenOff(c));
    }

    /** The light comes back after the stock delay, or Android goes back to sleep if the kernel had not slept, as in the stock. */
    @Override public void screenOn(Context c) {
        ModuleStep.run("light on", () -> DlpLight.get(c).onScreenOn(() -> ScreenState.now(c).isOn(), () -> JmgoSleep.goToSleep(c)));
        ModuleStep.run("power key", () -> PowerKey.onScreenOn(c));
        ModuleStep.run("heat guard", () -> guard(c, JmgoGuard::start));
    }

    private static void guard(Context c, Consumer<JmgoGuard> what) {
        JmgoGuard g = JmgoGuard.get(c);
        if (g != null) what.accept(g);
    }
}
