/*
 * What the receiver keeps awake: multicast while it is advertised, the CPU and the Wi-Fi while a session plays.
 * Taken out of AirPlayService, which is ported to Java from jqssun/android-airplay-server v0.0.31
 * service/AirPlayService.kt (GPL-3.0).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import android.util.Log;

/** Main thread. */
final class ReceiverLocks {
    private static final String TAG = AirPlayService.TAG;
    private static final long SESSION_MAX_MS = 6 * 60 * 60 * 1000L;

    private final Context c;
    private WifiManager.MulticastLock multicast;
    private WifiManager.WifiLock wifi;
    private PowerManager.WakeLock cpu;

    ReceiverLocks(Context c) { this.c = c; }

    void holdMulticast() {
        if (multicast != null) return;
        try {
            multicast = c.getSystemService(WifiManager.class).createMulticastLock("lumen-airplay-mdns");
            multicast.setReferenceCounted(false);
            multicast.acquire();
        } catch (Throwable t) {
            Log.w(TAG, "multicast lock: " + t);
            multicast = null;
        }
    }

    void letMulticast() {
        if (multicast != null && multicast.isHeld()) multicast.release();
        multicast = null;
    }

    void holdSession() {
        try {
            if (cpu == null) {
                cpu = c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen-airplay:session");
                cpu.setReferenceCounted(false);
            }
            cpu.acquire(SESSION_MAX_MS);
            if (wifi == null) {
                wifi = c.getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "lumen-airplay:session");
                wifi.setReferenceCounted(false);
            }
            wifi.acquire();
        } catch (Throwable t) {
            Log.w(TAG, "session locks: " + t);
        }
    }

    void letSession() {
        try {
            if (cpu != null && cpu.isHeld()) cpu.release();
            if (wifi != null && wifi.isHeld()) wifi.release();
        } catch (Throwable t) {
            Log.w(TAG, "release locks: " + t);
        }
    }
}
