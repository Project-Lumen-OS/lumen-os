// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

/**
 * The ports of a {@link VcontrolServer}: UDP for the phone's broadcast "findDevice" (stock xgimi.com.udpserver.FindDevice), UDP for JSON commands (stock UdpThread), the
 * UDP port of the phone where every answer to a UDP message goes (stock UdpSender), TCP for framed JSON commands (stock com.xgimi.tcp.ServerThread DEFAULT_PORT). Tests
 * take free ones.
 */
public record Endpoints(int discovery, int commands, int phone, int tcp) {
    public static final Endpoints STOCK = new Endpoints(16752, 16750, 16751, 13145);
}
