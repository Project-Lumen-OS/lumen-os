// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.Manifest;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.hal.GmpfModel;
import org.lumen.hdmi.TvEvents;
import org.lumen.projector.cec.EarcLink;
import org.lumen.projector.dble.DbleLease;
import org.lumen.projector.dble.DbleStrength;
import org.lumen.projector.frames.FrameHub;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.remote.RemotePairing;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.PowerKey;

/**
 * Process start (persistent: during boot). On the Lumen X50 image only: the remote pairing (merged X50Remote), the
 * one-line permission self-check, the boot sync of persist.sys.humandetect.enable to the vendor's switch 62
 * ({@link #followEyeSwitch}) and the eye-protection state for the installer (LumenDsuInstall refuses to install Lumen
 * while the stock switch reads off: sys.lumen.eye). Standby (ACTION_SCREEN_OFF, only for receivers registered
 * at run time, hence here in the persistent process) drops a sleep timer that runs (PowerKey.onScreenOff).
 * x50-hdmi: the sound output and format (lumen-audio SoundOutput), the vendor sound path and the chip levels (AudioPath: lumen-audio),
 * the HDMI video window (X50InputWindow) and the eARC link (EarcLink); SCREEN_ON re-checks the path and the CEC System Audio.
 * The shared game menu (X50Menu.installGameMenu: lumen-gamemenu GameMenu with X50GameIo in the activity host). The stock
 * AI picture quality (X50AiPq: scene 16 over AI, reset at SCREEN_ON). The vendor's TV events (tvEvents).
 */
public final class App extends Application implements org.lumen.about.AboutHost {
    static final String TAG = "LumenProj";

    /** the About FPGA row (lumen-about AboutHost): the light engine line of DisplayManager 37, null off the X50 image */
    @Override public String dlpImageLine() {
        if (!isX50()) return null;
        try {
            return hal().dlpImageVersion();
        } catch (Exception e) {
            Log.w(TAG, "light engine line: " + e);
            return null;
        }
    }

    /**
     * The About projector hours and light source hours (lumen-about AboutHost), as the stock About page: SystemManager
     * 206 getMachineUsageTime(1) minutes and DisplayManager 176 getLightUsageInfo light_id 0 seconds; a read that fails
     * leaves its row out, NONE off the X50 image.
     */
    @Override public org.lumen.about.UsageHours usageHours() {
        if (!isX50()) return org.lumen.about.UsageHours.NONE;
        return org.lumen.about.UsageHours.read(() -> hal().machineMinutes(), () -> hal().lightUsageInfo(),
                p -> Log.w(TAG, p));
    }

    /** ScreensaverIdle once per data partition (device protected prefs: the app starts before the user unlocks). */
    private void screensaverAtIdleOnce() {
        android.content.SharedPreferences p = createDeviceProtectedStorageContext()
                .getSharedPreferences("lumen_screensaver", MODE_PRIVATE);
        if (p.getBoolean("idle_v1", false)) return;
        if (org.lumen.system.ScreensaverIdle.apply(this)) p.edit().putBoolean("idle_v1", true).apply();
    }

    /** A Lumen Core from the Store that keeps failing starts nothing here and waits for the watchdog. */
    private boolean mQuiet;

