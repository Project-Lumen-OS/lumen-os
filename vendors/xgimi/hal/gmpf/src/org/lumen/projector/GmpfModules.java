// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.os.Handler;
import android.util.Log;

import org.lumen.about.AboutHost;
import org.lumen.about.AboutProvider;
import org.lumen.about.UsageHours;
import org.lumen.audio.Jack;
import org.lumen.audio.SoundOutput;
import org.lumen.hdmi.HdmiAudio;
import org.lumen.hdmi.HdmiRelink;
import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.SourceFollow;
import org.lumen.hdmi.TvEvents;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.audio.AiSoundEngine;
import org.lumen.projector.audio.GmpfAudioPath;
import org.lumen.projector.audio.MuteFixer;
import org.lumen.projector.audio.VendorSoundWatch;
import org.lumen.projector.cec.CecPolicy;
import org.lumen.projector.cec.CecStockDefaults;
import org.lumen.projector.cec.CecVendorWake;
import org.lumen.projector.cec.EarcLink;
import org.lumen.projector.cec.GmpfCecWake;
import org.lumen.projector.cec.HdmiCoreCaps;
import org.lumen.projector.dream.DreamLamp;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.game.GamePrefs;
import org.lumen.projector.game.GmpfGame;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.host.CommonSteps;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.panel.FamilyColorSpace;
import org.lumen.projector.panel.GameMenu;
import org.lumen.projector.panel.GamePictureFreePrefs;
import org.lumen.projector.panel.GmpfCorners;
import org.lumen.projector.panel.GmpfSensorReader;
import org.lumen.projector.panel.GmpfSignalReader;
import org.lumen.projector.panel.GmpfTables;
import org.lumen.projector.panel.GmpfZoom;
import org.lumen.projector.panel.MenuSignalText;
import org.lumen.projector.panel.ProfileSound;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.panel.XgimiSystemPage;
import org.lumen.projector.power.GmpfHeat;
import org.lumen.projector.power.HeatEnd;
import org.lumen.projector.power.PowerPolicy;
import org.lumen.projector.power.StandbyController;
import org.lumen.projector.remote.ProjectorRemoteHost;
import org.lumen.projector.setup.SetupEvents;
import org.lumen.projector.source.BootSourceMove;
import org.lumen.projector.source.GmpfInputWindow;
import org.lumen.projector.source.GmpfRelinkHost;
import org.lumen.projector.source.GmpfTvEvents;
import org.lumen.projector.sys.AndroidBoot;
import org.lumen.projector.sys.SystemFixes;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.video.VideoFormat;
import org.lumen.projector.video.VideoFormatRules;
import org.lumen.projector.voice.AssistantHost;
import org.lumen.remote.RemotePairing;
import org.lumen.sensors.SensorPanel;
import org.lumen.signal.SignalPanel;
import org.lumen.system.UnitModel;
import org.lumen.voice.Assistant;
import org.lumen.xgimi.audio.PathSwitch;
import org.lumen.xgimi.audio.VendorAudioRelay;
import org.lumen.xgimi.phone.PhoneRemote;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * The parts of the projector app on the gmpf families of XGIMI (the Z9X and the RS 20 line over HIDL, the HB over AIDL), in one
 * start order. What differs between the two is their Family, and {@code own}: the steps that only one of them has.
 */
final class GmpfModules implements ProjectorModules {
    private static final String TAG = "LumenProjector";
    /** The switches of HDMI-CEC and the vendor's wake flag are looked at this long after the start of the process. */
    private static final long CEC_START_MS = 15_000;

    private final ModuleStep[] own;

    GmpfModules(ModuleStep... own) { this.own = own; }

    /** The session with the vendor begins, also before the unlock: it waits for the end of the boot and for the light by itself. */
    @Override public void processStart(App app) {
        ModuleStep.run("family tables", () -> Family.init(app, UnitModel.code()));
        ModuleStep.run("GmpfHeat", () -> GmpfHeat.install(app));
        HalController.get(app).start();
    }

    /** The HB starts before the user has unlocked the projector, the others with the unlock. */
    @Override public void whenReady(App app, Runnable start) {
        if (!Family.DIRECT_BOOT || app.unlocked()) start.run();
        else app.atUnlock(start);
    }

