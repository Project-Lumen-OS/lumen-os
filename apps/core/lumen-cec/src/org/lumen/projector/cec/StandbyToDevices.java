// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.HdmiTvClient;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.hdmiports.CecBus;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * What the HDMI devices hear of a standby with the light off and Android awake. Around a sleep of Android HdmiControlService tells
 * them itself; here it does not notice anything, so this class says the same by the same settings:
 * <ul>
 *   <li>as it begins, with "Turn off HDMI devices with the projector" on: the TV takes the active source back (an echoed
 *       {@code <Standby>} of the old source is then not one of the active source), then a directed {@code <Standby>} to every
 *       device, the soundbar first;</li>
 *   <li>as it ends, with "Turn on the soundbar with the projector" on: {@code <System Audio Mode Request>}, and if the soundbar is
 *       still off after that, {@code <User Control Pressed>} Power On.</li>
 * </ul>
 * After a sleep of Android nothing is asked of the soundbar: the framework does it when its discovery is done, 12.5 s after the wake.
 * A request while the discovery runs makes AOSP turn System Audio off and end ARC (HdmiCecLocalDeviceTv
 * .changeSystemAudioMode), and every end and start of ARC may make the vendor write the EDID of the inputs anew.
 *
 * <p>The work runs on the thread of {@link CecVendorWake}. {@code dark} says whether the standby still holds.
 */
public final class StandbyToDevices {
    private static final String TAG = "LumenCec";
    static final long INTERNAL_TO_STANDBY_MS = 300;
    static final long SOUNDBAR_MS = 4_000;
    static final long SOUNDBAR_POWER_MS = 4_000;
    private static final Object SOUNDBAR = new Object();

    private StandbyToDevices() {}

    /** The light is off. */
    public static void began(Context ctx, BooleanSupplier dark, String why) {
        CecVendorWake.worker().removeCallbacksAndMessages(SOUNDBAR);
        CecVendorWake.worker().post(() -> standby(ctx, dark, why));
    }

    /** The light comes on again. */
    public static void ended(Context ctx, BooleanSupplier dark, String why) {
        CecVendorWake.worker().removeCallbacksAndMessages(SOUNDBAR);
        CecVendorWake.worker().postDelayed(() -> soundbar(ctx, dark, why, false), SOUNDBAR, SOUNDBAR_MS);
    }

    /** Android slept and woke: the soundbar is the framework's now. */
    public static void androidWoke() { CecVendorWake.worker().removeCallbacksAndMessages(SOUNDBAR); }

    private static void standby(Context ctx, BooleanSupplier dark, String why) {
        try {
            if (!Boolean.TRUE.equals(CecSettings.masterOn(ctx)) || !Boolean.TRUE.equals(CecSettings.sendStandbyOn(ctx))) return;
            if (!CecDevices.any(ctx)) return;
            HdmiControlManager m = CecSettings.hm(ctx);
            HdmiTvClient tv = m == null ? null : m.getTvClient();
            if (tv == null) return;
            tv.selectDevice(HdmiDeviceInfo.ADDR_INTERNAL, Runnable::run,
                    (result, la) -> Log.i(TAG, "standby: internal source selected -> " + result));
            SystemClock.sleep(INTERNAL_TO_STANDBY_MS);
            if (!dark.getAsBoolean()) return;                      // woken meanwhile
            // HdmiTvClient.sendStandby comes from the TV (address 0); HdmiControlManager.powerOffDevice would send from the
            // "remote control source" address, which a TV does not have
            List<CecDevices.Dev> devs = CecDevices.read(ctx);
            int sent = 0;
            for (int pass = 0; pass < 2; pass++) {
                for (CecDevices.Dev d : devs) {
                    if (d.isAudioSystem() != (pass == 0)) continue;
                    try {
                        tv.sendStandby(d.id);
                        sent++;
                    } catch (Throwable t) {
                        Log.w(TAG, "sendStandby " + d.la + ": " + t);
                    }
                }
            }
            Log.i(TAG, "standby: <Standby> to " + sent + " HDMI device(s) (" + why + ")");
        } catch (Throwable t) {
            Log.w(TAG, "standby to devices: " + t);
        }
    }

    private static void soundbar(Context ctx, BooleanSupplier dark, String why, boolean asked) {
        try {
            if (dark.getAsBoolean() || !ctx.getSystemService(PowerManager.class).isInteractive()) return;
            if (!CecSettings.avrOn(ctx)) return;
            if (!Boolean.TRUE.equals(CecSettings.masterOn(ctx)) || !Boolean.TRUE.equals(CecSettings.soundbarOn(ctx))) return;
            HdmiDeviceInfo avr = CecBus.audioSystem(ctx);
            HdmiControlManager m = CecSettings.hm(ctx);
            if (avr == null || m == null || m.getSystemAudioMode()) return;
            if (asked) {
                Log.i(TAG, "soundbar still off: <User Control Pressed> Power On to " + avr.getLogicalAddress());
                m.powerOnDevice(avr);
                return;
            }
            HdmiTvClient tv = m.getTvClient();
            if (tv == null) return;
            Log.i(TAG, "soundbar: <System Audio Mode Request> (" + why + ")");
            tv.setSystemAudioMode(true, result -> Log.i(TAG, "soundbar: system audio mode -> " + result));
            CecVendorWake.worker().postDelayed(() -> soundbar(ctx, dark, why, true), SOUNDBAR, SOUNDBAR_POWER_MS);
        } catch (Throwable t) {
            Log.w(TAG, "soundbar on: " + t);
        }
    }
}
