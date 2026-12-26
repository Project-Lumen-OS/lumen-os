// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import java.util.List;

/** What the projector itself knows about its user, so that no line of a report says it. */
final class PersonalValues {
    private PersonalValues() {}

    /**
     * Values that identify the user and that the device itself knows: saved / current Wi-Fi names, the
     * projector's own name, paired Bluetooth device names, serial numbers. They are only fed to the Scrubber
     * (replaced by tokens); none of them is written anywhere. The answer is the line about paired devices for the summary.
     */
    @SuppressWarnings("deprecation")                     // WifiConfiguration: still the API for saved networks
    static String feed(Context c, ReportDraft r) {
        String bluetoothLine = "";
        try {
            WifiManager wm = c.getSystemService(WifiManager.class);
            if (wm != null) {
                List<WifiConfiguration> saved = wm.getConfiguredNetworks();
                if (saved != null) for (WifiConfiguration w : saved) wifiName(r.scrubber, w.SSID);
                WifiInfo wi = wm.getConnectionInfo();
                if (wi != null) wifiName(r.scrubber, wi.getSSID());
            }
        } catch (Throwable t) {
            r.note("wifi names for scrubbing: " + t.getClass().getSimpleName() + " (regexes still apply)");
        }
        String model = Build.MODEL == null ? "" : Build.MODEL;
        String defaultBt = ReportSummary.prop("bluetooth.device.default_name");
        try {
            ownName(r.scrubber, Settings.Global.getString(c.getContentResolver(), Settings.Global.DEVICE_NAME), model, defaultBt);
            ownName(r.scrubber, Settings.Secure.getString(c.getContentResolver(), "bluetooth_name"), model, defaultBt);
        } catch (Throwable t) {
            Log.w(ReportConfig.TAG, "device name: " + t);
        }
        try {
            BluetoothManager bm = c.getSystemService(BluetoothManager.class);
            BluetoothAdapter a = bm == null ? null : bm.getAdapter();
            if (a != null) {
                ownName(r.scrubber, a.getName(), model, defaultBt);
                StringBuilder sb = new StringBuilder();
                int n = 0;
                for (BluetoothDevice d : a.getBondedDevices()) {
                    String name = d.getName();
                    r.scrubber.addLiteral(name, "bt-device");
                    r.scrubber.addLiteral(d.getAlias(), "bt-device");
                    // only the token: a name too short to become a literal (< 3 chars) is not printed either
                    String shown = name == null ? null : r.scrubber.scrub(name);
                    sb.append(n++ == 0 ? "" : ", ").append(shown == null || shown.equals(name) ? "?" : shown)
                            .append(" (").append(btType(d.getType())).append(')');
                }
                bluetoothLine = n + " paired" + (n > 0 ? ": " + sb : "");
            }
        } catch (Throwable t) {
            bluetoothLine = "not readable (" + t.getClass().getSimpleName() + ")";
        }
        try {
            r.scrubber.addLiteral(Build.getSerial(), "serial");      // READ_PRIVILEGED_PHONE_STATE: usually refused
        } catch (Throwable ignored) {
            // the serial regexes still apply
        }
        for (String p : new String[] {"ro.serialno", "ro.boot.serialno"}) {
            String v = ReportSummary.prop(p);
            if (!v.isEmpty() && !"unknown".equalsIgnoreCase(v)) r.scrubber.addLiteral(v, "serial");
        }
        return bluetoothLine;
    }

    private static void wifiName(Scrubber s, String ssid) {
        if (ssid == null || WifiManager.UNKNOWN_SSID.equals(ssid)) return;
        s.addLiteral(ssid, "wifi");
    }

    private static void ownName(Scrubber s, String name, String model, String defaultName) {
        if (name == null || name.trim().isEmpty()) return;
        String n = name.trim();
        if (n.equalsIgnoreCase(model) || n.equalsIgnoreCase(defaultName)) return;   // a factory name says nothing
        s.addLiteral(n, "device-name");
    }

    private static String btType(int t) {
        switch (t) {
            case BluetoothDevice.DEVICE_TYPE_LE: return "LE";
            case BluetoothDevice.DEVICE_TYPE_CLASSIC: return "classic";
            case BluetoothDevice.DEVICE_TYPE_DUAL: return "dual";
            default: return "unknown";
        }
    }
}
