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
    static final String TAG = "X50Proj";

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
        int owes = GeometryOwed.owes();
        X50Menu.halThread().execute(() -> settleGeometry(owes, 3));
        RemotePairing.install(this, new X50RemoteHost());
        new Thread(() -> followEyeSwitch("process start"), "x50-eye-sync").start();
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
                    Standby.onScreenOff();
                    X50Sleep.onScreenOff(c);
                }
                if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                    AudioPath.onScreenOn();
                    AudioOutput.onScreenOn();
                    X50LampOff.onScreenOn(c);
                    X50AiPq.onScreenOn();
                    X50Serial.onScreenOn();
                    X50Sleep.onScreenOn(c);
                    X50Power.onScreenOn(c);
                }
            }
        }, screen, Context.RECEIVER_NOT_EXPORTED);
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
