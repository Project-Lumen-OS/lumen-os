// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.text.TextUtils;
import android.util.Log;

import org.lumen.hdmiports.CecBus;
import org.lumen.hdmiports.GameDevice;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * MODULE "cec" (cec spec 3.2 CecDevices): a snapshot of the HDMI-CEC devices system_server knows
 * (HdmiControlManager.getConnectedDevices, @SystemApi, HDMI_CEC) for the panel's device list and the
 * soundbar wake. No polling of our own: system_server's HotplugDetectionAction already polls the bus;
 * the list is read when the panel page is shown and when a wake needs it. Worker thread only.
 */
final class CecDevices {
    private static final String TAG = "LumenCec";

    /** One device as the panel shows it. */
    static final class Dev {
        final int id, la, port, type, power;
        final String name;
        /** org.lumen.tvinput's CEC child input for this device (null: only the port input exists). */
        String inputId;

        Dev(HdmiDeviceInfo d) {
            id = d.getId();
            la = d.getLogicalAddress();
            port = d.getPortId();
            type = d.getDeviceType();
            power = d.getDevicePowerStatus();
            String n = d.getDisplayName();
            name = TextUtils.isEmpty(n) ? "" : n.trim();
        }

        boolean isSource() {
            return GameDevice.plays(type);
        }

        boolean isAudioSystem() {
            return type == HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM;
        }
    }

    private CecDevices() {}

    /** Every CEC device behind our HDMI ports (no TV, no unregistered), sources first. */
    static List<Dev> read(Context c) {
        List<Dev> out = new ArrayList<>();
        for (HdmiDeviceInfo d : CecBus.devices(c)) if (d.getLogicalAddress() != 15 && d.getPortId() > 0) out.add(new Dev(d));
        if (!out.isEmpty()) attachInputs(c, out);
        out.sort(Comparator.comparing(Dev::isSource).reversed().thenComparingInt(d -> d.port).thenComparingInt(d -> d.la));
        return out;
    }

    /** Any CEC device at all (a reason to keep the CPU up for the &lt;Standby&gt; broadcast). */
    static boolean any(Context c) { return !CecBus.devices(c).isEmpty(); }

    /** Child inputs of org.lumen.tvinput (TvInputInfo with a parent and this device's HdmiDeviceInfo id). */
    private static void attachInputs(Context c, List<Dev> devs) {
        try {
            TvInputManager tim = c.getSystemService(TvInputManager.class);
            List<TvInputInfo> all = tim == null ? null : tim.getTvInputList();
            if (all == null) return;
            for (TvInputInfo i : all) {
                if (i == null || i.getParentId() == null || i.getHdmiDeviceInfo() == null) continue;
                if (i.getServiceInfo() == null || !"org.lumen.tvinput".equals(i.getServiceInfo().packageName)) continue;
                int id = i.getHdmiDeviceInfo().getId();
                for (Dev d : devs) if (d.id == id) d.inputId = i.getId();
            }
        } catch (Throwable t) {
            Log.w(TAG, "getTvInputList: " + t);
        }
    }
}
