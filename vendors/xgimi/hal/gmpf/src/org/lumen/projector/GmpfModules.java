// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.TvEvents;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.audio.AudioPathReporter;
import org.lumen.projector.audio.Z9xAudioFixer;
import org.lumen.projector.cec.CecPolicy;
import org.lumen.projector.cec.CecVendorWake;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.power.PowerPolicy;
import org.lumen.projector.remote.ProjectorRemoteHost;
import org.lumen.projector.source.GmpfInputWindow;
import org.lumen.remote.RemotePairing;
import org.lumen.projector.ui.OverlayHost;

/**
 * The modules of the persistent process on the gmpf families of XGIMI (hidl-gmpf: Z9X and the RS 20 line, aidl-gmpf:
 * the Z9X HB), in their start order, and what they do at SCREEN_OFF / SCREEN_ON. The core's App starts the process and
 * asks its family for this list (Family.startModules, screenOff, screenOn), so the core compiles without a vendor
 *. The bodies are App's as they were (one shared list for both families).
 */
final class GmpfModules {
    private static final String TAG = "LumenProjector";
    /** The switches of HDMI-CEC and the vendor's wake flag are looked at this long after the start of the process. */
    private static final long CEC_START_MS = 15_000;

    private GmpfModules() {}

    /** App.startModules after HalController.start (main thread, once, after the user unlocked). */
    static void start(App app) {
        try {
            Z9xAudioFixer.install(app);
        } catch (Throwable t) {
            Log.e(TAG, "audio fixer install", t);
        }
        // ===== v6.3.1: media output path report to the vendor (IGmpf 59, stock audioserver behaviour) =====
        try { AudioPathReporter.install(app); } catch (Throwable t) { Log.e(TAG, "AudioPathReporter.install", t); }
        // the sound output (stock Sound > Sound output) and the CEC side of it, after the path switch
        org.lumen.audio.SoundOutput.install(app, sound(app));
        // the equalizer of the built-in speaker where the family has one, then the AI sound (61(3) + 63 per app)
        try { Family.installEqualizer(app); } catch (Throwable t) { Log.e(TAG, "equalizer", t); }
        try { org.lumen.projector.audio.AiSoundEngine.install(app); } catch (Throwable t) { Log.e(TAG, "AiSoundEngine.install", t); }
        // the vendor's TV events: one callback after every connect of the HAL, before the parts below add themselves
        try { org.lumen.projector.source.GmpfTvEvents.install(); } catch (Throwable t) { Log.e(TAG, "GmpfTvEvents.install", t); }
        try { AiScenePolicy.install(app); } catch (Throwable t) { Log.e(TAG, "AiScenePolicy.install", t); }
        // vendor sound-restore detector (the equalizer and the AI sub-mode are written again when the vendor wrote)
        try { org.lumen.projector.audio.VendorSoundWatch.install(app); } catch (Throwable t) { Log.e(TAG, "VendorSoundWatch.install", t); }
        try {
            OverlayHost.get(app);
        } catch (Throwable t) {
            Log.e(TAG, "OverlayHost", t);
        }
        try { AkOverlay.install(app); } catch (Throwable t) { Log.e(TAG, "AkOverlay.install", t); }
        org.lumen.control.android.PhoneRemote.start(app);   // the stock XGIMI phone app's remote (apps/core/lumen-control: discovery, connect, commands on the LAN)
        try { PowerPolicy.install(app); } catch (Throwable t) { Log.e(TAG, "PowerPolicy.install", t); }
        // Z9X HB beta6: a computer on USB keeps the projector out of deep sleep: say so once per connection (StrNotice)
        if (Family.STR_NOTICE) try { org.lumen.projector.power.StrNotice.install(app); } catch (Throwable t) { Log.e(TAG, "StrNotice.install", t); }
        // HDMI-CEC power: the vendor's wake flag (once after an update the stock defaults), the standby and the devices
        try {
            CecVendorWake.install(app, org.lumen.projector.cec.GmpfCecWake.INSTANCE, CecVendorWake.Writer.SWITCHES, CEC_START_MS,
                    () -> org.lumen.projector.cec.CecStockDefaults.applyOnce(app));
            CecPolicy.install(app, org.lumen.projector.power.StandbyController::exit);
        } catch (Throwable t) { Log.e(TAG, "HDMI-CEC", t); }
        // 2026-11-04: eARC the stock way (the HDMI ARC output while the vendor reports the eARC link, ARC back after);
        // EarcLink registers an audio device callback: when the family's audio policy answers (Z9X: AudioPorts)
        try {
            Family.whenAudioUp(app, "EarcLink", () -> org.lumen.projector.cec.EarcLink.install(app));
            TvEvents.add(org.lumen.projector.cec.EarcLink::onTvEvent);   // the vendor's eARC link event 11
        } catch (Throwable t) { Log.e(TAG, "EarcLink.install", t); }
        try { RemotePairing.install(app, new ProjectorRemoteHost()); } catch (Throwable t) { Log.e(TAG, "RemotePairing.install", t); }
        try { EyeGuard.install(app); } catch (Throwable t) { Log.e(TAG, "EyeGuard.install", t); }
        try { org.lumen.voice.Assistant.install(app, new org.lumen.projector.voice.AssistantHost()); } catch (Throwable t) { Log.e(TAG, "Assistant.install", t); }
        // ===== Lumen OS 1.0.2: optical zoom, close a session a dead process left open (connect hook) =====
        try { org.lumen.projector.panel.OpticalZoomPanel.install(app); } catch (Throwable t) { Log.e(TAG, "OpticalZoomPanel.install", t); }
        // Lumen OS 1.0.4: the rotation screen closes a session a dead process left open
        try { org.lumen.projector.panel.RotatePanel.install(app); } catch (Throwable t) { Log.e(TAG, "RotatePanel.install", t); }
        // the family's stock rule sets (Z9X: the AF card keys, the original frame rate row in 3D)
        try { Family.useStockRules(); } catch (Throwable t) { Log.e(TAG, "family stock rules", t); }
        // remote keys given a professional picture setting (lumen-menu ProKeys): app family's menu answers them
        try { org.lumen.projector.panel.ProjectorMenu.installKeys(app); } catch (Throwable t) { Log.e(TAG, "ProKeys", t); }
        // ===== v6.2 module "screensaver": lamp dim/restore guard (marker recovery, SCREEN_OFF restore) =====
        try { org.lumen.projector.dream.DreamLamp.install(app); } catch (Throwable t) { Log.e(TAG, "DreamLamp.install", t); }
        // ===== v6.5: the idle timeout is ours (dream, never an Android sleep; screensaver turn-off -> standby) =====
        try { org.lumen.projector.dream.IdleOwner.install(app); } catch (Throwable t) { Log.e(TAG, "IdleOwner.install", t); }
        // ===== v6.2 module "game": HDMI console recognition + auto game profile (no HAL call here) =====
        // the automatic console profile writes game settings by itself, so it starts only where the family's game mode
        // is on (Z9X HB: its GAME_MODE feature, since 2026-11-04, stock HB wires checked)
        // the removed option Allow picture mode in game mode (lumen-menu GamePictureFreePrefs): its old file goes
        try { org.lumen.projector.panel.GamePictureFreePrefs.forget(app); } catch (Throwable t) { Log.e(TAG, "game picture option", t); }
        if (Family.gameMode()) {
            // an old build's game mode Manual back to Auto once per HDMI input (core GameTypeAuto), where the family's Lumen
            // wrote Manual on console sessions; the console profile and the non game check run it, so it comes first
            if (Family.GAME_TYPE_AUTO_ONCE) {
                try { Family.installGameTypeOnce(app); } catch (Throwable t) { Log.e(TAG, "game type once", t); }
            }
            try { org.lumen.projector.game.GameProfile.install(app); } catch (Throwable t) { Log.e(TAG, "GameProfile.install", t); }
            // what the game mode keeps after the vendor's start: the latency levels the removed option Allow picture mode
            // in game mode held (core GamePicture) and the tone mapping the user set in a game (core GameHdr)
            try { Family.installGameKeeps(app); } catch (Throwable t) { Log.e(TAG, "game keeps", t); }
        }
        // the signal panel (apps/core/lumen-signal): app app's gmpf reader, a stable new HDMI signal may show the card
        try {
            org.lumen.signal.SignalPanel.install(app,
                    new org.lumen.projector.panel.GmpfSignalReader(raw -> Family.pictureNow(app, raw), org.lumen.projector.panel.GmpfTables::memcToken),
                    new org.lumen.projector.panel.MenuSignalText());
            TvEvents.add(org.lumen.signal.SignalPanel::onTvEvent);
        } catch (Throwable t) { Log.e(TAG, "SignalPanel.install", t); }
        // the sensor card (apps/core/lumen-sensors, a developer overlay): app app's gmpf reader
        try { org.lumen.sensors.SensorPanel.install(app, new org.lumen.projector.panel.GmpfSensorReader()); } catch (Throwable t) { Log.e(TAG, "SensorPanel.install", t); }
        // the wall colour adaptation (apps/core/lumen-wallcolor): the stock card, pattern and result bar over app app's HAL
        try { GmpfWallColor.install(app); } catch (Throwable t) { Log.e(TAG, "WallColor.install", t); }
        // the game menu (apps/core/lumen-gamemenu) with the family's io, which is null on a unit without the game mode
        try { org.lumen.projector.panel.GameMenu.install(app, Family.gameIo(app), Family.menuHost(app)); } catch (Throwable t) { Log.e(TAG, "GameMenu.install", t); }
        // ===== Lumen OS 1.0.3: the HDMI picture, the input window follows the sessions of the HDMI app (connect hook) =====
        try { GmpfInputWindow.install(app, ports(app)); } catch (Throwable t) { Log.e(TAG, "GmpfInputWindow.install", t); }
        // the watched HDMI device turns off: the projector follows it
        try { org.lumen.hdmi.SourceFollow.install(app); } catch (Throwable t) { Log.e(TAG, "SourceFollow.install", t); }
        try {
            org.lumen.hdmi.HdmiRelink.install(app, new org.lumen.projector.source.GmpfRelinkHost());
            TvEvents.add(org.lumen.hdmi.HdmiRelink::onTvEvent);   // signal reads only without a stable picture
        } catch (Throwable t) { Log.e(TAG, "HdmiRelink.install", t); }
        // Core API 12 (apps/LumenProjector/core panel.FamilyColorSpace): the professional picture page's colour space for
        // Lumen Core's capability colorspace (the Auto colour space module), before LumenCore.start
        try { org.lumen.projector.panel.FamilyColorSpace.install(); } catch (Throwable t) { Log.e(TAG, "FamilyColorSpace.install", t); }
        // Core API 8 (apps/LumenProjector/core HdmiCoreCaps): the CEC history of capability cec, the inputs' EDID read only
        try { org.lumen.projector.cec.HdmiCoreCaps.install(); } catch (Throwable t) { Log.e(TAG, "HdmiCoreCaps.install", t); }
        // the stock HDMI audio keys (every family's XRMService): their own thread, the input source read there
        try {
            org.lumen.hdmi.HdmiAudio.install(app, () -> Hal.readNow((g, g2) -> g.getCurrentInputSource()));
            TvEvents.add(org.lumen.hdmi.HdmiAudio::onTvEvent);
        } catch (Throwable t) { Log.e(TAG, "HdmiAudio.install", t); }
        // the stock video format behaviour (core video/VideoFormat): on these families the Dolby logos of the stock HDMI
        // player only; their stock system UI has no screen tip and the Z9X, the Z9X HB and the Play 6 no Dolby Vision
        // (the RS 20 Dolby Vision start and screen page: RESUME, not yet). Its own thread: the reads are
        // Hal.readNow on the caller's thread, as the HDMI audio keys
        try {
            java.util.concurrent.Executor lane = java.util.concurrent.Executors.newSingleThreadExecutor(
                    r -> new Thread(r, "lumen-video-format"));
            org.lumen.projector.video.VideoFormat.install(app, org.lumen.projector.video.VideoFormatRules.Model.parse(null),
                    lane, new org.lumen.projector.video.VideoFormat.Hal() {
                        @Override public int hdrType() throws Exception { return Hal.readNow((g, g2) -> g.getHdrType()); }
                        @Override public int dolbyDefaultMode() { return 0; }
                        @Override public void setDolbyDefaultMode(int mode) { }
                        @Override public int audioOutput() throws Exception { return Hal.readNow((g, g2) -> g.getAudioOutputRaw()); }
                        @Override public int soundProcessType() throws Exception { return Hal.readNow((g, g2) -> g.getSoundProcessRaw()); }
                    });
            TvEvents.add(org.lumen.projector.video.VideoFormat::onTvEvent);
        } catch (Throwable t) { Log.e(TAG, "VideoFormat.install", t); }
        // the picture values of every input (lumen-menu InputPictures, an option): a stable signal or a picture mode
        // event lets the input on screen take what a copy left for it; nothing stored = nothing read
        try {
            org.lumen.projector.panel.ProjectorMenu.installInputs(app);
            TvEvents.add(org.lumen.projector.panel.ProjectorMenu::onTvEvent);
        } catch (Throwable t) { Log.e(TAG, "ProjectorMenu.installInputs", t); }
        // the vendor's audio events to the audio HAL (as the stock system service of every family), each connection
        try {
            org.lumen.audio.VendorAudioRelay.install(app);
            Hal.addConnectedListener(() -> Hal.run((g, g2) -> {
                if (!g.hasAudioListener()) return;
                try {
                    g.setAudioListener(org.lumen.audio.VendorAudioRelay::onAudioEvent);
                    Log.i(TAG, "vendor audio event callback registered");
                } catch (Throwable t) {
                    Log.w(TAG, "vendor audio event callback: " + t);
                }
            }));
        } catch (Throwable t) { Log.e(TAG, "VendorAudioRelay.install", t); }
        // ===== v6.3 manual keystone: resume real-time keystone if a session could not (paused marker) =====
        try { org.lumen.projector.panel.ManualKeystonePanel.install(app); } catch (Throwable t) { Log.e(TAG, "ManualKeystonePanel.install", t); }
        // ===== Lumen OS 1.0: SetupBridge events, Recents boot-clean at user unlock =====
        try { org.lumen.projector.setup.SetupEvents.install(app); } catch (Throwable t) { Log.e(TAG, "SetupEvents.install", t); }
        // ===== Lumen OS 1.0.1: interface resolution (quick panel row, "Keep app resolution?" after a change) =====
        // the interface resolution row (quick panel extension) only where the family has it (Z9X HB: F.UI_RESOLUTION,
        // PENDING), as in the shared menu (SettingsRows); the property gate inside UiResolution stays as well
        if (Family.uiResolution()) {
            try { org.lumen.projector.display.UiResolution.install(app); } catch (Throwable t) { Log.e(TAG, "UiResolution.install", t); }
        }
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
     * SCREEN_OFF: stop a running focus move (best effort; KNOWN LIMITATION: usually too late, the
     * vendor ignores manualFocus(2) once the display is off, and POWER never reaches the app; the
     * vendor limit checks remain the backstop), close panels at once, then
     * PowerPolicy.onScreenOff. Main thread.
     */
    static void screenOff(Context c, HalController hal) {
        try { if (hal != null) hal.motor().stop(); } catch (Throwable t) { Log.w(TAG, "screen off motor: " + t); }
        try { OverlayHost.get(c).onScreenOff(); } catch (Throwable t) { Log.w(TAG, "screen off overlays: " + t); }
        try { PowerPolicy.onScreenOff(c.getApplicationContext()); } catch (Throwable t) { Log.w(TAG, "PowerPolicy.onScreenOff: " + t); }
        try { CecPolicy.onScreenOff(); } catch (Throwable t) { Log.w(TAG, "CecPolicy.onScreenOff: " + t); }
        try { org.lumen.projector.audio.AiSoundEngine.onScreenOff(); } catch (Throwable t) { Log.w(TAG, "AiSoundEngine.onScreenOff: " + t); }
        try { org.lumen.projector.audio.VendorSoundWatch.onScreenOff(); } catch (Throwable t) { Log.w(TAG, "VendorSoundWatch.onScreenOff: " + t); }
    }

    /** What lumen-audio's SoundOutput asks of these families. */
    private static org.lumen.audio.SoundOutput.Adapter sound(Context app) {
        return new org.lumen.projector.panel.ProfileSound(app) {
            @Override public void registerDevices(Context c, android.media.AudioDeviceCallback cb, android.os.Handler h) {
                Family.registerAudioDevices(c, cb, h, "SoundOutput");
            }

            @Override public org.lumen.audio.Jack jack() { return Family.hasJack() ? super.jack() : org.lumen.audio.Jack.NONE; }

            @Override public boolean earcLinked() { return org.lumen.projector.cec.EarcLink.linked(); }
        };
    }

    /** SCREEN_ON: PowerPolicy.onScreenOn and the modules that follow it. Main thread. */
    static void screenOn(Context c) {
        try { PowerPolicy.onScreenOn(c.getApplicationContext()); } catch (Throwable t) { Log.w(TAG, "PowerPolicy.onScreenOn: " + t); }
        try { CecPolicy.onScreenOn(); } catch (Throwable t) { Log.w(TAG, "CecPolicy.onScreenOn: " + t); }
        try { AudioPathReporter.onScreenOn(); } catch (Throwable t) { Log.w(TAG, "AudioPathReporter.onScreenOn: " + t); }
        try { org.lumen.projector.audio.AiSoundEngine.onScreenOn(); } catch (Throwable t) { Log.w(TAG, "AiSoundEngine.onScreenOn: " + t); }
        try { org.lumen.projector.audio.VendorSoundWatch.onScreenOn(); } catch (Throwable t) { Log.w(TAG, "VendorSoundWatch.onScreenOn: " + t); }
        InputWindow.get().onScreenOn();
        try { AiScenePolicy.reassert("screen on"); } catch (Throwable t) { Log.w(TAG, "AiScenePolicy: " + t); }
    }
}