    @Override public List<ModuleStep> steps(App app) {
        List<ModuleStep> s = new ArrayList<>();
        s.add(ModuleStep.of("MuteFixer", () -> MuteFixer.install(app)));
        // the path that the media take, told to the vendor as the stock audioserver does (IGmpf 59)
        s.add(ModuleStep.of("GmpfAudioPath", () -> GmpfAudioPath.install(app)));
        // after the path switch
        s.add(ModuleStep.of("SoundOutput", () -> SoundOutput.install(app, sound(app))));
        s.add(CommonSteps.bootSound(app));
        // the equalizer of the built-in speaker where the family has one, then the AI sound (61(3) + 63 per app)
        s.add(ModuleStep.of("equalizer", () -> Family.installEqualizer(app)));
        s.add(ModuleStep.of("AiSoundEngine", () -> AiSoundEngine.install(app)));
        // the vendor's TV events: one callback after every connect of the HAL, before the parts below add themselves
        s.add(ModuleStep.of("GmpfTvEvents", GmpfTvEvents::install));
        s.add(ModuleStep.of("AiScenePolicy", () -> AiScenePolicy.install(app)));
        // the vendor restores its sound by itself: the equalizer and the AI sound are written again then
        s.add(ModuleStep.of("VendorSoundWatch", () -> VendorSoundWatch.install(app, HalController.get(app).client()::soundWrittenAt)));
        s.add(ModuleStep.of("OverlayHost", () -> OverlayHost.get(app)));
        s.add(ModuleStep.of("AkOverlay", () -> AkOverlay.install(app)));
        s.add(ModuleStep.of("PhoneRemote", () -> PhoneRemote.start(app)));
        s.add(ModuleStep.of("PowerPolicy", () -> PowerPolicy.install(app)));
        // HDMI-CEC: the vendor's wake flag (once after an update the stock defaults), the standby and the devices
        s.add(ModuleStep.of("HDMI-CEC", () -> {
            CecVendorWake.install(app, GmpfCecWake.INSTANCE, CecVendorWake.Writer.SWITCHES, CEC_START_MS, () -> CecStockDefaults.applyOnce(app));
            CecPolicy.install(app, StandbyController::exit);
        }));
        // it registers an audio device callback: when the family's audio policy answers
        s.add(ModuleStep.of("EarcLink", () -> {
            Family.whenAudioUp(app, "EarcLink", () -> EarcLink.install(app));
            TvEvents.add(EarcLink::onTvEvent);                            // the vendor's eARC link event 11
        }));
        s.add(ModuleStep.of("RemotePairing", () -> RemotePairing.install(app, new ProjectorRemoteHost())));
        s.add(ModuleStep.of("EyeGuard", () -> EyeGuard.install(app)));
        s.add(ModuleStep.of("Assistant", () -> Assistant.install(app, new AssistantHost(false))));
        // the zoom and the screens that only some models have close a session that a dead process left open (connect hooks)
        s.add(ModuleStep.of("GmpfZoom", () -> GmpfZoom.install(app)));
        for (GmpfPart p : Parts.ALL) s.add(ModuleStep.of("part " + p.screen(), () -> p.start(app)));
        s.add(ModuleStep.of("family", () -> Family.start(app)));
        s.add(CommonSteps.menuKeys(app));
        // the light that a screensaver dimmed comes back; the idle time is ours (a screensaver, never a sleep of Android)
        s.add(ModuleStep.of("DreamLamp", () -> DreamLamp.install(app)));
        s.add(ModuleStep.of("Screensaver", () -> Screensaver.install(app, DreamLamp.LIGHT)));
        // the removed option Allow picture mode in game mode and the menu's copies of vendor values: their old entries go
        s.add(ModuleStep.of("old game values", () -> {
            GamePictureFreePrefs.forget(app);
            GamePrefs.forgetCopies(app);
        }));
        // the game mode that goes on and off by itself writes to the vendor, so it starts only where the family's game mode is on
        if (Family.gameMode()) s.add(ModuleStep.of("GmpfGame", () -> GmpfGame.install(app)));
        // the signal panel: a stable new HDMI signal may show its card
        s.add(ModuleStep.of("SignalPanel", () -> {
            SignalPanel.install(app, new GmpfSignalReader(Family.picture(app), GmpfTables::memcToken), new MenuSignalText());
            TvEvents.add(SignalPanel::onTvEvent);
        }));
        s.add(ModuleStep.of("SensorPanel", () -> SensorPanel.install(app, new GmpfSensorReader())));
        s.add(ModuleStep.of("WallColor", () -> GmpfWallColor.install(app)));
        // the family's io is null on a unit without the game mode
        s.add(ModuleStep.of("GameMenu", () -> GameMenu.install(app, Family.gameIo(app), Family.menu().windows(app))));
        // the input on the video window follows the sessions of the HDMI app (connect hook)
        s.add(ModuleStep.of("GmpfInputWindow", () -> GmpfInputWindow.install(app, ports(app))));
        s.add(ModuleStep.of("SourceFollow", () -> SourceFollow.install(app)));
        s.add(ModuleStep.of("HdmiRelink", () -> {
            HdmiRelink.install(app, new GmpfRelinkHost());
            HdmiRelink.onNoSignal(SignalPanel::onNoSignal);               // the receiver's own look at it, for the problem report
            TvEvents.add(HdmiRelink::onTvEvent);                          // signal reads only without a stable picture
        }));
        // what Lumen Core offers the modules, before its start: the colour space, the CEC history and the inputs' EDID
        s.add(ModuleStep.of("FamilyColorSpace", FamilyColorSpace::install));
        s.add(ModuleStep.of("HdmiCoreCaps", HdmiCoreCaps::install));
        // the stock HDMI audio keys: their own thread, the input source read there
        s.add(ModuleStep.of("HdmiAudio", () -> {
            HdmiAudio.install(app, () -> Hal.readNow((g, g2) -> g.getCurrentInputSource()));
            TvEvents.add(HdmiAudio::onTvEvent);
        }));
        s.add(ModuleStep.of("VideoFormat", () -> videoFormat(app)));
        // the picture values of every input: a stable signal or a picture mode event lets the input on screen take what a copy
        // left for it; nothing stored = nothing read
        s.add(ModuleStep.of("ProjectorMenu.installInputs", () -> {
            ProjectorMenu.installInputs(app);
            TvEvents.add(ProjectorMenu::onTvEvent);
        }));
        s.add(ModuleStep.of("menu values", () -> Hal.addConnectedListener(ProjectorMenu::moved)));     // an open page has those of the vendor before
        // the vendor's audio events to the audio HAL, as the stock system service; at every connection
        s.add(ModuleStep.of("VendorAudioRelay", () -> {
            VendorAudioRelay.install(app);
            VendorCallback.keep(TAG, "the callback for the audio events", (g, g2) -> {
                if (g.hasAudioListener()) g.setAudioListener(VendorAudioRelay::onAudioEvent);
            });
        }));
        // the real-time keystone goes on if a session of the corners could not say so (connect hook)
        s.add(ModuleStep.of("GmpfCorners", () -> GmpfCorners.install(app)));
        s.add(ModuleStep.of("SetupEvents", () -> SetupEvents.install(app)));
        for (ModuleStep o : own) s.add(o);
        s.add(ModuleStep.of("About", () -> about(app)));
        s.add(CommonSteps.lumenCore(app));
        return s;
    }

