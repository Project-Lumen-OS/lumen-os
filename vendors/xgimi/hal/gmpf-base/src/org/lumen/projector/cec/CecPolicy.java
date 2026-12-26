// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;
import android.os.Bundle;
import android.os.PowerManager;
import android.util.Log;

import org.lumen.cec.WakeRules;
import org.lumen.projector.Ui;
import org.lumen.projector.power.ScreenState;
import org.lumen.projector.power.StandbyState;

import java.util.function.Consumer;

/**
 * HDMI-CEC around the standby of the projectors that have one with Android awake: the gmpf projectors and the Play 6. The parts are
 * those of lumen-cec: {@link CecVendorWake} (the vendor's wake flag, the power off), {@link StandbyToDevices} (what the devices hear),
 * {@link HdmiWake} (who turned the projector on). Which input to show and the keys for the devices belong to org.lumen.tvinput.
 *
 * <p><b>Turning on</b> is the stock one, HDMI-CEC and "Turn on with an HDMI device", nothing else:
 * <ul>
 *   <li>from STR the PM51 wakes the chip while the vendor's flag is on, and Android wakes by the vendor's KEY_POWER;</li>
 *   <li>from the standby with Android awake org.lumen.tvinput sees the {@code <Active Source>} of the device and asks here
 *       ({@link #onWakeRequest}).</li>
 * </ul>
 * <b>Going dark</b>: before STR HdmiControlService sends {@code <Standby>} itself, {@link #onScreenOff} keeps the CPU up for it.
 * A {@code <Standby>} of the watched device makes HdmiControlService call goToSleep: a sleep that Lumen did not start.
 *
 * <p>Main thread, but for {@link #install} and {@link #onWakeRequest}. Without {@link #install} nothing is held and every wake is refused.
 */
public final class CecPolicy {
    private static final String TAG = "LumenCec";
    /** The CPU stays up this long after SCREEN_OFF, so that the {@code <Standby>} of the framework leaves before the suspend. */
    static final long TX_HOLD_MS = 2_000;

    private static volatile Context sApp;
    private static volatile Consumer<String> sLeave;
    private static PowerManager.WakeLock sTxLock;

    private CecPolicy() {}

    /** App start, once: {@code leave} ends the standby of this projector for the reason it is given, on the main thread. */
    public static void install(Context ctx, Consumer<String> leave) {
        if (sApp != null) return;
        Context app = ctx.getApplicationContext();
        sTxLock = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:cecstandby");
        sTxLock.setReferenceCounted(false);
        sLeave = leave;
        sApp = app;                                                // last: from now on the calls below answer
    }

    /**
     * StandbyStateProvider "cec_wake" from org.lumen.tvinput, on a thread of the provider: during the standby an HDMI device became the
     * active source (extras port, la, type, vendor, osd). {standby, accepted}: accepted = the projector is on or comes on for this
     * device, so its input may open.
     */
    public static Bundle onWakeRequest(Bundle ex) {
        Bundle r = new Bundle();
        boolean standby = StandbyState.isActive();
        r.putBoolean("standby", standby);
        r.putBoolean("accepted", false);
        final Context app = sApp;
        if (app == null || ex == null) return r;
        try {
            if (!standby) {                                        // it ended since tvinput asked for the state
                r.putBoolean("accepted", ScreenState.now(app).isOn());
                return r;
            }
            int la = ex.getInt("la", -1), type = ex.getInt("type", -1);
            String osd = ex.getString("osd");
            final String who = osd == null ? "" : osd.trim();
            String what = "src=" + la + " type=" + type + " port=" + ex.getInt("port", -1) + " '" + who + "'";
            String no = WakeRules.refusal(type, la, CecSettings.masterOn(app), CecSettings.wakeOn(app), StandbyState.shutdownInFlight());
            if (no != null) {
                Log.i(TAG, "wake by " + what + " refused: " + no);
                return r;
            }
            Log.i(TAG, "wake by " + what + " accepted: leaving standby");
            Ui.main().post(() -> {
                HdmiWake.by(who);
                sLeave.accept("cec_otp:" + (who.isEmpty() ? "src " + la : who));
            });
            r.putBoolean("accepted", true);
        } catch (Throwable t) {
            Log.w(TAG, "wake request: " + t);
        }
        return r;
    }

    /** Any key of the remote. */
    public static void onUserKey() { HdmiWake.onUserKey(); }

    /** The light is off and Android stays awake. */
    public static void onLampOnlyStandby(Context ctx, String why) {
        HdmiWake.onDark();
        StandbyToDevices.began(ctx, StandbyState::isActive, why);
    }

    /** That standby ends with the light on. */
    public static void onStandbyExit(Context ctx, String why) {
        StandbyToDevices.ended(ctx, StandbyState::isActive, why);
    }

    public static void onScreenOff() {
        if (sApp == null) return;
        HdmiWake.onScreenOff();
        sTxLock.acquire(TX_HOLD_MS);
        CecVendorWake.again();
        CecVendorWake.worker().post(CecPolicy::sleepWork);
    }

    /** lumen-cec, the CPU is held. */
    private static void sleepWork() {
        try {
            if (sApp.getSystemService(PowerManager.class).getLastSleepReason() == PowerManager.GO_TO_SLEEP_REASON_HDMI) {
                Log.i(TAG, "sleep: HdmiControlService put Android to sleep (<Standby> of the watched device or a CEC power key)");
            }
            if (Boolean.TRUE.equals(CecSettings.masterOn(sApp)) && Boolean.TRUE.equals(CecSettings.sendStandbyOn(sApp))
                    && CecDevices.any(sApp)) return;
        } catch (Throwable t) {
            Log.w(TAG, "sleep work: " + t);
        }
        release();                                                 // nothing will be sent: suspend at once
    }

    public static void onScreenOn() {
        if (sApp == null) return;
        release();
        HdmiWake.onScreenOn();
        StandbyToDevices.androidWoke();
    }

    private static void release() {
        if (sTxLock.isHeld()) sTxLock.release();
    }
}
