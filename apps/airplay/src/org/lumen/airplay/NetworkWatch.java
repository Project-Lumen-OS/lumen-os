/*
 * Watches the networks in which phones find the projector (Wi-Fi and cable).
 * Taken out of AirPlayService, which is ported to Java from jqssun/android-airplay-server v0.0.31
 * service/AirPlayService.kt (GPL-3.0).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.system.OsConstants;
import android.util.Log;

import java.net.Inet4Address;
import java.util.TreeSet;
import java.util.function.Consumer;

/** Main thread. */
final class NetworkWatch {
    private final ConnectivityManager connectivity;
    private final Handler main;
    private final Consumer<NetworkAddresses.Change> changed;
    private final NetworkAddresses<Network> addresses = new NetworkAddresses<>();
    private ConnectivityManager.NetworkCallback callback;

    /** {@code changed} hears of every report of Android, also when the addresses are the same. */
    NetworkWatch(ConnectivityManager connectivity, Handler main, Consumer<NetworkAddresses.Change> changed) {
        this.connectivity = connectivity;
        this.main = main;
        this.changed = changed;
    }

    /** A network is up. */
    boolean up() { return addresses.any(); }

    void start() {
        if (callback != null) return;
        callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onLinkPropertiesChanged(Network n, LinkProperties lp) {
                String is = lasting(lp);
                main.post(() -> {
                    addresses.put(n, is);
                    changed.accept(addresses.look());
                });
            }

            @Override public void onLost(Network n) {
                main.post(() -> {
                    addresses.remove(n);
                    changed.accept(addresses.look());
                });
            }
        };
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();   // keeps NOT_VPN: a VPN's addresses are not where senders are
        try {
            connectivity.registerNetworkCallback(req, callback);
        } catch (Throwable t) {
            Log.w(AirPlayService.TAG, "network callback: " + t);
            callback = null;
        }
    }

    void stop() {
        if (callback != null) {
            try {
                connectivity.unregisterNetworkCallback(callback);
            } catch (Throwable ignored) {
            }
            callback = null;
        }
        addresses.clear();
    }

    /**
     * Interface + IPv4 addresses + stable IPv6 addresses. IPv6 temporary (privacy) and
     * deprecated addresses rotate on their own and NsdManager's advertiser follows them; they
     * must not make the receiver drop out of the senders' lists for a re-announce.
     */
    private static String lasting(LinkProperties lp) {
        TreeSet<String> sorted = new TreeSet<>();
        int unstable = OsConstants.IFA_F_TEMPORARY | OsConstants.IFA_F_DEPRECATED | OsConstants.IFA_F_TENTATIVE;
        for (LinkAddress la : lp.getLinkAddresses()) {
            if (!(la.getAddress() instanceof Inet4Address) && (la.getFlags() & unstable) != 0) continue;
            sorted.add(la.getAddress().getHostAddress());
        }
        StringBuilder sb = new StringBuilder(String.valueOf(lp.getInterfaceName())).append(':');
        for (String a : sorted) sb.append(a).append(',');
        return sb.toString();
    }
}
