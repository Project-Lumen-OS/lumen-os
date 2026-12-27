// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiControlManager;
import android.util.Log;

import org.lumen.cec.CecWakeFlag;
import org.lumen.projector.SafeHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * The owner of the vendor's own "turn on with an HDMI device" flag ({@link CecWakeFlag}) on every projector: its start, its retry
 * and its power off, all on the thread "lumen-cec", which the HDMI-CEC page and {@link StandbyToDevices} share.
 * <ul>
 *   <li><b>Start</b>: what a power off switched off comes back, and the flag gets its value, as the stock TV service writes its
 *       stored one. Tried again every {@value #RETRY_MS} ms while the vendor or HdmiControlService is not up, at most
 *       {@value #RETRIES} times, and at every {@link #again}.</li>
 *   <li><b>While the projector runs</b> the flag follows the two switches of Android ({@link Writer#SWITCHES}), or the page of the
 *       family writes it itself ({@link Writer#PAGE}).</li>
 *   <li><b>A real power off</b> (ACTION_SHUTDOWN, ShutdownThread waits for the receiver): no HDMI-CEC cold start. Android's switch
 *       "turn on with an HDMI device" goes off, because the vendor's HDMI-CEC HAL arms a wake of its own from it, then the flag.
 *       A mark on disk names each of the two until the next start has given it back.</li>
 * </ul>
 */
public final class CecVendorWake {
    private static final String TAG = "LumenCec";
    static final long RETRY_MS = 2_000;
    static final int RETRIES = 60;

    /** A power off switched Android's "turn on with an HDMI device" off. */
    static final String K_SWITCH_HELD = "cec_restore_otp_after_poweroff";
    /** A power off wrote the vendor's flag off. */
    static final String K_FLAG_HELD = "cec_vendor_wake_held";
    /** The flag before that power off, 1 / 0 ({@link Writer#PAGE}); -1 or absent = unknown. */
    static final String K_FLAG_KEPT = "cec_vendor_wake_kept";

    /** Who writes the flag while the projector runs. */
    public enum Writer {
        /** The HDMI-CEC page of the family, with the stock sequences: only the power off and the start after it are here. */
        PAGE,
        /** The two switches of Android, whoever changes them: the page of Lumen, the settings of Android TV. */
        SWITCHES
    }

    /** One change of a switch and the write of the flag that follows it: nobody who hears of the change writes in between. */
    static final Object CHANGE = new Object();

    private static SafeHandler sWorker;
    private static volatile Context sApp;
    private static volatile CecWakeFlag.Vendor sVendor;
    private static volatile Writer sWriter;
    private static volatile boolean sPowerOff;
    // lumen-cec
    private static boolean sSettled;
    private static int sTries;

    private CecVendorWake() {}

    /** The thread of everything that talks to HdmiControlService and to the vendor's flag. */
    static synchronized SafeHandler worker() {
        if (sWorker == null) sWorker = SafeHandler.newThread("lumen-cec");
        return sWorker;
    }

    /**
     * Once at the start of the projector app: the start runs in {@code delayMs}, {@code first} before it (null = nothing) on the same
     * thread.
     */
    public static synchronized void install(Context ctx, CecWakeFlag.Vendor v, Writer w, long delayMs, Runnable first) {
        if (sApp != null) return;
        sVendor = v;
        sWriter = w;
        sApp = ctx.getApplicationContext();
        try {
            sApp.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (i != null && Intent.ACTION_SHUTDOWN.equals(i.getAction())) powerOff();
                }
            }, new IntentFilter(Intent.ACTION_SHUTDOWN), null, worker(), Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "shutdown receiver: " + t);
        }
        worker().postDelayed(() -> start(first), delayMs);
    }

    /** The vendor is back, or the screen went off or on: a start that has not gone through is tried again. Any thread. */
    public static void again() {
        worker().post(CecVendorWake::settle);
    }

    // =================================================================== lumen-cec

    private static void start(Runnable first) {
        try {
            if (first != null) first.run();
        } catch (Throwable t) {
            Log.w(TAG, "before the start: " + t);
        }
        CecSettings.forgetRemoved(sApp);
        if (sWriter == Writer.SWITCHES) listen();
        tryStart();
        Log.i(TAG, "start: HDMI-CEC " + CecSettings.masterOn(sApp) + ", turn on with a device " + CecSettings.wakeOn(sApp)
                + ", send standby " + CecSettings.sendStandbyOn(sApp));
    }

    private static void tryStart() {
        if (!settle() && sTries++ < RETRIES) worker().postDelayed(CecVendorWake::tryStart, RETRY_MS);
    }

    /** What a power off held is back and the flag has its value; nothing is written once that went through. False = not yet. */
    private static boolean settle() {
        if (sSettled || sPowerOff || sApp == null) return true;
        try {
            boolean back = !switchHeld(sApp) || CecSettings.setWake(sApp, true);
            sSettled = flagAtStart() && back;
        } catch (Throwable t) {
            Log.w(TAG, "start: " + t);
        }
        return sSettled;
    }

    private static boolean flagAtStart() {
        CecWakeFlag.Vendor v = sVendor;
        CecWakeFlag.Marks m = marks(sApp);
        if (sWriter == Writer.PAGE && !m.held()) return true;
        Boolean master = CecSettings.masterOn(sApp), wake = CecSettings.wakeOn(sApp);
        List<String> log = new ArrayList<>();
        boolean done = sWriter == Writer.PAGE ? CecWakeFlag.releaseKept(v, m, master, wake, log)
                : CecWakeFlag.atStart(v, m, master, wake, "start of the projector app", log);
        log(log);
        return done;
    }

    /** The switch HDMI-CEC has a listener in Android 14, "turn on with an HDMI device" has none: that one waits for the next start. */
    private static void listen() {
        try {
            HdmiControlManager m = CecSettings.hm(sApp);
            if (m != null) m.addHdmiCecEnabledChangeListener(worker()::post, name -> {
                if (sPowerOff) return;
                List<String> log = new ArrayList<>();
                synchronized (CHANGE) {
                    CecWakeFlag.catchUp(sVendor, CecSettings.masterOn(sApp), CecSettings.wakeOn(sApp), "HDMI-CEC switched elsewhere", log);
                }
                log(log);
            });
        } catch (Throwable t) {
            Log.w(TAG, "HDMI-CEC listener: " + t);
        }
    }

    private static void powerOff() {
        sPowerOff = true;
        try {
            if (Boolean.TRUE.equals(CecSettings.wakeOn(sApp))) {
                // before the write: a power cut between the two loses nothing. Without the mark no start would switch it on again
                if (!holdSwitch(sApp, true)) Log.w(TAG, "power off: turn on with a device stays on, the mark of it was not kept");
                else if (!CecSettings.writeWake(sApp, false)) holdSwitch(sApp, false);
            }
        } catch (Throwable t) {
            Log.w(TAG, "power off, the switch: " + t);
        }
        List<String> log = new ArrayList<>();
        if (sWriter == Writer.PAGE) CecWakeFlag.holdOffKeeping(sVendor, marks(sApp), log);
        else CecWakeFlag.holdOff(sVendor, marks(sApp), log);
        log(log);
    }

    /** After a write of either switch by this app: the flag follows them (stock setCEC, setDeviceAutoStart). */
    static void follow(Context c, String why) {
        if (sVendor == null || sWriter != Writer.SWITCHES) return;
        List<String> log = new ArrayList<>();
        CecWakeFlag.follow(sVendor, CecSettings.masterOn(c), CecSettings.wakeOn(c), why, log);
        log(log);
    }

    /** The source of the last resume in the words of the vendor, null = unknown. */
    static Integer wakeSource() {
        CecWakeFlag.Vendor v = sVendor;
        try {
            return v == null ? null : v.wakeSource();
        } catch (Throwable t) {
            Log.w(TAG, "vendor wake source: " + t);
            return null;
        }
    }

    // =================================================================== the marks

    /** A power off switched "turn on with an HDMI device" off, and no start has given it back yet. */
    static boolean switchHeld(Context c) { return CecSettings.prefs(c).getBoolean(K_SWITCH_HELD, false); }

    /** False: not on the disk. One that the disk did not take before is written now, also when nothing changes. */
    static boolean holdSwitch(Context c, boolean held) {
        try {
            SharedPreferences p = CecSettings.prefs(c);
            return !held && !p.contains(K_SWITCH_HELD) || p.edit().putBoolean(K_SWITCH_HELD, held).commit();
        } catch (Throwable t) {
            Log.w(TAG, "mark of the switch: " + t);
            return false;
        }
    }

    private static CecWakeFlag.Marks marks(Context c) {
        final SharedPreferences p = CecSettings.prefs(c);
        return new CecWakeFlag.Marks() {
            @Override public boolean held() { return p.getBoolean(K_FLAG_HELD, false); }

            @Override public boolean setHeld(boolean held) { return p.edit().putBoolean(K_FLAG_HELD, held).commit(); }

            @Override public Boolean kept() {
                int k = p.getInt(K_FLAG_KEPT, -1);
                return k < 0 ? null : k == 1;
            }

            @Override public boolean setKept(Boolean on) { return p.edit().putInt(K_FLAG_KEPT, on == null ? -1 : on ? 1 : 0).commit(); }
        };
    }

    private static void log(List<String> lines) {
        for (String l : lines) Log.i(TAG, l);
    }
}
