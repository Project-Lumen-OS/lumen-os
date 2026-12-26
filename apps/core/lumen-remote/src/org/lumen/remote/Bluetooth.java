// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;
import android.util.Log;

/** The Bluetooth of the projector as the pairing asks for it: the adapter, its name, Bluetooth audio, the permissions. Nothing throws. Any thread. */
final class Bluetooth {
    private static final String[] PERMISSIONS = {Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
    /** The profiles whose sound shares the radio with a scan: A2DP, LE audio, hearing aid. */
    private static final int[] AUDIO = {BluetoothProfile.A2DP, 22 /* LE_AUDIO */, 21 /* HEARING_AID */};
    /** The broadcasts that tell of them. */
    static final String[] AUDIO_CHANGED = {"android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED",
            "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED", "android.bluetooth.hearingaid.profile.action.CONNECTION_STATE_CHANGED"};

    private final Context app;

    Bluetooth(Context app) { this.app = app; }

    BluetoothAdapter adapter() {
        try {
            BluetoothManager m = app.getSystemService(BluetoothManager.class);
            return m == null ? null : m.getAdapter();
        } catch (Throwable t) {
            return null;
        }
    }

    /** The adapter while Bluetooth is on, else null. */
    BluetoothAdapter on() {
        BluetoothAdapter a = adapter();
        return a == null || !a.isEnabled() ? null : a;
    }

    /** The name of this projector, "" when unknown. */
    String ownName() {
        try {
            BluetoothAdapter a = adapter();
            String n = a == null ? null : a.getName();
            return n == null ? "" : n;
        } catch (Throwable t) {
            return "";
        }
    }

    static boolean audioConnected(BluetoothAdapter a) {
        for (int p : AUDIO) {
            try {
                if (a.getProfileConnectionState(p) == BluetoothProfile.STATE_CONNECTED) return true;
            } catch (Throwable ignored) {
                // a profile that does not answer has no connection
            }
        }
        return false;
    }

    boolean permitted() {
        for (String p : PERMISSIONS) if (!granted(p)) return false;
        return true;
    }

    private boolean granted(String p) { return app.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    /**
     * BLUETOOTH_SCAN (neverForLocation) and BLUETOOTH_CONNECT are dangerous. The default-permissions XML of the image grants them. Where it
     * did not run the app grants them to itself: GRANT_RUNTIME_PERMISSIONS = signature|installer|verifier, and
     * PermissionManagerServiceImpl.grantRuntimePermissionInternal only enforces that permission.
     */
    void takePermissions() {
        for (String p : PERMISSIONS) {
            if (granted(p)) continue;
            try {
                app.getPackageManager().grantRuntimePermission(app.getPackageName(), p, Process.myUserHandle());
                Log.i(RemotePairing.TAG, "self-granted " + p + " -> " + granted(p));
            } catch (Throwable t) {
                Log.w(RemotePairing.TAG, "self-grant " + p + ": " + t);
            }
        }
    }
}
