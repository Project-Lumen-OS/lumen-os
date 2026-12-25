// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** The network of a test: every connection leads to a door on this computer that nobody opens, and the host it was meant for is written down. */
final class AskedHosts extends ProxySelector implements AutoCloseable {
    private final ProxySelector before = ProxySelector.getDefault();
    private final Set<String> hosts = Collections.synchronizedSet(new TreeSet<>());

    AskedHosts() { ProxySelector.setDefault(this); }

    @Override public List<Proxy> select(URI u) {
        hosts.add(u.getHost());
        return List.of(new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 1)));
    }

    @Override public void connectFailed(URI u, SocketAddress a, IOException e) { }

    /** The hosts since the last look. */
    Set<String> asked() {
        synchronized (hosts) {
            Set<String> out = new TreeSet<>(hosts);
            hosts.clear();
            return out;
        }
    }

    @Override public void close() { ProxySelector.setDefault(before); }
}