    /** The vendor is often connected before the parts start (a restart of the app, the start before the unlock): their connect hooks run now, once. */
    @Override public void started(App app) { HalController.get(app).runLateConnectHooks(); }

    @Override public void bootHeard(Context c) { HalController.get(c).onBootCompleted(); }

    @Override public void bootCompleted(Context c) {
        // an unattended reset (0xF1, no wake source) powers off again
        ModuleStep.run("boot-dark", () -> StandbyController.onBootCompleted(c));
        ModuleStep.run("power-on source", () -> BootSourceMove.onBootCompleted(c));
        AndroidBoot.run(c, "boot completed");
        ModuleStep.run("audio", () -> MuteFixer.onBootCompleted(c));
        ModuleStep.run("audio path", () -> GmpfAudioPath.onBootCompleted(c));
        ModuleStep.run("sound output", SoundOutput::onBootCompleted);
        ModuleStep.run("AI sound", () -> AiSoundEngine.onBootCompleted(c));           // after the vendor restored its own
        ModuleStep.run("SystemFixes", () -> SystemFixes.onBoot(c.getApplicationContext()));
        ModuleStep.run("heat end", () -> HeatEnd.get(c).bootCompleted());
    }

    /** A focus move stops, usually too late: the vendor ignores it once the display is off, and its own limits remain. */
    @Override public void screenOff(Context c) {
        ModuleStep.run("motor", () -> HalController.get(c).motor().stop());
        ModuleStep.run("overlays", () -> OverlayHost.get(c).onScreenOff());
        ModuleStep.run("PowerPolicy off", () -> PowerPolicy.onScreenOff(c.getApplicationContext()));
        ModuleStep.run("CecPolicy off", CecPolicy::onScreenOff);
        ModuleStep.run("AiSoundEngine off", AiSoundEngine::onScreenOff);
        ModuleStep.run("VendorSoundWatch off", VendorSoundWatch::onScreenOff);
        ModuleStep.run("GmpfGame off", () -> GmpfGame.screen(false));
    }

