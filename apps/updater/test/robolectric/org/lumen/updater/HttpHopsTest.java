// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.Assert.assertThrows;
import static org.lumen.updater.FakeGitHub.at;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.privacy.NoContact;

/**
 * The requests of the updater and the switch "No contact with Lumen servers". A redirect is followed by hand, and before
 * the next address is opened the switch is asked again. What cannot be asked counts as on. No library sends a request a
 * second time behind the back of the updater.
 */
public final class HttpHopsTest extends OnAProjector {
    private static final String LUMEN = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x/y.json";
    private final List<HttpServer> servers = new ArrayList<>();

    @Before
    public void theSwitchIsOff() {
        p.store();          // from here on the updater can read the switch
        no(false);
    }

    @After
    public void stop() { servers.forEach(s -> s.stop(0)); }

    private void no(boolean contact) { NoContact.set(p.app, contact); }

    private HttpsServer server(com.sun.net.httpserver.HttpHandler h) throws IOException {
        HttpsServer s = FakeGitHub.server(h);
        servers.add(s);
        return s;
    }

    private static void redirect(HttpExchange ex, String to) throws IOException {
        ex.getResponseHeaders().add("Location", to);
        ex.sendResponseHeaders(302, -1);
    }

    private static void answer(HttpExchange ex) throws IOException {
        ex.sendResponseHeaders(200, 5);
        ex.getResponseBody().write("asset".getBytes(StandardCharsets.UTF_8));
    }

    private static String fetch(String url) throws IOException { return new String(Http.fetch(url, 1000, null), StandardCharsets.UTF_8); }

    @Test
    public void aRedirectIsFollowedUntilTheSwitchGoesOn() throws IOException {
        AtomicInteger first = new AtomicInteger(), second = new AtomicInteger();
        AtomicBoolean flip = new AtomicBoolean();
        HttpsServer b = server(ex -> {
            second.incrementAndGet();
            answer(ex);
        });
        HttpsServer a = server(ex -> {
            first.incrementAndGet();
            if (flip.get()) no(true);       // while the first answer is on its way
            redirect(ex, at(b, "/asset/1"));
        });
        assertThat(fetch(at(a, "/download/x"))).isEqualTo("asset");
        assertThat(second.get()).isEqualTo(1);
        flip.set(true);
        assertThrows(IOException.class, () -> fetch(at(a, "/download/x")));
        no(false);
        assertThrows(IOException.class, () -> Http.fetchFresh(at(a, "/download/y.json"), 1000));
        assertThat(first.get()).isEqualTo(3);
        assertWithMessage("the second address was asked again").that(second.get()).isEqualTo(1);
    }

    @Test
    public void withTheSwitchOnNoAddressOfOursIsOpened() {
        no(true);
        IOException e = assertThrows(IOException.class, () -> Http.open(LUMEN));
        assertThat(e).hasMessageThat().startsWith("no contact");
    }

    /** The store hands the switch over. Before that nobody can read it. */
    @Test
    public void aSwitchThatCannotBeReadCountsAsOn() throws IOException {
        AtomicInteger asked = new AtomicInteger();
        HttpsServer a = server(ex -> {
            asked.incrementAndGet();
            answer(ex);
        });
        Http.sNet = null;
        assertThrows(IOException.class, () -> fetch(at(a, "/download/x")));
        assertThrows(IOException.class, () -> Http.fetchFresh(at(a, "/download/y.json"), 1000));
        assertThrows(IOException.class, () -> Http.post(at(a, "/ping"), new byte[] {'{', '}'}, 1000));
        assertThat(Http.OPENER.allowed(new URL(at(a, "/x")))).isFalse();
        assertThat(asked.get()).isEqualTo(0);
        Http.sNet = p.app;
        assertThat(fetch(at(a, "/download/x"))).isEqualTo("asset");
    }

    @Test
    public void aCircleOfRedirectsEnds() throws IOException {
        AtomicInteger hits = new AtomicInteger();
        HttpsServer a = server(ex -> {
            hits.incrementAndGet();
            redirect(ex, "https://127.0.0.1:" + ex.getLocalAddress().getPort() + "/again");
        });
        IOException e = assertThrows(IOException.class, () -> fetch(at(a, "/start")));
        assertThat(e).hasMessageThat().contains("too many redirects");
        assertThat(hits.get()).isAtMost(6);
    }

    @Test
    public void aRedirectAwayFromHttpsIsNotOpened() throws IOException {
        AtomicInteger plain = new AtomicInteger();
        HttpServer open = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        servers.add(open);
        open.createContext("/", ex -> {
            plain.incrementAndGet();
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        open.start();
        HttpsServer a = server(ex -> redirect(ex, "http://127.0.0.1:" + open.getAddress().getPort() + "/x"));
        assertThrows(IOException.class, () -> fetch(at(a, "/start")));
        assertThat(plain.get()).isEqualTo(0);
    }

    /** The server takes the request and hangs up. A plain connection of the library asks a second time by itself. */
    @Test
    public void aRequestIsSentOnce() throws Exception {
        try (SSLServerSocket ss = (SSLServerSocket) FakeGitHub.TLS.getServerSocketFactory().createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            AtomicInteger accepted = new AtomicInteger();
            Thread t = new Thread(() -> hangUp(ss, accepted), "hangs up");
            t.setDaemon(true);
            t.start();
            String u = "https://127.0.0.1:" + ss.getLocalPort() + "/x";
            HttpsURLConnection plain = (HttpsURLConnection) new URL(u).openConnection();
            assertThrows(IOException.class, plain::getResponseCode);
            assertWithMessage("a plain connection").that(accepted.getAndSet(0)).isEqualTo(2);
            assertThrows(IOException.class, () -> fetch(u));
            assertThat(accepted.getAndSet(0)).isEqualTo(1);
            assertThrows(IOException.class, () -> Http.fetchFresh(u, 10));
            assertThat(accepted.get()).isEqualTo(1);
        }
    }

    private static void hangUp(SSLServerSocket at, AtomicInteger accepted) {
        try {
            while (true) {
                try (SSLSocket c = (SSLSocket) at.accept()) {
                    accepted.incrementAndGet();
                    InputStream in = c.getInputStream();
                    StringBuilder request = new StringBuilder();
                    for (int b; !request.toString().endsWith("\r\n\r\n") && (b = in.read()) >= 0; ) request.append((char) b);
                }
            }
        } catch (IOException closed) {
            // the test is over
        }
    }
}
