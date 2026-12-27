// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

import java.util.LinkedHashMap;
import java.util.Map;

/** One message being answered: what came in, from whom, and the TCP port while it listens (stock Params). */
final class Exchange {
    final Request request;
    final Peer peer;
    /** The listening TCP port, null while the TCP input is down. */
    final Integer tcpPort;

    Exchange(Request request, Peer peer, Integer tcpPort) {
        this.request = request;
        this.peer = peer;
        this.tcpPort = tcpPort;
    }

    /** Stock moduleControl: a blank msgid answers as "0". */
    String msgid() {
        String m = request.msgid;
        return m == null || m.trim().isEmpty() ? "0" : m;
    }

    /** Stock Params in Gson order: agreementType, isTcp, msgId, phoneIp, port (port only while TCP listens). */
    Map<String, Object> agreement() {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("agreementType", peer.tcp ? AgreementType.TCP : AgreementType.UDP);
        a.put("isTcp", tcpPort != null);
        a.put("msgId", msgid());
        a.put("phoneIp", peer.address);
        a.put("port", tcpPort);
        return a;
    }
}
