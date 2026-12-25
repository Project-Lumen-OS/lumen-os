// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;

import org.lumen.projector.Family;
import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.power.LampStandby;
import org.lumen.projector.power.StandbyState;

/**
 * The HDMI-CEC wake of the Play 6 behind the CEC seams of the shared code (Family) (design notes 1.5, 2.4:
 * RemotePrompt, StandbyStateProvider). Not a copy of the Z9X CecPolicy (vendor wake source, lamp-only standby TX):
 * the Play 6 has no STR by default since beta 2 (power/PowerKey), so a CEC wake here only ends the lamp-only standby;
 * an Android sleep is woken by the framework itself (tv_wake_on_one_touch_play). No wake limit: the stock Play 6
 * (its A11 vendor service, newsettings) wakes on every &lt;Image View On&gt; once the switch is on.
 *
 * Stock parity 2026-10-21 ("HDMI device controls the projector", stock signal_auto_startup): one switch, the
 * framework's "Turn on with an HDMI device" (HdmiControlManager tv_wake_on_one_touch_play, shown in Projector
 * settings), the same value the framework uses while Android sleeps, read through lumen-cec CecSettings.
 *
 * The vendor's own wake flag (IGmpf 645 / 646, Play6CecWake) is not only the STR wake source: the vendor HDMI-CEC HAL
 * drops a received &lt;Standby&gt; while it is off ("Alice, turn off"). {@link #install}: lumen-cec CecVendorWake owns
 * it (CecWakeFlag, the rule of every family). The Play 6 has no Lumen HDMI-CEC page, so the flag follows the
 * framework's two switches (Android TV settings) at every start and at every change of the HDMI-CEC switch; a change of
 * "turn on with an HDMI device" alone reaches it at the next start (the framework has no listener for that one). A
 * power off holds it off (no CEC cold start) and the next start puts it back.
 */
public final class CecFrameworkWake {
    private static final String TAG = "LumenCec";
    private static volatile boolean sCecWake;

    private CecFrameworkWake() {}

    /** This wake was accepted from an HDMI device over CEC (until the next standby or user key). Main thread. */
    public static boolean cecWakeActive() {
        return sCecWake;
    }

    /** A remote key or a new standby: the current wake is the user's. Main thread. */
    public static void onUserKey() {
        sCecWake = false;
    }

    private static boolean sInstalled;

    /**
     * Play6App after the start gate (the HAL is connected): the vendor wake flag through lumen-cec CecVendorWake on its
     * own thread (no Lumen HDMI-CEC page: it follows the framework's switches; the power-off hold), again after every
     * HAL reconnect until its start step went through.
     */
    public static synchronized void install(Context ctx) {
        if (sInstalled) return;
        sInstalled = true;
        CecVendorWake.install(ctx, Family.cecVendorWake(), CecVendorWake.Writer.FRAMEWORK, "p6-cec");
        Hal.addConnectedListener(CecVendorWake::again);
    }

    private static boolean isSourceType(int type) {
        return type == HdmiDeviceInfo.DEVICE_PLAYBACK || type == HdmiDeviceInfo.DEVICE_TUNER
                || type == HdmiDeviceInfo.DEVICE_RECORDER;
    }

    /**
     * StandbyStateProvider "cec_wake" from org.lumen.tvinput (binder thread), asked only during the lamp-only
     * standby: a CEC source became the active source (extras port, la, type, osd). {standby, accepted}:
     * accepted = the lamp comes on for this device, so tvinput opens its input.
     */
    public static Bundle onWakeRequest(Context ctx, Bundle ex) {
        Bundle r = new Bundle();
        boolean standby = StandbyState.isActive();
        r.putBoolean("standby", standby);
        r.putBoolean("accepted", false);
        try {
            int la = ex == null ? -1 : ex.getInt("la", -1);
            int type = ex == null ? -1 : ex.getInt("type", -1);
            String osd = ex == null ? null : ex.getString("osd");
            final String who = TextUtils.isEmpty(osd) ? "src " + la : osd.trim();
            String block = !standby ? "not in standby"
                    : !isSourceType(type) || la <= 0 || la >= 15 ? "not a source device"
                    : !Boolean.TRUE.equals(CecSettings.wakeOn(ctx)) ? "turn on with an HDMI device is off"
                    : StandbyState.shutdownInFlight() ? "power-off in progress" : null;
            if (block != null) {
                Log.i(TAG, "cec_wake " + who + " ignored: " + block);
                return r;
            }
            Log.i(TAG, "cec_wake " + who + " accepted: leaving standby");
            Ui.main().post(() -> {
                sCecWake = true;
                LampStandby.exitForCec(ctx, "cec_otp:" + who);
            });
            r.putBoolean("accepted", true);
        } catch (Throwable t) {
            Log.w(TAG, "wake request: " + t);
        }
        return r;
    }
}
