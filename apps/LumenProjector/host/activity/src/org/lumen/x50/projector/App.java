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
 * while the stock switch reads off: sys.lumen.x50.eye). Standby (ACTION_SCREEN_OFF, only for receivers registered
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

    /** ScreensaverIdle once per data partition (device protected prefs: the app starts before the user unlocks). */
    private void screensaverAtIdleOnce() {
        android.content.SharedPreferences p = createDeviceProtectedStorageContext()
                .getSharedPreferences("x50_screensaver", MODE_PRIVATE);
        if (p.getBoolean("idle_v1", false)) return;
        if (org.lumen.system.ScreensaverIdle.apply(this)) p.edit().putBoolean("idle_v1", true).apply();
    }

    @Override public void onCreate() {
        super.onCreate();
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
        installBlackFrame(picture);                     // the user's option Full frame to black (beta)
        installDynamicLight(picture);                   // the user's option Dynamic laser (beta), after it
        int owes = GeometryOwed.owes();
        X50Menu.halThread().execute(() -> settleGeometry(owes, 3));
        RemotePairing.install(this, new X50RemoteHost());
        // the vendor's focus events (stock SystemUI at its start): the autofocus card and the wall colour messages
        X50FocusEvents.install(this);
        new Thread(() -> followEyeSwitch("process start"), "x50-eye-sync").start();
        // the idle time starts the screensaver (2026-12-07: the Gallery by itself), once (lumen-system ScreensaverIdle)
        new Thread(this::screensaverAtIdleOnce, "x50-screensaver-idle").start();
        // the stock HDMI-CEC defaults (apps/core/lumen-cec): a reset line of this device once after the update
        new Thread(() -> org.lumen.projector.cec.CecStockDefaults.applyOnce(this), "x50-cec-defaults").start();
        // the vendor's own HDMI-CEC wake flag (TV 52 / 53, written by the HDMI-CEC page as stock): a power off holds it
        // off, the next start puts it back (lumen-cec CecVendorWake)
        org.lumen.projector.cec.CecVendorWake.install(this, X50Cec.vendorWake(), org.lumen.projector.cec.CecVendorWake.Writer.PAGE,
                "x50-cec-wake");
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
        EarcLink.install(this);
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
     * Full frame to black (beta): the tuning data of lumen-aipq (assets/lumen_aipq/black_frame.tsv), the stock frame
     * capture service as the frame source, the light by setScreenOnOff, the user's Turn off screen, and the mark of a
     * light it left off in a RAM property (no flash write per scene). The light always comes back: the next App start
     * gives a marked light back, the first App start of a boot lights it once with the option on (a mark does not
     * survive the reboot), and a crash of this process gives it back before the system's crash handler.
     */
    private void installBlackFrame(PictureHoldStore picture) {
        java.util.List<String> rows = new java.util.ArrayList<>();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                getAssets().open("lumen_aipq/black_frame.tsv"), java.nio.charset.StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) rows.add(l);
        } catch (java.io.IOException e) {
            Log.w(TAG, "black frame tuning: " + e + ", the defaults");
        }
        java.util.List<String> bad = new java.util.ArrayList<>();
        org.lumen.aipq.BlackFrame rule = new org.lumen.aipq.BlackFrame(org.lumen.aipq.BlackFrame.Tuning.parse(rows, bad));
        for (String b : bad) Log.w(TAG, b);
        Context app = this;
        org.lumen.aipq.BlackFrameRun run = new org.lumen.aipq.BlackFrameRun(rule, new VssFrames(rule.tuning()),
                X50LampOff.blackFrameLight(app),
                new org.lumen.aipq.BlackFrameRun.Owed() {
                    @Override public boolean owed() { return "1".equals(SystemProperties.get(BLACK_FRAME_OFF, "")); }

                    @Override public void owe(boolean off) { SystemProperties.set(BLACK_FRAME_OFF, off ? "1" : "0"); }
                },
                new org.lumen.aipq.BlackFrameRun.Clock() {
                    @Override public long now() { return android.os.SystemClock.uptimeMillis(); }

                    @Override public void sleep(long ms) {                 // returns early when stop() interrupts
                        java.util.concurrent.locks.LockSupport.parkNanos(ms * 1_000_000L);
                    }
                },
                line -> Log.i(TAG, line));
        X50BlackFrame.install(picture, run, X50Menu.halThread(), firstStartOfBoot());
        blackFrameRun = run;
        blackFrameTuning = rule.tuning();
    }

    private org.lumen.aipq.BlackFrameRun blackFrameRun;
    private org.lumen.aipq.BlackFrame.Tuning blackFrameTuning = org.lumen.aipq.BlackFrame.Tuning.DEFAULT;

    /**
     * Dynamic laser (beta): the tuning data of lumen-aipq (assets/lumen_aipq/dynamic_light.tsv),
     * the frame source shared with Full frame to black (one capture), the light through DisplayManager 116 runtime only,
     * the journal and the DBLE mark as RAM properties (a reboot brings the stored light back by itself).
     */
    private void installDynamicLight(PictureHoldStore picture) {
        java.util.List<String> rows = new java.util.ArrayList<>();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                getAssets().open("lumen_aipq/dynamic_light.tsv"), java.nio.charset.StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) rows.add(l);
        } catch (java.io.IOException e) {
            Log.w(TAG, "dynamic light tuning: " + e + ", the defaults");
        }
        java.util.List<String> bad = new java.util.ArrayList<>();
        org.lumen.aipq.DynamicLight.Tuning t = org.lumen.aipq.DynamicLight.Tuning.parse(rows, bad);
        for (String b : bad) Log.w(TAG, b);
        org.lumen.aipq.DynamicLight rule = new org.lumen.aipq.DynamicLight(t, null);
        org.lumen.aipq.BlackFrameRun fftb = blackFrameRun;
        DimHal hal = VssLightFrames.dimHal();
        org.lumen.aipq.DynamicLightRun run = new org.lumen.aipq.DynamicLightRun(rule,
                new VssLightFrames(blackFrameTuning, t, () -> fftb != null && fftb.running(),
                        android.os.SystemClock::uptimeMillis),
                new X50DynamicLight.Light(hal, () -> "1".equals(SystemProperties.get(BLACK_FRAME_OFF, ""))),
                new org.lumen.aipq.DynamicLightRun.Journal() {
                    @Override public boolean owed() { return "1".equals(SystemProperties.get(DYNAMIC_LIGHT_DIM, "")); }

                    @Override public void owe(boolean dim) { SystemProperties.set(DYNAMIC_LIGHT_DIM, dim ? "1" : "0"); }
                },
                new org.lumen.aipq.BlackFrameRun.Clock() {
                    @Override public long now() { return android.os.SystemClock.uptimeMillis(); }

                    @Override public void sleep(long ms) {
                        java.util.concurrent.locks.LockSupport.parkNanos(ms * 1_000_000L);
                    }
                },
                line -> Log.i(TAG, line));
        X50DynamicLight.install(picture, run, hal, new X50DynamicLight.Mark() {
            @Override public String get() { return SystemProperties.get(DYNAMIC_LIGHT_DBLE, ""); }

            @Override public void set(String v) { SystemProperties.set(DYNAMIC_LIGHT_DBLE, v); }
        }, X50Menu.halThread());
        // what Store modules may ask beyond the menu (ClipGuard): the frame level and a DBLE lease (X50ModuleCaps)
        X50ModuleCaps caps = new X50ModuleCaps(new VssLightFrames(blackFrameTuning, t, () -> fftb != null && fftb.running(),
                android.os.SystemClock::uptimeMillis), X50ModuleCaps.vendorDble(), X50Menu.halThread(),
                android.os.SystemClock::uptimeMillis);
        org.lumen.core.android.LumenCore.capability("frames", new org.lumen.core.CoreCalls.Capability() {
            @Override public java.util.Map<String, Object> call(String verb, java.util.Map<String, Object> args, Object client)
                    throws Exception {
                return caps.frames(verb);
            }

            @Override public void clientGone(Object client) { caps.closeFrames(); }
        });
        org.lumen.core.android.LumenCore.capability("dble", new org.lumen.core.CoreCalls.Capability() {
            @Override public java.util.Map<String, Object> call(String verb, java.util.Map<String, Object> args, Object client) {
                return caps.dble(verb);
            }

            @Override public void clientGone(Object client) { caps.back(); }
        });
        new java.util.Timer("LumenModuleCaps", true).schedule(new java.util.TimerTask() {
            @Override public void run() { caps.tick(); }
        }, 1000L, 1000L);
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
     * system's persist.sys.humandetect.enable follow it (Sequences.eyePropFollow), then publish sys.lumen.x50.eye. The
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
            prefs = c.createDeviceProtectedStorageContext().getSharedPreferences("x50_geometry", Context.MODE_PRIVATE);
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
