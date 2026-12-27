// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.utils;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;
import java.util.Comparator;

/** Control inputs answer the local network only: loopback, link-local, private IPv4 and IPv6 unique local. */
public final class LanAddress {
    private LanAddress() {}

    public static boolean isLan(InetAddress a) {
        if (a == null) return false;
        if (a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()) return true;
        return a instanceof Inet6Address && (a.getAddress()[0] & 0xFE) == 0xFC;
    }

    /** The projector's own IPv4 address on the home network, a private one before a link-local one; "" without a network. */
    public static String own() {
        try {
            return Collections.list(NetworkInterface.getNetworkInterfaces()).stream().filter(LanAddress::up).flatMap(n -> Collections.list(n.getInetAddresses()).stream())
                    .filter(a -> a instanceof Inet4Address && isLan(a) && !a.isLoopbackAddress())
                    .min(Comparator.comparing(InetAddress::isLinkLocalAddress)).map(InetAddress::getHostAddress).orElse("");
        } catch (SocketException | RuntimeException e) {
            return "";
        }
    }

    private static boolean up(NetworkInterface n) {
        try {
            return n.isUp() && !n.isLoopback();
        } catch (SocketException e) {
            return false;
        }
    }
}
