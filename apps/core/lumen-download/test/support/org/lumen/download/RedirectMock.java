// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.download;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The one test double of every client that follows a redirect (the shared ParallelDownload.request, the Live
 * installer, the About catalog, Home's photos and art, the updater): a loopback ORIGIN that answers {@code /r} with a
 * redirect to {@link #location} (and {@code /ok} with 200), and a loopback PROXY that every address outside loopback
 * is sent through ({@link ProxySelector}), so a name like stats.lumen-os.net needs no DNS: the connections that reach
 * the proxy are exactly the connections a client made to a host. A client that is refused a host never reaches it:
 * {@link #proxied()} counts 0. The JDK never follows a redirect from http to https on its own, so a test that wants the
 * old JDK-followed hop to be red (and the new gate alone to refuse it) names a plain http host. Plain JDK, loopback only.
 */
public final class RedirectMock implements AutoCloseable {
    private final ServerSocket origin, proxy;
    private final ProxySelector before;
    private final AtomicInteger hits = new AtomicInteger(), proxied = new AtomicInteger();
    private final List<String> seen = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean closed;
    /** where {@code /r} redirects to */
    public volatile String location = "";
    /** runs while the answer of {@code /r} is on its way (the "no contact" switch goes on here) */
    public volatile Runnable beforeAnswer = () -> { };

    public RedirectMock() throws IOException {
        InetAddress lo = InetAddress.getByName("127.0.0.1");
        origin = new ServerSocket(0, 50, lo);
        proxy = new ServerSocket(0, 50, lo);
        before = ProxySelector.getDefault();
        Proxy via = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(lo, proxy.getLocalPort()));
        ProxySelector.setDefault(new ProxySelector() {
            @Override public List<Proxy> select(URI u) {
                String h = u.getHost();
                return Collections.singletonList("127.0.0.1".equals(h) || "localhost".equals(h) ? Proxy.NO_PROXY : via);
            }

            @Override public void connectFailed(URI u, SocketAddress a, IOException e) { }
        });
        serve(origin, false);
        serve(proxy, true);
    }

    /** http://127.0.0.1:port + path of the origin */
    public String url(String path) { return "http://127.0.0.1:" + origin.getLocalPort() + path; }

    /** requests the origin answered */
    public int hits() { return hits.get(); }

    /** connections that reached a host outside loopback (the proxy): what a refused client must never make */
    public int proxied() { return proxied.get(); }

    /** the request lines and headers of every request the origin got, one string each */
    public List<String> requests() {
        synchronized (seen) {
            return new ArrayList<>(seen);
        }
    }

    public void reset() {
        hits.set(0);
        proxied.set(0);
        seen.clear();
        location = "";
        beforeAnswer = () -> { };
    }

    private void serve(ServerSocket ss, boolean isProxy) {
        Thread t = new Thread(() -> {
            while (!closed) {
                try {
                    Socket s = ss.accept();
                    if (isProxy) proxied.incrementAndGet();
                    answer(s, isProxy);
                } catch (IOException e) {
                    if (closed) return;
                }
            }
        }, isProxy ? "mock-proxy" : "mock-origin");
        t.setDaemon(true);
        t.start();
    }

    private void answer(Socket s, boolean isProxy) {
        try (Socket c = s) {
            c.setSoTimeout(5000);
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.ISO_8859_1));
            StringBuilder req = new StringBuilder();
            for (String l; (l = in.readLine()) != null && !l.isEmpty(); ) req.append(l).append('\n');
            String line = req.toString().split("\n", 2)[0];
            OutputStream out = c.getOutputStream();
            String head;
            if (isProxy) {
                head = "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
            } else {
                hits.incrementAndGet();
                seen.add(req.toString());
                if (line.contains(" /r")) {
                    beforeAnswer.run();
                    head = "HTTP/1.1 302 Found\r\nLocation: " + location + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                } else {
                    head = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok";
                }
            }
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
        } catch (IOException ignored) {
            // a client that went away
        }
    }

    @Override public void close() {
        closed = true;
        ProxySelector.setDefault(before);
        try {
            origin.close();
            proxy.close();
        } catch (IOException ignored) {
            // closing
        }
    }
}
