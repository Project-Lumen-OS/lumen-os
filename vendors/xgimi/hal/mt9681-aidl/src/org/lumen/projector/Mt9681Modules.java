// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.about.AboutHost;
import org.lumen.about.AboutProvider;
import org.lumen.about.UsageHours;
import org.lumen.aipq.DolbyScreen;
import org.lumen.audio.SoundOutput;
import org.lumen.hal.HashRule;
import org.lumen.hdmi.HdmiAudio;
import org.lumen.hdmi.HdmiRelink;
import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.SleepSource;
import org.lumen.hdmi.SourceFollow;
import org.lumen.hdmi.TvEvents;
import org.lumen.menu.FeatureId;
import org.lumen.projector.audio.Mt9681AudioPath;
import org.lumen.projector.audio.Mt9681Peq;
import org.lumen.projector.cec.CecStockDefaults;
import org.lumen.projector.cec.CecVendorWake;
import org.lumen.projector.cec.EarcLink;
import org.lumen.projector.cec.HdmiCoreCaps;
import org.lumen.projector.cec.HdmiWake;
import org.lumen.projector.cec.Mt9681Cec;
import org.lumen.projector.diag.DiagnosticsRow;
import org.lumen.projector.diag.Mt9681Diagnostics;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.eye.EyeSwitch;
import org.lumen.projector.game.Mt9681Game;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.MotorThread;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.hal.ColorGmpf;
import org.lumen.projector.hal.FocusEvents;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.hal.UnitGmpf;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.projector.host.CommonSteps;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.ModelRows;
import org.lumen.projector.model.Unit;
import org.lumen.projector.modules.DvBlackFamily;
import org.lumen.projector.modules.EarcPcm;
import org.lumen.projector.modules.FanFamily;
import org.lumen.projector.modules.GlassesFamily;
import org.lumen.projector.modules.Mt9681Core;
import org.lumen.projector.panel.AppStore;
import org.lumen.projector.panel.CustomPictures;
import org.lumen.projector.panel.GameMenu;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.MenuSignalText;
import org.lumen.projector.panel.Mt9681SensorReader;
import org.lumen.projector.panel.Mt9681SignalReader;
import org.lumen.projector.panel.ProfileSound;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.panel.WallColorEntry;
import org.lumen.projector.panel.XgimiSystemPage;
import org.lumen.projector.picture.AiScenes;
import org.lumen.projector.picture.ColorSequences;
import org.lumen.projector.picture.IrisLooks;
import org.lumen.projector.picture.PictureHoldStore;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.power.HeatEnd;
import org.lumen.projector.power.HeatEvents;
import org.lumen.projector.power.Mt9681LampOff;
import org.lumen.projector.power.Mt9681SleepPath;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.PowerKey;
import org.lumen.projector.power.VendorHalt;
import org.lumen.projector.power.VendorSleep;
import org.lumen.projector.remote.ProjectorRemoteHost;
import org.lumen.projector.source.Mt9681InputWindow;
import org.lumen.projector.source.Mt9681RelinkHost;
import org.lumen.projector.source.Mt9681SwitchBlank;
import org.lumen.projector.sys.AndroidBoot;
import org.lumen.projector.sys.UiRateFamily;
import org.lumen.projector.video.ImaxAnswer;
import org.lumen.projector.video.VideoFormat;
import org.lumen.projector.voice.AssistantHost;
import org.lumen.remote.RemotePairing;
import org.lumen.sensors.SensorPanel;
import org.lumen.signal.SignalPanel;
import org.lumen.voice.Assistant;
import org.lumen.wallcolor.WallColor;
import org.lumen.xgimi.audio.PathSwitch;
import org.lumen.xgimi.audio.VendorAudioRelay;
import org.lumen.xgimi.phone.PhoneRemote;

import java.util.ArrayList;
import java.util.List;

