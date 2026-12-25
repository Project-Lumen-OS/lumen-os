// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.cec;

/** Whether an HDMI device may turn the projector on, and whether one did. Plain Java. */
public final class WakeRules {
    private WakeRules() {}

    /** The device types of HDMI-CEC that play something: recorder 1, tuner 3, playback 4 (HdmiDeviceInfo). */
    public static boolean isSource(int type) {
        return type == 1 || type == 3 || type == 4;
    }

    /**
     * Why the device at logical address {@code la} may not end a standby now, null when it may. Stock decides by its two switches
     * only, HDMI-CEC and "Turn on with an HDMI device", at every hour and during the first setup too. A switch is null when it
     * could not be read.
     */
    public static String refusal(int type, int la, Boolean master, Boolean wake, boolean poweringOff) {
        if (!isSource(type) || la <= 0 || la >= 15) return "not a source device";
        if (!Boolean.TRUE.equals(master)) return master == null ? "HDMI-CEC not available" : "HDMI-CEC off";
        if (!Boolean.TRUE.equals(wake)) return "turn on with an HDMI device is off";
        return poweringOff ? "power-off in progress" : null;
    }

    /**
     * The vendor's wake source id of a CEC wake: stock getWakeUpSource returns the hex id of /sys/mtk_pm/wakeup_reason/id
     * unchanged (libporting PlatformSys::getWakeupSource), and the dtbo's wakeup-source/cec0 node has id 4 on G0082, the RS 20
     * line and G0130. XRMService of the stock X50 reads the same 4.
     */
    public static final int CEC_WAKE_SOURCE = 4;
    /** The SoC was suspended during the sleep when elapsedRealtime - uptimeMillis grew by at least this much. */
    public static final long SUSPENDED_MIN_MS = 1_000;

    /**
     * Was this wake an HDMI device's? Only when the SoC really suspended during the sleep (the vendor's wake source is then the one
     * of this resume, not of an earlier one) and the vendor names cec0. A wake that the vendor does not name is the user's: a CEC
     * wake taken for the user's only shows the remote prompt once, a user's wake taken for a CEC wake would hide it.
     */
    public static boolean wokeByHdmi(boolean suspended, Integer vendorSource) {
        return suspended && vendorSource != null && vendorSource == CEC_WAKE_SOURCE;
    }
}
