// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import android.hardware.hdmi.HdmiDeviceInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * The game consoles in the framework's HDMI-CEC device list (HdmiControlManager.getConnectedDevices, permission
 * HDMI_CEC), by the one rule {@link GameDevice}. A port is the one the physical address leads to, so a console behind an
 * AV receiver counts for the receiver's port. The same device may be listed twice (its TV input carries a copy that gets
 * the name later): a vendor id alone never speaks for a device that another entry names. Nothing here throws on a
 * malformed entry.
 */
public final class GameDevices {
    /** For a projector with one HDMI input: the port is not asked. */
    public static final int ANY_PORT = 0;
    /** The projector's own entry: the chip maker's vendor id ("mtk"). */
    private static final int VENDOR_SELF = 0x6D746B;

    /** A console on an HDMI port. */
    public static final class Console {
        public final GameDevice.Brand brand;
        /** The device's own CEC name; null while the framework has none, then only the vendor id says console. */
        public final String name;
        private final int physicalAddress;
        private final String line;

        Console(GameDevice.Brand brand, HdmiDeviceInfo d) {
            this.brand = brand;
            this.name = GameDevice.realName(d.getDisplayName());
            this.physicalAddress = d.getPhysicalAddress();
            this.line = brand + " " + describe(d);
        }

        /** What to call it: its own name, else the brand. */
        public String label() { return name != null ? name : brand.label; }

        /** The same for as long as this console stays on its port under this name. */
        public String key() { return brand + ":" + physicalAddress + ":" + (name == null ? "" : name); }

        @Override public String toString() { return line; }
    }

    private GameDevices() {}

    /** The CEC devices behind {@code port} that send a picture, never the projector itself. */
    public static List<HdmiDeviceInfo> sources(List<HdmiDeviceInfo> devices, int port) {
        List<HdmiDeviceInfo> out = new ArrayList<>();
        if (devices == null) return out;
        for (HdmiDeviceInfo d : devices) {
            try {
                if (d != null && d.isCecDevice() && (port == ANY_PORT || d.getPortId() == port) && !own(d) && sends(d)) out.add(d);
            } catch (Throwable ignored) {
                // the next entry may be good
            }
        }
        return out;
    }

    /** The first console behind {@code port}, null when there is none. */
    public static Console find(List<HdmiDeviceInfo> devices, int port) {
        List<HdmiDeviceInfo> sources = sources(devices, port);
        for (HdmiDeviceInfo d : sources) {
            if (GameDevice.realName(d.getDisplayName()) == null && namedElsewhere(sources, d)) continue;
            GameDevice.Brand b = GameDevice.brand(d.getDisplayName(), d.getVendorId(), d.getDeviceType() == HdmiDeviceInfo.DEVICE_PLAYBACK);
            if (b != null) return new Console(b, d);
        }
        return null;
    }

    /** False while a source behind {@code port} has neither a name nor a vendor id: it was only just found. */
    public static boolean settled(List<HdmiDeviceInfo> devices, int port) {
        List<HdmiDeviceInfo> sources = sources(devices, port);
        for (HdmiDeviceInfo d : sources) {
            int vendor = d.getVendorId();
            if (GameDevice.realName(d.getDisplayName()) == null && (vendor == 0 || vendor == HdmiDeviceInfo.VENDOR_ID_UNKNOWN)
                    && !namedElsewhere(sources, d)) return false;
        }
        return true;
    }

    /** One log line per device: the names and vendor ids of consoles are only known from such lines. */
    public static String describe(HdmiDeviceInfo d) {
        if (d == null) return "null";
        return "'" + d.getDisplayName() + "' port=" + d.getPortId() + " la=" + d.getLogicalAddress() + " pa=0x"
                + Integer.toHexString(d.getPhysicalAddress()) + " type=" + d.getDeviceType() + " vendor=0x"
                + Integer.toHexString(d.getVendorId()) + " power=" + d.getDevicePowerStatus();
    }

    private static boolean namedElsewhere(List<HdmiDeviceInfo> sources, HdmiDeviceInfo d) {
        for (HdmiDeviceInfo o : sources) {
            if (o.getLogicalAddress() == d.getLogicalAddress() && o.getPhysicalAddress() == d.getPhysicalAddress()
                    && GameDevice.realName(o.getDisplayName()) != null) return true;
        }
        return false;
    }

    private static boolean own(HdmiDeviceInfo d) {
        return d.getLogicalAddress() == 0 || d.getVendorId() == VENDOR_SELF || d.getDeviceType() == HdmiDeviceInfo.DEVICE_TV;
    }

    private static boolean sends(HdmiDeviceInfo d) {
        return d.isSourceType() || d.getDeviceType() == HdmiDeviceInfo.DEVICE_PLAYBACK;
    }
}