    /** Before the providers of the app and everything else that can fail. */
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        mQuiet = org.lumen.core.android.RollbackWatch.first(this);
        try {
            ModelMenu.load(getAssets()::open);   // what the stock of this model has; the providers answer from it
        } catch (Exception e) {
            Log.e(TAG, "the tables of the model cannot be read, its picture and light rows stay off", e);
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        if (mQuiet) return;
        // the preferences files of images before the round 2 rename move to their names (LegacyPrefs)
        org.lumen.system.LegacyPrefs.migrate(this);
        if (!isX50()) {
            Log.w(TAG, "not the Lumen X50 image (ro.lumen.device " + SystemProperties.get("ro.lumen.device", "")
                    + ", ro.boot.xgimi.modelname " + SystemProperties.get("ro.boot.xgimi.modelname", "") + "): idle");
            return;
        }
        boolean scan = checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
        boolean conn = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        Log.i(TAG, "permissions: BLUETOOTH_SCAN " + scan + ", BLUETOOTH_CONNECT " + conn + ", uid " + android.os.Process.myUid());
        GeometryOwed.install(OwedStore.calls(this));   // before any page: closes a dead process owed (GeometryOwed)
        PictureHoldStore picture = new PictureHoldStore(this);
        PictureHolds.use(picture);                      // the user's option Same contrast and DBLE everywhere
        IrisLight.use(picture);                         // the user's option Allow lowering brightness at F5.5 and F7
        installLight();                                 // Full frame to black, Dynamic laser: Store modules on Lumen Core
        X50Menu.halThread().execute(() -> settleGeometry(3));
        RemotePairing.install(this, new X50RemoteHost());
        // the vendor's focus events (stock SystemUI at its start): the autofocus card and the wall colour messages
        X50FocusEvents.install(this);
        new Thread(() -> followEyeSwitch("process start"), "lumen-eye-sync").start();
        // the idle time starts the screensaver (2026-12-07: the Gallery by itself), once (lumen-system ScreensaverIdle)
        new Thread(this::screensaverAtIdleOnce, "lumen-screensaver-idle").start();
        // the stock HDMI-CEC defaults (apps/core/lumen-cec): a reset line of this device once after the update
        new Thread(() -> org.lumen.projector.cec.CecStockDefaults.applyOnce(this), "lumen-cec-defaults").start();
        // the vendor's own HDMI-CEC wake flag (TV 52 / 53, written by the HDMI-CEC page as stock): a power off holds it
        // off, the next start puts it back (lumen-cec CecVendorWake)
        org.lumen.projector.cec.CecVendorWake.install(this, X50Cec.vendorWake(), org.lumen.projector.cec.CecVendorWake.Writer.PAGE,
                "lumen-cec-wake");
        AudioPath.install(this);
        org.lumen.audio.SoundOutput.install(this, new org.lumen.projector.panel.ProfileSound(this) {   // after the path switch
            @Override public boolean earcLinked() { return EarcLink.linked(); }
        });
        try {
            org.lumen.hdmi.HdmiRelink.install(this, new X50RelinkHost());   // the cable replug (apps/core/lumen-hdmi)
        } catch (Throwable t) {
            Log.e(TAG, "HdmiRelink.install", t);
        }
        try {
            org.lumen.projector.cec.HdmiCoreCaps.install();   // Core API 8: the CEC history and the inputs' EDID, read only
        } catch (Throwable t) {
            Log.e(TAG, "HdmiCoreCaps.install", t);
        }
        try {
            org.lumen.hdmi.HdmiAudio.install(this, X50RelinkHost.audioSource());   // the stock HDMI audio keys
        } catch (Throwable t) {
            Log.e(TAG, "HdmiAudio.install", t);
        }
        X50InputWindow.install(this);
        org.lumen.hdmi.SourceFollow.install(this);   // the watched HDMI device turns off: the projector follows it
        org.lumen.audio.VendorAudioRelay.install(this);   // the vendor's audio events to the audio HAL (as the stock system service)
        X50Serial.install(this);   // the stock serial port control's events (USB to RS-232 adapter)
        org.lumen.control.android.PhoneRemote.start(this);   // the stock XGIMI phone app's remote (apps/core/lumen-control: discovery, connect, commands on the LAN)
        // Lumen Core, the door of Lumen Store modules (apps/core/lumen-core): the same menu engine
        org.lumen.core.android.LumenCore.start(this, () -> org.lumen.projector.panel.ProjectorMenu.remote(this),
                org.lumen.projector.panel.ProjectorMenu::built);
        try {
            // the stock UI refresh rate: the launcher, settings, store, files and setup at 120 Hz on a model whose stock
            // UI is a 120 Hz one (the panels and tools of this app and the eye cover are translucent over the screen below)
            org.lumen.projector.refresh.UiRateFamily.install(this, getPackageName(), Menu.EYEGUARD_PKG);
        } catch (Throwable t) {
            Log.e(TAG, "UiRateFamily.install", t);
        }
        EarcLink.install(this);
        // Lumen Core's hdmi_audio: multichannel PCM in the inputs' EDID while eARC is up (a Store module asks it; the
        // image's EDID bridge lumen_edid binds the copies), the received PCM takes the vendor's own sound path
        org.lumen.projector.cec.EarcPcm.install("dsp");
        // Lumen Core's dv_black (Core API 11): the corrected Dolby Vision black floor from a RAM layer over the vendor's
        // DV user files (the same bridge's dv verbs), and the matching floor in the inputs' EDID copies
        org.lumen.projector.dv.DvBlackFamily.install(this, new org.lumen.projector.dv.DvBlackFamily.Vendor() {
            @Override public boolean screenPage() {
                return ModelMenu.of(bootModel()).has(org.lumen.menu.FeatureId.PICTURE_DV_SCREEN);
            }

            @Override public boolean rebuild() throws Exception { return ColorSequences.dvRebuild(hal()); }

            @Override public void onScreen(Runnable r) { ColorSequences.afterDvSet = r; }
        });
        // the stock order of a sleep Lumen starts: the vendor's sleep step before the power key (the stock prepare)
        org.lumen.hdmi.SleepSource.setVendorPrepare(X50Sleep::beforeSleep);
        try {
            X50AiPq.install(this);   // the stock AI picture quality: scene 16 over AI (XRMService AIPQ)
        } catch (Throwable t) {
            Log.e(TAG, "ai picture install", t);
        }
        tvEvents();
        // the picture values of every input (lumen-menu InputPictures, an option)
        org.lumen.projector.panel.ProjectorMenu.installInputs(this);
        try {
            X50Menu.installGameMenu(this);   // the shared game menu: held gear on HDMI game mode
        } catch (Throwable t) {
            Log.e(TAG, "game menu install", t);
        }
        try {
            org.lumen.voice.Assistant.install(this, new X50VoiceHost());   // the mic key: the assistant, or Lumen Home's search
        } catch (Throwable t) {
            Log.e(TAG, "voice assistant install", t);
        }
        try {
            org.lumen.projector.panel.ProjectorMenu.installKeys(this);   // remote keys given a professional setting
        } catch (Throwable t) {
            Log.e(TAG, "professional settings keys", t);
        }
        // the stock "Turn off screen": an off light of this boot stays ours, a mark from an earlier boot relights
        try {
            X50LampOff.get(this);
            PowerActions.install(this, new X50KeySleep());   // the power key, the power menu and the sleep timer
        } catch (Throwable t) {
            Log.e(TAG, "turn off screen restore", t);
        }
        IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screen.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                    X50LampOff.onScreenOff(c);
                    PowerKey.onScreenOff(c);
                    X50Sleep.onScreenOff(c);
                }
                if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                    org.lumen.hdmi.InputWindow.get().onScreenOn();
                    AudioPath.onScreenOn();
                    X50LampOff.onScreenOn(c);
                    X50VendorEvents.onScreenOn();
                    X50AiPq.onScreenOn();
                    X50FocusEvents.onScreenOn();
                    X50Serial.onScreenOn();
                    X50Sleep.onScreenOn(c);
                    PowerKey.onScreenOn(c);
                }
            }
        }, screen, Context.RECEIVER_NOT_EXPORTED);
    }

    /**
     * The vendor's TV events (lumen-hdmi TvEvents) and who hears them, in this order: the AI picture quality, the signal
     * panel (a stable new signal may show its card), the relink, the stock HDMI audio keys, the eARC link, the stock player's
     * screen blank around a source switch, its game mode close, the picture values of every input, the held picture values,
     * the game mode start from ALLM, the stock video format cards and the stock answer to an IMAX picture.
     */
    private static void tvEvents() {
        TvEvents.add(X50AiPq::onTvEvent);
        TvEvents.add(org.lumen.signal.SignalPanel::onTvEvent);
        TvEvents.add(org.lumen.hdmi.HdmiRelink::onTvEvent);
        TvEvents.add(org.lumen.hdmi.HdmiAudio::onTvEvent);
        TvEvents.add(EarcLink::onTvEvent);
        TvEvents.add(X50SwitchScreen::onTvEvent);
        TvEvents.add(X50NonGameClose::onTvEvent);
        TvEvents.add(org.lumen.projector.panel.ProjectorMenu::onTvEvent);
        TvEvents.add(X50AiPq::checkHolds);
        TvEvents.add(X50GameAuto::onTvEvent);
        TvEvents.add(org.lumen.projector.video.VideoFormat::onTvEvent);
        TvEvents.add(ImaxAnswer::onTvEvent);
        X50VendorEvents.install(X50AiPq::connected);
    }

    /**
     * The light under Lumen Core: Turn off light on black frames and Dynamic laser
     * are Lumen Store modules whose algorithms run in their own processes; Core holds the family's light
     * (X50CoreLight: DM 116 runtime dim, picture mute off and on) with its limits, the RAM marks of what a module left
     * off or dimmed (a restart of this app gives it back; a reboot brings the stored light back by itself) and the kill
     * switch, and the one frame capture (X50ModuleCaps over VssFrames). The modules declare their own rows
     * (2026-12-12: installed = on); Core binds a module while its run row is on and Android is awake (ModuleRuns) and
     * gives it this family's light; Dynamic laser holds the vendor's dynamic black off through the dble lease.
     */
    private void installLight() {
        org.lumen.aipq.BlackFrame.Tuning capture = org.lumen.aipq.BlackFrame.Tuning.parse(tuning("lumen_aipq/black_frame.tsv"),
                problems());
        DimHal hal = X50CoreLight.dimHal();
        X50CoreLight.Off off = X50LampOff.blackFrameLight(this);
        org.lumen.core.LightGovernor light = org.lumen.core.android.LumenCore.light(
                new X50CoreLight(new X50DynamicLight.Light(hal, () -> "1".equals(SystemProperties.get(BLACK_FRAME_OFF, ""))), off),
                X50CoreLight.LIMITS, new org.lumen.core.LightGovernor.Journal() {
                    @Override public boolean owed(String kind) { return "1".equals(SystemProperties.get(mark(kind), "")); }

                    @Override public void owe(String kind, boolean held) { SystemProperties.set(mark(kind), held ? "1" : "0"); }
                });
        X50CoreLight.governedBy(light);
        org.lumen.core.android.LumenCore.lightThread(X50Menu.halThread(), firstStartOfBoot());
        X50DynamicLight.install(hal, new X50DynamicLight.Mark() {
            @Override public String get() { return SystemProperties.get(DYNAMIC_LIGHT_DBLE, ""); }

            @Override public void set(String v) { SystemProperties.set(DYNAMIC_LIGHT_DBLE, v); }
        }, X50Menu.halThread());
        // what Store modules may ask beyond the menu: the frame numbers of one capture thread, a DBLE lease per module
        // and the user's DBLE strength (the firmware's level row, else the vendor's own dynamicBlack.ini)
        java.util.function.LongSupplier clock = android.os.SystemClock::uptimeMillis;
        FrameHub frames = new FrameHub(new VssFrames(capture), clock, FrameHub.thread(), FrameHub.WAIT_MS);
        DbleLease lease = new DbleLease(X50ModuleCaps.vendorDble(), X50Menu.halThread(), clock);
        DbleStrength strength = new DbleStrength(hal::dynamicBlackLevel, () -> DbleStrength.vendorIni(bootModel()), clock);
        X50ModuleCaps caps = new X50ModuleCaps(frames, lease, clock, light::renew, off::userOff, strength,
                org.lumen.core.android.LumenCore::transfer);    // the feed's transfer: Core's last signal read
        org.lumen.core.android.LumenCore.capability(org.lumen.moduleapi.CoreProtocol.CAP_FRAMES, new org.lumen.core.CoreCalls.Capability() {
            @Override public java.util.Map<String, Object> call(String verb, java.util.Map<String, Object> args, Object client)
                    throws Exception {
                return caps.frames(verb, args, client);
            }

            @Override public void clientGone(Object client) { caps.closeFor(client); }

            @Override public String[] verbs() { return X50ModuleCaps.frameVerbs(); }

            @Override public java.util.Map<String, String> limits() { return caps.frameLimits(); }
        });
        org.lumen.core.android.LumenCore.capability(org.lumen.moduleapi.CoreProtocol.CAP_DBLE, new org.lumen.core.CoreCalls.Capability() {
            @Override public java.util.Map<String, Object> call(String verb, java.util.Map<String, Object> args, Object client) {
                return caps.dble(verb, args, client);
            }

            @Override public void clientGone(Object client) { caps.dbleGone(client); }

            @Override public String[] verbs() { return new String[] {"off", "back"}; }
        });
        new java.util.Timer("LumenModuleCaps", true).schedule(new java.util.TimerTask() {
            @Override public void run() { caps.tick(); }
        }, 1000L, 1000L);
    }

    /** The RAM mark of what a module holds: off (Turn off light on black frames) or dimmed (Dynamic laser). */
    private static String mark(String kind) {
        return org.lumen.core.LightGovernor.OFF.equals(kind) ? BLACK_FRAME_OFF : DYNAMIC_LIGHT_DIM;
    }

    /** The rows of a tuning asset of lumen-aipq (empty when missing: the defaults). */
    private java.util.List<String> tuning(String asset) {
        java.util.List<String> rows = new java.util.ArrayList<>();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                getAssets().open(asset), java.nio.charset.StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) rows.add(l);
        } catch (java.io.IOException e) {
            Log.w(TAG, asset + ": " + e + ", the defaults");
        }
        return rows;
    }

    /** A list whose rows go to the log (a tuning's problems). */
    private static java.util.List<String> problems() {
        return new java.util.ArrayList<String>() {
            @Override public boolean add(String line) {
                Log.w(TAG, line);
                return true;
            }
        };
    }

    /** "1" while Dynamic laser left the light dimmed in this boot (RAM). */
    private static final String DYNAMIC_LIGHT_DIM = "sys.lumen.dynamic_light.dim";
    /** The vendor's DBLE before Dynamic laser took it off: "1" / "0", "" none (RAM; the vendor keeps DBLE itself). */
    private static final String DYNAMIC_LIGHT_DBLE = "sys.lumen.dynamic_light.dble";

    /** "1" while Full frame to black left the light off in this boot. */
    private static final String BLACK_FRAME_OFF = "sys.lumen.black_frame.off";
    /** "1" once this boot's first App start ran (a RAM property: a restart of the app in the same boot keeps it). */
    private static final String BLACK_FRAME_BOOT = "sys.lumen.black_frame.boot";

    /** True on this boot's first App start (the boot-time light restore of Full frame to black), then never again. */
    private static boolean firstStartOfBoot() {
        if ("1".equals(SystemProperties.get(BLACK_FRAME_BOOT, ""))) return false;
        try {
            SystemProperties.set(BLACK_FRAME_BOOT, "1");
        } catch (RuntimeException e) {
            Log.w(TAG, "black frame boot mark: " + e);
        }
        return true;
    }

    /** ro.boot.xgimi.modelname (G0111 X50 Ultra, G0100 X50 Ultra Max, ...): ModelMenu and StockLight key on it. */
    static String bootModel() {
        return SystemProperties.get("ro.boot.xgimi.modelname", "");
    }

    static boolean isX50() {
        return GmpfModel.of(SystemProperties.get("ro.lumen.device", ""),
                SystemProperties.get("ro.boot.xgimi.modelname", ""), SystemProperties.get("ro.xgimi.modelname", "")) != null;
    }

    /** how long the boot sync waits for the vendor service (xgimi_middle starts ~10 s into the boot) */
    static final long EYE_SYNC_MAX_MS = 120_000L, EYE_SYNC_POLL_MS = 2_000L;
    private static final Object EYE_SYNC = new Object();
    private static volatile boolean sEyeSynced;

    /**
     * Off the main thread, once per process (App start; BootReceiver again if that did not get through): read the
     * vendor's eye-protection switch (62, Env HumanDetect_OnOff, shared by every system on the unit) and make this
     * system's persist.sys.humandetect.enable follow it (Sequences.eyePropFollow), then publish sys.lumen.eye. The
     * property lives in this system's own /data and goes stale when the switch is changed in another system (t13 live:
     * switched on in stock, the trial still said false). Never sends 61 / 126.
     */
    static void followEyeSwitch(String why) {
        synchronized (EYE_SYNC) {
            if (sEyeSynced) return;
            long t0 = android.os.SystemClock.elapsedRealtime();
            Exception last = null;
            while (android.os.SystemClock.elapsedRealtime() - t0 < EYE_SYNC_MAX_MS) {
                String before = SystemProperties.get(Sequences.EYE_PROP, "");
                try {
                    boolean on = Sequences.eyePropFollow(hal(), SystemProperties::set, before);
                    sEyeSynced = true;
                    String after = SystemProperties.get(Sequences.EYE_PROP, "");
                    Log.i(TAG, "eye switch (" + why + "): 62 " + (on ? "on" : "off") + ", " + Sequences.EYE_PROP + " '"
                            + before + "'" + (after.equals(before) ? " kept" : " -> '" + after + "' (follows the vendor switch)"));
                    return;
                } catch (Exception e) {
                    last = e;
                }
                android.os.SystemClock.sleep(EYE_SYNC_POLL_MS);
            }
            Log.w(TAG, "eye switch (" + why + "): 62 not readable for " + EYE_SYNC_MAX_MS / 1000 + " s: " + last);
        }
    }



    /** A transport to the vendor services (one per call site, as before). */
    private static Gmpf hal() {
        return new Gmpf();
    }

    /** What the geometry pages and motors of a dead process still owe (GeometryOwed), HAL thread; two more tries 5 s apart. */
    private static void settleGeometry(int tries) {
        Gmpf g = hal();
        if (GeometryOwed.settle(g, g) > 0 && tries > 1) {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    () -> X50Menu.halThread().execute(() -> settleGeometry(tries - 1)), 5_000);
        }
    }
}
