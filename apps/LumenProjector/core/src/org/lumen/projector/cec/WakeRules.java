// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * WakeRules: the decisions of cec/CecPolicy around a wake, kept free of Android classes so test/cecwake/run.sh replays
 * them on the host (the stock scenario table, the stock X50 sniffer trace, Lumen HB logs of 2026-11-04).
 */
package org.lumen.projector.cec;

public final class WakeRules {
    /** After a wake, the app's &lt;System Audio Mode Request&gt; for "Turn on the soundbar with the projector". */
    public static final long AVR_ON_DELAY_MS = 4_000;

    private WakeRules() {}

    /**
     * May an HDMI device turn the projector on now? Null = yes, else the reason. Stock decides by its two switches only:
     * HDMI-CEC on and "Turn on with an HDMI device" on (newsettings writes the vendor flag from them, the vendor arms the
     * PM CEC wake source from that flag and keeps it at every hour, during the first setup too). Null values are
     * switches that could not be read.
     */
    public static String wakeBlock(Boolean master, Boolean wake) {
        if (!Boolean.TRUE.equals(master)) return master == null ? "HDMI-CEC not available" : "HDMI-CEC off";
        if (!Boolean.TRUE.equals(wake)) return "turn on with an HDMI device is off";
        return null;
    }

    /**
     * The vendor's wake source id of a CEC wake: stock getWakeUpSource returns the hex id of
     * /sys/mtk_pm/wakeup_reason/id unchanged (libporting PlatformSys::getWakeupSource), and the dtbo's
     * wakeup-source/cec0 node has id 4 on G0082, the RS 20 line and G0130 (the stock X50 XRMService reads the same 4).
     */
    public static final int CEC_WAKE_SOURCE = 4;
    /** The SoC was suspended during the sleep when elapsedRealtime - uptimeMillis grew by at least this much. */
    public static final long SUSPENDED_MIN_MS = 1_000;

    /**
     * Was this wake an HDMI device's? Only when the SoC really suspended during the sleep (the vendor's wake source is
     * then the one of this resume, not a stale one of an earlier sleep) and the vendor names cec0. A wake the vendor
     * does not name (unknown, a HAL error) is the user's, as on stock: a CEC wake taken for the user's only shows the
     * remote prompt once, a user's wake taken for a CEC wake would hide it.
     */
    public static boolean wokeByHdmi(boolean suspended, Integer vendorSource) {
        return suspended && vendorSource != null && vendorSource == CEC_WAKE_SOURCE;
    }

    /**
     * May the app ask the soundbar for System Audio after this wake? Only when Android itself did not sleep (the
     * lamp-only standby ends, no CEC restart in the framework). After an Android wake HdmiControlService allocates
     * its address and runs a DeviceDiscoveryAction (12.5 s in the stock X50 trace, Report Physical Address 11:46:57.060
     * to Give System Audio Mode Status 11:47:09.552); at its end SystemAudioAutoInitiationAction asks the soundbar
     * and starts ARC, the only System Audio step stock takes (no stock app calls setSystemAudioMode). An app request
     * while the discovery runs makes AOSP turn System Audio OFF and terminate ARC (HdmiCecLocalDeviceTv
     * .changeSystemAudioMode, Lumen services.jar :386-392), and every ARC end and start rewrites the HDMI inputs'
     * EDID on the HB (vendor "updateEdidInfo: bEnableArc:0|1", log 2026-11-04 15:40:08 / 15:40:15).
     */
    public static boolean appSystemAudioRequest(boolean androidWoke) {
        return !androidWoke;
    }
}