    @Override public void screenOn(Context c) {
        ModuleStep.run("PowerPolicy on", () -> PowerPolicy.onScreenOn(c.getApplicationContext()));
        ModuleStep.run("CecPolicy on", CecPolicy::onScreenOn);
        ModuleStep.run("GmpfAudioPath on", GmpfAudioPath::onScreenOn);
        ModuleStep.run("AiSoundEngine on", AiSoundEngine::onScreenOn);
        ModuleStep.run("VendorSoundWatch on", VendorSoundWatch::onScreenOn);
        ModuleStep.run("InputWindow on", () -> InputWindow.get().onScreenOn());
        ModuleStep.run("AiScenePolicy on", () -> AiScenePolicy.reassert("screen on"));
        ModuleStep.run("GmpfGame on", () -> GmpfGame.screen(true));
    }

    /** Settings > About. A call that the vendor of this projector lacks (RS 20 v1.6.52: no machine time) sends nothing and has no row. */
    private static void about(Context app) {
        XgimiSystemPage.install();
        AboutProvider.install(new AboutHost() {
            @Override public UsageHours usageHours() {
                Gmpf2Client g2 = HalController.get(app).client2();
                return UsageHours.read(g2::machineMinutes, g2::lightUsageInfo, p -> Log.w(TAG, p));
            }
        });
    }

    /** HDMI 1 and 2 of these projectors, and what the family's stock player does as it starts. */
    private static GmpfInputWindow.Model ports(Context app) {
        return new GmpfInputWindow.Model() {
            @Override public int sourceOf(int port) {
                return port == 1 ? GmpfBase.SOURCE_HDMI1 : port == 2 ? GmpfBase.SOURCE_HDMI2 : -1;
            }

            @Override public void beforePort(GmpfBase<?> g) { Family.onHdmiPlayerStart(app, (GmpfClient) g); }
        };
    }

    /**
     * The stock video format behaviour: on these families the Dolby logos of the stock HDMI player only, and Lumen's mark of
     * HDR10+; their stock system UI has no screen tip, and the Z9X and the HB no Dolby Vision (the RS 20 Dolby Vision start and
     * screen page: not yet). Its own thread: the reads are Hal.readNow on the caller's thread.
     */
    static void videoFormat(Context app) {
        Executor lane = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-video-format"));
        VideoFormat.install(app, VideoFormatRules.Model.parse(null), lane, new VideoFormat.Hal() {
            @Override public int hdrType() throws Exception { return Hal.readNow((g, g2) -> g.getHdrType()); }

            @Override public int dolbyDefaultMode() { return 0; }

            @Override public void setDolbyDefaultMode(int mode) { }

            @Override public int audioOutput() throws Exception { return Hal.readNow((g, g2) -> g.getAudioOutputRaw()); }

            @Override public int soundProcessType() throws Exception { return Hal.readNow((g, g2) -> g.getSoundProcessRaw()); }
        });
        TvEvents.add(VideoFormat::onTvEvent);
    }

    /** What lumen-audio's SoundOutput asks of these families. */
    private static SoundOutput.Adapter sound(Context app) {
        return new ProfileSound(app) {
            @Override public void registerDevices(Context c, AudioDeviceCallback cb, Handler h) {
                Family.registerAudioDevices(c, cb, h, "SoundOutput");
            }

            @Override public Jack jack() { return Family.hasJack() ? super.jack() : Jack.NONE; }

            @Override public boolean optical() { return PathSwitch.opticalJack(); }

            @Override public boolean formatOnArc() { return PathSwitch.onArc(); }

            @Override public boolean earcLinked() { return EarcLink.linked(); }
        };
    }
}
