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

import java.util.ArrayList;
import java.util.List;

/** What the projector itself knows about its user, so that no line of a report says it. */
final class PersonalValues {
    private PersonalValues() {}

    /**
     * Values that identify the user and that the device itself knows: saved / current Wi-Fi names, the
     * projector's own name, paired Bluetooth device names, serial numbers. They are only fed to the Scrubber
     * (replaced by tokens); none of them is written anywhere. The answer is the line about paired devices for the summary.
     */
    static String feed(Context c, ReportDraft r) {
        try {
            wifi(c, r.scrubber);
        } catch (Throwable t) {
            r.note("wifi names for scrubbing: " + t.getClass().getSimpleName() + " (regexes still apply)");
        }
        try {
            ownName(r.scrubber, Settings.Global.getString(c.getContentResolver(), Settings.Global.DEVICE_NAME));
            ownName(r.scrubber, Settings.Secure.getString(c.getContentResolver(), "bluetooth_name"));
        } catch (Throwable t) {
            Log.w(ReportConfig.TAG, "device name: " + t);
        }
        String paired;
        try {
            paired = bluetooth(c, r.scrubber);
        } catch (Throwable t) {
            paired = "not readable (" + t.getClass().getSimpleName() + ")";
        }
        try {
            r.scrubber.addLiteral(Build.getSerial(), "serial");      // READ_PRIVILEGED_PHONE_STATE: usually refused
        } catch (Throwable ignored) {
            // the serial regexes still apply
        }
        for (String p : new String[] {"ro.serialno", "ro.boot.serialno"}) {
            String v = ReportSummary.prop(p);
            if (!"unknown".equalsIgnoreCase(v)) r.scrubber.addLiteral(v, "serial");
        }
        return paired;
    }

    @SuppressWarnings("deprecation")                     // WifiConfiguration: still the API for saved networks
    private static void wifi(Context c, Scrubber s) {
        WifiManager wm = c.getSystemService(WifiManager.class);
        if (wm == null) return;
        List<WifiConfiguration> saved = wm.getConfiguredNetworks();
        if (saved != null) for (WifiConfiguration w : saved) wifiName(s, w.SSID);
        WifiInfo wi = wm.getConnectionInfo();
        if (wi != null) wifiName(s, wi.getSSID());
    }

    /** "2 paired: &lt;bt-device-1&gt; (LE), ? (classic)": only the token, a name too short to become a literal (&lt; 3 chars) is not printed either. */
    private static String bluetooth(Context c, Scrubber s) {
        BluetoothManager bm = c.getSystemService(BluetoothManager.class);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null) return "";
        ownName(s, a.getName());
        List<String> paired = new ArrayList<>();
        for (BluetoothDevice d : a.getBondedDevices()) {
            String name = d.getName();
            s.addLiteral(name, "bt-device");
            s.addLiteral(d.getAlias(), "bt-device");
            String shown = name == null ? null : s.scrub(name);
            paired.add((shown == null || shown.equals(name) ? "?" : shown) + " (" + btType(d.getType()) + ")");
        }
        return paired.size() + " paired" + (paired.isEmpty() ? "" : ": " + String.join(", ", paired));
    }

    private static void wifiName(Scrubber s, String ssid) {
        if (ssid == null || WifiManager.UNKNOWN_SSID.equals(ssid)) return;
        s.addLiteral(ssid, "wifi");
    }

    /** The name of the projector; a factory name says nothing. */
    private static void ownName(Scrubber s, String name) {
        if (name == null) return;
        String n = name.trim();
        if (!n.equalsIgnoreCase(Build.MODEL) && !n.equalsIgnoreCase(ReportSummary.prop("bluetooth.device.default_name"))) s.addLiteral(n, "device-name");
    }

    private static String btType(int t) {
        return switch (t) {
            case BluetoothDevice.DEVICE_TYPE_LE -> "LE";
            case BluetoothDevice.DEVICE_TYPE_CLASSIC -> "classic";
            case BluetoothDevice.DEVICE_TYPE_DUAL -> "dual";
            default -> "unknown";
        };
    }
}
