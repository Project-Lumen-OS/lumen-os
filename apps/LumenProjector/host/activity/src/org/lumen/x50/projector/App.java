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
import org.lumen.projector.cec.EarcLink;
import org.lumen.remote.RemotePairing;
import org.lumen.projector.power.SleepAlarm;

/**
 * Process start (persistent: during boot). On the Lumen X50 image only: the remote pairing (merged X50Remote), the
 * one-line permission self-check, the boot sync of persist.sys.humandetect.enable to the vendor's switch 62
 * ({@link #followEyeSwitch}) and the eye-protection state for the installer (LumenDsuInstall refuses to install Lumen
 * while the stock switch reads off: sys.lumen.eye). Standby (ACTION_SCREEN_OFF, only for receivers registered
 * at run time, hence here in the persistent process) cancels a pending sleep timer (SleepAlarm.cancelOnScreenOff).
 * x50-hdmi: the sound output and format (AudioOutput), the vendor sound path and the chip levels (AudioPath: lumen-audio),
 * the HDMI video window (HdmiSource) and the eARC link (EarcLink); SCREEN_ON re-checks the path and the CEC System Audio.
 * The shared game menu (X50Menu.installGameMenu: lumen-menu GameMenu with X50GameIo in the activity host). The stock
 * AI picture quality (X50AiPq: the vendor's TV events, scene 16 over AI, reset at SCREEN_ON).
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

    @Override public void onCreate() {
        super.onCreate();
        // first: the preferences files of images before the round 2 rename move to their names (LegacyPrefs)
        org.lumen.system.LegacyPrefs.migrate(this);
        if (!isX50()) {
            Log.w(TAG, "not the Lumen X50 image (ro.lumen.device " + SystemProperties.get("ro.lumen.device", "")
                    + ", ro.boot.xgimi.modelname " + SystemProperties.get("ro.boot.xgimi.modelname", "") + "): idle");
            return;
        }
        boolean scan = checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
        boolean conn = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        Log.i(TAG, "permissions: BLUETOOTH_SCAN " + scan + ", BLUETOOTH_CONNECT " + conn + ", uid " + android.os.Process.myUid());
        GeometryOwed.install(new GeometryStore(this));   // before any page: closes a dead process owed (GeometryOwed)
        PictureHoldStore picture = new PictureHoldStore(this);
        PictureHolds.use(picture);                      // the user's option Same contrast and DBLE everywhere
        IrisLight.use(picture);                         // the user's option Allow lowering brightness at F5.5 and F7
        installLight(picture);                          // Full frame to black, Dynamic laser: Store modules on Lumen Core
        int owes = GeometryOwed.owes();
        X50Menu.halThread().execute(() -> settleGeometry(owes, 3));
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
        AudioOutput.install(this);
        AudioPath.install(this);
        try {
            org.lumen.hdmi.HdmiRelink.install(this, new X50RelinkHost());   // the cable replug (apps/core/lumen-hdmi)
        } catch (Throwable t) {
            Log.e(TAG, "HdmiRelink.install", t);
        }
        try {
            org.lumen.hdmi.HdmiAudio.install(this, X50RelinkHost.audioSource());   // the stock HDMI audio keys
        } catch (Throwable t) {
            Log.e(TAG, "HdmiAudio.install", t);
        }
        HdmiSource.install(this);
        org.lumen.audio.VendorAudioRelay.install(this);   // the vendor's audio events to the audio HAL (as the stock system service)
        X50Serial.install(this);   // the stock serial port control's events (USB to RS-232 adapter)
        org.lumen.control.android.PhoneRemote.start(this);   // the stock XGIMI phone app's remote (apps/core/lumen-control: discovery, connect, commands on the LAN)
        org.lumen.netapi.android.NetApi.start(this, () -> X50Menu.get(this).remote());   // Network control (beta), off by default (apps/core/lumen-netapi)
        // Lumen Core, the door of Lumen Store modules (apps/core/lumen-core): the same menu engine
        org.lumen.core.android.LumenCore.start(this, () -> X50Menu.get(this).remote(), org.lumen.projector.panel.ProjectorMenu::built);
        // Dynamic laser (beta) is a Store module (org.lumen.module.dynamiclight, in every MT9681 image): row and rule follow it
        org.lumen.core.android.LumenCore.onServed(() -> X50DynamicLight.served(org.lumen.core.android.LumenCore.served(
                org.lumen.menu.FeatureId.PICTURE_DYNAMIC_LIGHT.id) != null));
        // Full frame to black (beta) is a Store module too (org.lumen.module.blackframe, in every MT9681 image): row and
        // session follow it
        org.lumen.core.android.LumenCore.onServed(() -> X50BlackFrame.served(org.lumen.core.android.LumenCore.served(
                org.lumen.menu.FeatureId.PICTURE_BLACK_FRAME.id) != null));
        EarcLink.install(this);
        // Lumen Core's hdmi_audio: multichannel PCM in the inputs' EDID while eARC is up (a Store module asks it; the
        // image's EDID bridge lumen_edid binds the copies), the received PCM takes the vendor's own sound path
        org.lumen.projector.cec.EarcPcm.install("dsp");
        // the stock order of a sleep Lumen starts: the vendor's sleep step before the power key (the stock prepare)
        org.lumen.hdmi.SleepSource.setVendorPrepare(X50Sleep::beforeSleep);
        try {
            X50AiPq.install(this);   // the stock AI picture quality: scene 16 over AI (XRMService AIPQ)
        } catch (Throwable t) {
            Log.e(TAG, "ai picture install", t);
        }
        // the picture values of every input (lumen-menu InputPictures, an option): X50AiPq's events reach it
        org.lumen.projector.panel.ProjectorMenu.installInputs(this);
        try {
            X50Menu.installGameMenu(this);   // the shared game menu: held gear on HDMI game mode
        } catch (Throwable t) {
            Log.e(TAG, "game menu install", t);
        }
        try {
            org.lumen.projector.panel.ProjectorMenu.installKeys(this);   // remote keys given a professional setting
        } catch (Throwable t) {
            Log.e(TAG, "professional settings keys", t);
        }
        // the stock "Turn off screen": an off light of this boot stays ours, a mark from an earlier boot relights
        try {
            X50LampOff.get(this);
            Standby.install(this);
        } catch (Throwable t) {
            Log.e(TAG, "turn off screen restore", t);
        }
        IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screen.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                    SleepAlarm.cancelOnScreenOff(c);
                    X50LampOff.onScreenOff(c);
                    X50Power.onScreenOff(c);
                    X50Sleep.onScreenOff(c);
                    X50BlackFrame.onScreenOff();
                    X50DynamicLight.onScreenOff();
                }
                if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                    AudioPath.onScreenOn();
                    AudioOutput.onScreenOn();
                    X50LampOff.onScreenOn(c);
                    X50AiPq.onScreenOn();
                    X50FocusEvents.onScreenOn();
                    X50Serial.onScreenOn();
                    X50Sleep.onScreenOn(c);
                    X50Power.onScreenOn(c);
                    X50BlackFrame.onScreenOn();
                    X50DynamicLight.onScreenOn();
                }
            }
        }, screen, Context.RECEIVER_NOT_EXPORTED);
    }

    /**
     * The light under Lumen Core: Turn off light on black frames and Dynamic laser
     * are Lumen Store modules whose algorithms run in their own processes; Core holds the family's light
     * (X50CoreLight: DM 116 runtime dim, picture mute off and on) with its limits, the RAM marks of what a module left
     * off or dimmed (a restart of this app gives it back; a reboot brings the stored light back by itself) and the kill
     * switch, and the one frame capture (X50ModuleCaps over VssFrames). The rows and the user's stored choices stay here
     * (X50BlackFrame, X50DynamicLight); Core binds a module while its row is on and Android is awake (ModuleRun).
     */
    private void installLight(PictureHoldStore picture) {
        org.lumen.aipq.BlackFrame.Tuning capture = org.lumen.aipq.BlackFrame.Tuning.parse(tuning("lumen_aipq/black_frame.tsv"),
                problems());
        org.lumen.aipq.DynamicLight.Tuning dl = org.lumen.aipq.DynamicLight.Tuning.parse(tuning("lumen_aipq/dynamic_light.tsv"),
                problems());
        DimHal hal = X50CoreLight.dimHal();
        X50CoreLight.Off off = X50LampOff.blackFrameLight(this);
        org.lumen.core.LightGovernor light = org.lumen.core.android.LumenCore.light(
                new X50CoreLight(new X50DynamicLight.Light(hal, () -> "1".equals(SystemProperties.get(BLACK_FRAME_OFF, ""))), off),
                X50CoreLight.LIMITS, new org.lumen.core.LightGovernor.Journal() {
                    @Override public boolean owed(String kind) { return "1".equals(SystemProperties.get(mark(kind), "")); }

                    @Override public void owe(String kind, boolean held) { SystemProperties.set(mark(kind), held ? "1" : "0"); }
                });
        X50BlackFrame.install(picture, org.lumen.core.android.LumenCore.run(this,
                org.lumen.menu.FeatureId.PICTURE_BLACK_FRAME.id, light), X50Menu.halThread(), firstStartOfBoot());
        X50DynamicLight.install(picture, dl, org.lumen.core.android.LumenCore.run(this,
                org.lumen.menu.FeatureId.PICTURE_DYNAMIC_LIGHT.id, light), hal, new X50DynamicLight.Mark() {
            @Override public String get() { return SystemProperties.get(DYNAMIC_LIGHT_DBLE, ""); }

            @Override public void set(String v) { SystemProperties.set(DYNAMIC_LIGHT_DBLE, v); }
        }, X50Menu.halThread());
        // what Store modules may ask beyond the menu: the frame statistics of one capture and a DBLE lease
        X50ModuleCaps caps = new X50ModuleCaps(new VssFrames(capture), X50ModuleCaps.vendorDble(), X50Menu.halThread(),
                android.os.SystemClock::uptimeMillis, light::renew, off::userOff);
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
                return caps.dble(verb);
            }

            @Override public void clientGone(Object client) { caps.back(); }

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

    /** The geometry pages' closes a dead process still owed (GeometryOwed), HAL thread; two more tries 5 s apart. */
    private static void settleGeometry(int owes, int tries) {
        if (!GeometryOwed.any()) return;
        int failed = GeometryOwed.settle(hal(), owes);
        Log.i(TAG, "geometry: closes owed by a dead process sent, " + failed + " failed");
        if (failed > 0 && tries > 1) {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    () -> X50Menu.halThread().execute(() -> settleGeometry(owes, tries - 1)), 5_000);
        }
    }

    /** GeometryOwed's markers: device-protected prefs (readable before unlock), commit so a marker is on disk first. */
    private static final class GeometryStore implements GeometryOwed.Store {
        private final android.content.SharedPreferences prefs;

        GeometryStore(Context c) {
            prefs = c.createDeviceProtectedStorageContext().getSharedPreferences("lumen_geometry", Context.MODE_PRIVATE);
        }

        @Override public boolean get(String key) {
            try {
                return prefs.getBoolean(key, false);
            } catch (Throwable t) {
                Log.w(TAG, "geometry marker " + key + ": " + t);
                return false;
            }
        }

        @Override public void put(String key, boolean on) {
            try {
                prefs.edit().putBoolean(key, on).commit();
            } catch (Throwable t) {
                Log.w(TAG, "geometry marker " + key + ": " + t);
            }
        }
    }
}