/**
 * The parts of the projector app on the MT9681 family (the X50, TITAN, RS30, MIRA and AURA lines and their relatives). The
 * vendor's service needs no handshake from this app (LumenEyeGuard keeps its eye protection), but every part that calls it does
 * so on a thread of its own and waits there until it answers. What only some models have is a {@link Mt9681Part}.
 */
public final class Mt9681Modules implements ProjectorModules {
    private static final String TAG = Unit.TAG;
    /** The settling of the geometry is tried this often, so many times. */
    private static final int SETTLE_TRIES = 3;
    private static final long SETTLE_EVERY_MS = 5_000;

    /** What the stock of this model has: the providers of the app answer from it. Unread, its picture and light rows stay off. */
    @Override public void tables(Context app) {
        try {
            ModelMenu.load(app.getAssets()::open);
        } catch (Exception e) {
            Log.e(TAG, "the tables of the model cannot be read, its picture and light rows stay off", e);
        }
    }

    @Override public boolean ours(Context app) { return Unit.known(); }

    @Override public void processStart(App app) {
        Log.i(TAG, "permissions: BLUETOOTH_SCAN " + holds(app, Manifest.permission.BLUETOOTH_SCAN) + ", BLUETOOTH_CONNECT "
                + holds(app, Manifest.permission.BLUETOOTH_CONNECT) + ", uid " + Process.myUid());
        ModuleStep.run("HeatEvents", () -> HeatEvents.install(app));                // the vendor gets the callback with the others (VendorEvents)
    }

