// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.model.NetIcon;
import org.lumen.home.ui.StatusView;

/**
 * The corner's network mark ({@link NetIcon}): the default network's transports, its validation and the Wi-Fi strength. A VPN
 * network carries its underlying transports, so Wi-Fi under a VPN shows the bars and the key.
 */
final class NetworkMark {
    private NetworkMark() {}

    static void show(Context c, StatusView corner) {
        boolean connected = false, wifi = false, eth = false, vpn = false, ok = false;
        int level = -1;
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc != null) {
                connected = true;
                wifi = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                eth = nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                vpn = nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
                ok = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                if (vpn && !wifi && !eth) {
                    for (Network u : cm.getAllNetworks()) {
                        NetworkCapabilities uc = cm.getNetworkCapabilities(u);
                        if (uc == null || uc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                        wifi |= uc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                        eth |= uc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                    }
                }
            }
            if (wifi && !eth) {
                WifiManager wm = c.getSystemService(WifiManager.class);
                @SuppressWarnings("deprecation") int rssi = wm.getConnectionInfo().getRssi();
                int max = Math.max(1, wm.getMaxSignalLevel());
                level = Math.round(wm.calculateSignalLevel(rssi) * 4f / max);
            }
        } catch (Throwable t) {
            Log.w(App.TAG, "network mark: " + t);
        }
        corner.setNet(NetIcon.of(connected, wifi, eth, ok, level), NetIcon.vpn(connected, vpn));
    }
}
