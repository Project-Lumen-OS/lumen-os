// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidHost;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.SafeHandler;

/**
 * Connects a bonded remote whose link is down over the HID host of Android (from the X50 RemotePair). On the thread of the pairing.
 */
final class HidLink {
    private static final String TAG = RemotePairing.TAG;

    private final Context app;
    private final SafeHandler h;
    private final Bluetooth bluetooth;
    private final BondedRemotes remotes;
    /** The proxy of the profile, null until the stack hands it over. */
    private BluetoothHidHost hid;
    private long askedAt;

    HidLink(Context app, SafeHandler h, Bluetooth bluetooth, BondedRemotes remotes) {
        this.app = app;
        this.h = h;
        this.bluetooth = bluetooth;
        this.remotes = remotes;
    }

    /** Asks the stack for the HID host (again after Bluetooth on). Every bonded remote is asked to connect once it is there. */
    void bind() {
        try {
            BluetoothAdapter a = bluetooth.adapter();
            if (a == null || hid != null) return;
            a.getProfileProxy(app, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int p, BluetoothProfile proxy) {
                    h.post(() -> {
                        hid = (BluetoothHidHost) proxy;
                        Log.i(TAG, "HID host proxy connected");
                        connectAll("HID host ready");
                    });
                }

                @Override public void onServiceDisconnected(int p) { h.post(() -> hid = null); }
            }, BluetoothProfile.HID_HOST);
        } catch (Throwable t) {
            Log.w(TAG, "HID host proxy: " + t);
        }
    }

    /** Every bonded remote that is not connected is asked to connect (boot, screen on, recover window). */
    void connectAll(String why) {
        askedAt = SystemClock.elapsedRealtime();
        BluetoothAdapter a = bluetooth.on();
        if (a == null || !bluetooth.permitted()) return;
        for (BluetoothDevice d : remotes.bonded(a)) if (!BondedRemotes.linked(d)) connect(d, why);
    }

    long sinceAsked(long now) { return now - askedAt; }

    /**
     * Allows the HID host for d, which also connects it (AOSP HidHostService.setConnectionPolicy connects a device
     * set to CONNECTION_POLICY_ALLOWED). A direct system API call (BLUETOOTH_PRIVILEGED), no reflection.
     */
    void connect(BluetoothDevice d, String why) {
        if (hid == null) {
            bind();
            return;
        }
        try {
            boolean ok = hid.setConnectionPolicy(d, BluetoothProfile.CONNECTION_POLICY_ALLOWED);
            Log.i(TAG, "HID allow + connect " + d.getAddress() + " (" + why + ") -> " + ok);
        } catch (Throwable t) {
            Log.w(TAG, "HID connect " + d.getAddress() + ": " + t);
        }
    }
}