    private static boolean holds(Context app, String permission) { return app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

    @Override public List<ModuleStep> steps(App app) {
        List<ModuleStep> s = new ArrayList<>();
        // before any page: the closes that a dead process still owes to the vendor
        s.add(ModuleStep.of("GeometryOwed", () -> GeometryOwed.install(OwedStore.calls(app))));
        // the user's option Same contrast and DBLE everywhere, and what 3D or an add-on has borrowed of DBLE. It works before anybody opens the menu, which offers the
        // rows of the unit later
        s.add(ModuleStep.of("PictureHolds", () -> {
            PictureHolds.use(new PictureHoldStore(app));
            PictureHolds.offer(ModelRows.of(Unit.model(), SystemProperties.get(HashRule.FIRMWARE_PROP, "")), ModelMenu.dbleInEveryFormat(Unit.model()));
        }));
        // the light under Lumen Core, and the screensaver that lowers it
        s.add(ModuleStep.of("Mt9681Core", () -> Mt9681Core.install(app)));
        s.add(ModuleStep.of("settle geometry", () -> {
            MenuHost.halThread().execute(() -> settleGeometry(SETTLE_TRIES));
            VendorEvents.whenConnected(loaded -> {                                // the vendor was not there yet, or has started again under a held key
                MotorThread.stopAll("the vendor is there");
                MenuHost.halThread().execute(() -> settleGeometry(SETTLE_TRIES));
            });
        }));
        s.add(ModuleStep.of("RemotePairing", () -> RemotePairing.install(app, new ProjectorRemoteHost())));
        // the vendor's focus events (stock SystemUI at its start): the auto keystone screen, the autofocus card, the wall colour
        s.add(ModuleStep.of("FocusEvents", () -> FocusEvents.install(app)));
        s.add(ModuleStep.of("EyeSwitch", () -> EyeSwitch.follow(app, "process start")));
        // the vendor's own HDMI-CEC wake flag (TV 52 / 53, written by the HDMI-CEC page as stock): a power off holds it off, the
        // next start puts it back; before it, once after an update, the stock defaults of the switches
        s.add(ModuleStep.of("CecVendorWake", () -> CecVendorWake.install(app, Mt9681Cec.vendorWake(), CecVendorWake.Writer.PAGE, 0,
                () -> CecStockDefaults.applyOnce(app))));
        s.add(ModuleStep.of("Mt9681AudioPath", () -> Mt9681AudioPath.install(app)));
        // after the path switch
        s.add(ModuleStep.of("SoundOutput", () -> SoundOutput.install(app, new ProfileSound(app) {
            @Override public boolean optical() { return PathSwitch.opticalJack(); }

            @Override public boolean formatOnArc() { return PathSwitch.onArc(); }

            @Override public boolean earcLinked() { return EarcLink.linked(); }
        })));
        s.add(ModuleStep.of("Mt9681Peq", () -> Mt9681Peq.install(app)));
        s.add(CommonSteps.bootSound(app));
        s.add(ModuleStep.of("HdmiRelink", () -> {
            HdmiRelink.install(app, new Mt9681RelinkHost());
            HdmiRelink.onNoSignal(SignalPanel::onNoSignal);               // the receiver's own look at it, for the problem report
        }));
        // Core API 8: the CEC history and the inputs' EDID, read only
        s.add(ModuleStep.of("HdmiCoreCaps", HdmiCoreCaps::install));
        s.add(ModuleStep.of("HdmiAudio", () -> HdmiAudio.install(app, Mt9681RelinkHost.audioSource())));
        s.add(ModuleStep.of("Mt9681InputWindow", () -> Mt9681InputWindow.install(app)));
        s.add(ModuleStep.of("SourceFollow", () -> SourceFollow.install(app)));
        // the vendor's audio events to the audio HAL, as the stock system service
        s.add(ModuleStep.of("VendorAudioRelay", () -> VendorAudioRelay.install(app)));
        s.add(ModuleStep.of("Mt9681Parts", () -> Mt9681Parts.start(app)));
        s.add(ModuleStep.of("PhoneRemote", () -> PhoneRemote.start(app)));
        s.add(ModuleStep.of("About", Mt9681Modules::about));
        // the steps of the fans for a Store module, on the models whose stock has them
        s.add(ModuleStep.of("FanFamily", () -> FanFamily.install(app)));
        // the 3D glasses with Bluetooth for a Store module, on a model that was calibrated for them. What an earlier process of this app has left between Android and the vendor goes first
        s.add(ModuleStep.of("GlassesFamily", () -> GlassesFamily.install(app)));
        s.add(CommonSteps.lumenCore(app));
        // the stock UI refresh rate: the launcher, settings, store, files and setup at 120 Hz on a model whose stock UI is a
        // 120 Hz one (the panels and tools of this app and the eye cover are translucent over the screen below)
        s.add(ModuleStep.of("UiRateFamily", () -> UiRateFamily.install(app, app.getPackageName(), EyeCover.GUARD)));
        s.add(ModuleStep.of("EarcLink", () -> EarcLink.install(app)));
        // Core's hdmi_audio: multichannel PCM in the inputs' EDID while eARC is up (a Store module asks it; the image's EDID
        // bridge lumen_edid binds the copies), the received PCM takes the vendor's own sound path
        s.add(ModuleStep.of("EarcPcm", () -> EarcPcm.install("dsp")));
        s.add(ModuleStep.of("DvBlackFamily", () -> dolbyBlack(app)));
        // the stock order of a sleep that Lumen starts: the vendor's sleep step before the power key (the stock prepare)
        s.add(ModuleStep.of("SleepSource", () -> {
            SleepSource.setVendorPrepare(VendorSleep::beforeSleep);
            VendorSleep.onStart(app);
        }));
        // and its stop before a power off, on a model whose stock was read. Not before a restart, although the stock sends it there too: it switches the USB hub off
        // (Msrv_Usb_Control::GoToShutdown of libxgimi), and we are later than the stock, so the kernel stops the USB controllers right behind it. On an X50 Ultra two of three
        // such restarts fell in xhci_mtk_shutdown_tv, and the boot loader keeps the projector off after a kernel panic. None of eight had before the stop was there
        s.add(ModuleStep.of("VendorHalt", () -> { if (ModelMenu.haltStop(Unit.model())) VendorHalt.install(app, VendorSleep::halt, false); }));
        s.add(ModuleStep.of("AiScenes", () -> AiScenes.install(app)));
        s.add(ModuleStep.of("IrisLooks", () -> IrisLooks.install(app)));
        // the game mode that goes on and off by itself, and what the user keeps in it
        s.add(ModuleStep.of("Mt9681Game", () -> Mt9681Game.install(app)));
        s.add(ModuleStep.of("menu values", () -> VendorEvents.whenConnected(loaded -> ProjectorMenu.moved())));     // an open page has those of the vendor before
        s.add(ModuleStep.of("TvEvents", Mt9681Modules::tvEvents));
        s.add(ModuleStep.of("Mt9681SwitchBlank", () -> Mt9681SwitchBlank.onStart(app)));
        // the picture values of every input (an option)
        s.add(ModuleStep.of("ProjectorMenu.installInputs", () -> ProjectorMenu.installInputs(app)));
        // the held gear in the game mode on HDMI. Its watcher looks every 3 s and asks the vendor and CEC only while an HDMI
        // session is on screen
        s.add(ModuleStep.of("GameMenu", () -> GameMenu.install(app, Family.gameIo(app), MenuHost.host(app))));
        s.add(ModuleStep.of("SignalPanel", () -> SignalPanel.install(app, new Mt9681SignalReader(() -> CustomPictures.ids(app)), new MenuSignalText())));
        s.add(ModuleStep.of("SensorPanel", () -> SensorPanel.install(app, new Mt9681SensorReader())));
        s.add(ModuleStep.of("diagnostics", () -> AppStore.add(new DiagnosticsRow(app, new Mt9681Diagnostics(app, FocusEvents.LOG)))));
        s.add(ModuleStep.of("WallColor", () -> {
            WallColor.install(app, new Mt9681WallColor());
            if (WallColor.available(app)) WallColorEntry.enter(WallColor::open);
        }));
        s.add(ModuleStep.of("Assistant", () -> Assistant.install(app, new AssistantHost(false))));
        s.add(CommonSteps.menuKeys(app));
        // the stock "Turn off screen": an off light of this boot stays ours, a mark from an earlier boot relights
        s.add(ModuleStep.of("Mt9681LampOff", () -> Mt9681LampOff.get(app)));
        // the power key, the power menu and the sleep timer
        s.add(ModuleStep.of("PowerActions", () -> PowerActions.install(app, new Mt9681SleepPath())));
        return s;
    }

    @Override public void bootCompleted(Context c) {
        AndroidBoot.run(c, "boot completed");
        ModuleStep.run("sound output", SoundOutput::onBootCompleted);
        ModuleStep.run("audio path", () -> Mt9681AudioPath.onBootCompleted(c));
        ModuleStep.run("eye switch", () -> EyeSwitch.follow(c, "boot completed"));
        ModuleStep.run("heat end", () -> HeatEnd.get(c).bootCompleted());
    }

    @Override public void screenOff(Context c) {
        ModuleStep.run("motors", () -> MotorThread.stopAll("screen off"));
        ModuleStep.run("HdmiWake off", HdmiWake::onScreenOff);
        ModuleStep.run("Mt9681Game off", () -> Mt9681Game.screen(false));
        ModuleStep.run("Mt9681LampOff off", () -> Mt9681LampOff.onScreenOff(c));
        ModuleStep.run("PowerKey off", () -> PowerKey.onScreenOff(c));        // a sleep timer that runs ends
        ModuleStep.run("VendorSleep off", () -> VendorSleep.onScreenOff(c));
    }

    @Override public void screenOn(Context c) {
        ModuleStep.run("HdmiWake on", HdmiWake::onScreenOn);
        ModuleStep.run("InputWindow on", () -> InputWindow.get().onScreenOn());
        ModuleStep.run("Mt9681AudioPath on", Mt9681AudioPath::onScreenOn);
        ModuleStep.run("Mt9681Game on", () -> Mt9681Game.screen(true));
        ModuleStep.run("Mt9681LampOff on", () -> Mt9681LampOff.onScreenOn(c));
        ModuleStep.run("VendorEvents on", VendorEvents::onScreenOn);
        ModuleStep.run("AiScenes on", AiScenes::onScreenOn);
        ModuleStep.run("IrisLooks on", IrisLooks::soon);
        ModuleStep.run("FocusEvents on", FocusEvents::onScreenOn);
        ModuleStep.run("Mt9681Parts on", Mt9681Parts::screenOn);
        ModuleStep.run("VendorSleep on", () -> VendorSleep.onScreenOn(c));
        ModuleStep.run("PowerKey on", () -> PowerKey.onScreenOn(c));
    }

    /** Settings > About, as the stock page: SystemManager 206 getMachineUsageTime(1) minutes, DisplayManager 176 getLightUsageInfo light_id 0 seconds and 37, the light engine. */
    private static void about() {
        XgimiSystemPage.install();
        AboutProvider.install(new AboutHost() {
            @Override public UsageHours usageHours() {
                UnitGmpf g = new UnitGmpf();
                return UsageHours.read(g::machineMinutes, g::lightUsageInfo, p -> Log.w(TAG, p));
            }

            @Override public String dlpImageLine() {
                try {
                    return new UnitGmpf().dlpImageVersion();
                } catch (Exception e) {
                    Log.w(TAG, "light engine line: " + e);
                    return null;
                }
            }
        });
    }

    /**
     * Who hears the vendor's TV events, in this order: the AI picture quality, the signal panel (a stable new signal may show its
     * card), the relink, the stock HDMI audio keys, the eARC link, the stock player's screen blank around a source switch, the
     * picture values of every input, the held picture values, the iris of SDR and of HDR, the game mode, the stock video format cards and the stock answer to an
     * IMAX picture.
     */
    private static void tvEvents() {
        TvEvents.add(AiScenes::onTvEvent);
        TvEvents.add(SignalPanel::onTvEvent);
        TvEvents.add(HdmiRelink::onTvEvent);
        TvEvents.add(HdmiAudio::onTvEvent);
        TvEvents.add(EarcLink::onTvEvent);
        TvEvents.add(Mt9681SwitchBlank::onTvEvent);
        TvEvents.add(ProjectorMenu::onTvEvent);
        TvEvents.add(AiScenes::checkHolds);
        TvEvents.add(IrisLooks::onTvEvent);
        TvEvents.add(Mt9681Game::onTvEvent);
        TvEvents.add(VideoFormat::onTvEvent);
        TvEvents.add(ImaxAnswer::onTvEvent);
        VendorEvents.whenConnected(AiScenes::connected);
        VendorEvents.whenConnected(loaded -> IrisLooks.soon());
        VendorEvents.install();
    }

    /**
     * Core's dv_black (Core API 11): the corrected Dolby Vision black floor from a RAM layer over the vendor's DV user files (the
     * image's EDID bridge has the verbs), and the matching floor in the inputs' EDID copies.
     */
    private static void dolbyBlack(Context app) {
        DvBlackFamily.install(app, new DvBlackFamily.Vendor() {
            @Override public boolean screenPage() { return ModelMenu.of(Unit.model()).has(FeatureId.PICTURE_DV_SCREEN); }

            @Override public boolean rebuild() throws Exception { return DolbyScreen.again(new ColorGmpf()); }

            @Override public void onScreen(Runnable r) { ColorSequences.afterDvSet = r; }
        });
    }

    /** What the geometry pages and motors of a dead process still owe, HAL thread. */
    private static void settleGeometry(int tries) {
        if (GeometryOwed.settle(new GeometryGmpf(), Mt9681Parts.owed()) > 0 && tries > 1) {
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> MenuHost.halThread().execute(() -> settleGeometry(tries - 1)), SETTLE_EVERY_MS);
        }
    }
}
