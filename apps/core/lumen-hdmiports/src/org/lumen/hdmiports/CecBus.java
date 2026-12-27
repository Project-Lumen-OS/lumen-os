// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.util.Log;

import java.util.List;
import java.util.Objects;

/**
 * The HDMI-CEC devices that the framework knows (HdmiControlManager.getConnectedDevices, permission HDMI_CEC). It keeps the list
 * itself, so a read costs a call into system_server and nothing on the bus. Not on the main thread. Never throws.
 */
public final class CecBus {
    private static final String TAG = "LumenCec";

    private CecBus() {}

    /** The framework's CEC service, null on a projector without it. */
    public static HdmiControlManager service(Context c) {
        try {
            return c.getSystemService(HdmiControlManager.class);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Every device on the bus but the projector itself (address 0), [] when there is none or the list cannot be read. */
    public static List<HdmiDeviceInfo> devices(Context c) {
        try {
            HdmiControlManager m = service(c);
            List<HdmiDeviceInfo> all = m == null ? null : m.getConnectedDevices();
            if (all == null) return List.of();
            return all.stream().filter(Objects::nonNull).filter(d -> d.isCecDevice() && d.getLogicalAddress() != 0).toList();
        } catch (Throwable t) {
            Log.w(TAG, "getConnectedDevices: " + t);
            return List.of();
        }
    }

    /** The first audio system (soundbar, receiver), null when none is listed. */
    public static HdmiDeviceInfo audioSystem(Context c) {
        for (HdmiDeviceInfo d : devices(c)) if (d.getDeviceType() == HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM) return d;
        return null;
    }
}
