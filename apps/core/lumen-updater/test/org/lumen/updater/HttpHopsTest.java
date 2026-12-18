// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.provider.Settings;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/**
 * The updater's requests and "No contact with Lumen servers" (Http, over a local TLS receiver): a redirect is followed by
 * hand, at most five hops, and the next address is checked (https, the switch) before it is connected; a connection
 * that ends before an answer is not resent behind the caller's back. Usage: HttpHopsTest KEYSTORE PASSWORD (the key
 * store is also the client's trust store, run.sh).
 */
public final class HttpHopsTest {
    private static int passed, failed;

    private static void check(boolean ok, String what) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) throws Exception {
        char[] pw = a[1].toCharArray();
        KeyStore k = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(a[0])) {
            k.load(in, pw);
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(k, pw);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        Http.sNet = new Context();           // the app context the Store hands over: the switch is read through it
        Settings.Global.VALUE = 0;           // switch off
        try {
            hops(ctx);
            noContext(ctx);
            loop(ctx);
            scheme(ctx);
            closing(ctx);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failed++;
        }
        System.out.println("http hops passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    private static HttpsServer tls(SSLContext ctx, HttpHandler h) throws IOException {
        HttpsServer s = HttpsServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        s.setHttpsConfigurator(new HttpsConfigurator(ctx));
        s.createContext("/", ex -> {
            try {
                h.handle(ex);
            } finally {
                ex.close();
            }
        });
        s.setExecutor(Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "fake-github");
            t.setDaemon(true);
            return t;
        }));
        s.start();
        return s;
    }

    private static String at(HttpsServer s, String path) {
        return "https://127.0.0.1:" + s.getAddress().getPort() + path;
    }

    private static void redirect(HttpExchange ex, String to) throws IOException {
        ex.getResponseHeaders().add("Location", to);
        ex.sendResponseHeaders(302, -1);
    }

    private static void ok(HttpExchange ex, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
    }

    private static String fetch(String url) {
        try {
            return new String(Http.fetch(url, 1000), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "IOException: " + e.getMessage();
        }
    }

    /** a redirect to another address: followed while the switch is off, never connected once the switch went on */
    private static void hops(SSLContext ctx) throws Exception {
        AtomicInteger first = new AtomicInteger(), second = new AtomicInteger();
        AtomicBoolean flip = new AtomicBoolean();
        HttpsServer b = tls(ctx, ex -> {
            second.incrementAndGet();
            ok(ex, "asset");
        });
        HttpsServer a = tls(ctx, ex -> {
            first.incrementAndGet();
            if (flip.get()) Settings.Global.VALUE = 1;       // the switch goes on while the first answer is on its way
            redirect(ex, at(b, "/asset/1"));
        });
        try {
            String got = fetch(at(a, "/download/x"));
            check("asset".equals(got) && first.get() == 1 && second.get() == 1, "hops: control, the redirect is followed: " + got + " " + first + "/" + second);
            first.set(0);
            second.set(0);
            flip.set(true);
            got = fetch(at(a, "/download/x"));
            check(got.startsWith("IOException") && first.get() == 1 && second.get() == 0,
                    "hops: the switch went on during the first answer, the next hop got " + second + " requests: " + got);
            Settings.Global.VALUE = 0;
            flip.set(false);
            // the switch on: a Lumen address is not even opened
            Settings.Global.VALUE = 1;
            try {
                Http.open("https://github.com/Project-Lumen-OS/lumen-os/releases/download/x/y.json");
                check(false, "hops: the switch is on, a Lumen address was opened");
            } catch (IOException e) {
                check(e.getMessage().startsWith("no contact"), "hops: the switch on refuses a Lumen address: " + e.getMessage());
            }
            Settings.Global.VALUE = 0;
            // a manifest read the same way
            first.set(0);
            second.set(0);
            flip.set(true);
            try {
                Http.fetchFresh(at(a, "/download/y.json"), 1000);
                check(false, "hops: fetchFresh went on to the next hop");
            } catch (IOException e) {
                check(first.get() == 1 && second.get() == 0, "hops: fetchFresh, the next hop got " + second + " requests");
            }
        } finally {
            Settings.Global.VALUE = 0;
            a.stop(0);
            b.stop(0);
        }
    }

    /**
     * the context of the switch was never handed over (the Store sets it): the switch cannot be read, which counts as
     * on (fail closed): no connection is made, by any entry (fetch, fetchFresh, post, the opener of the downloads)
     */
    private static void noContext(SSLContext ctx) throws Exception {
        AtomicInteger first = new AtomicInteger();
        HttpsServer a = tls(ctx, ex -> {
            first.incrementAndGet();
            ok(ex, "asset");
        });
        Context kept = Http.sNet;
        Http.sNet = null;
        try {
            String got = fetch(at(a, "/download/x"));
            check(got.startsWith("IOException") && first.get() == 0, "no context: fetch sent nothing: " + first + " " + got);
            try {
                Http.fetchFresh(at(a, "/download/y.json"), 1000);
                check(false, "no context: fetchFresh went out");
            } catch (IOException e) {
                check(first.get() == 0, "no context: fetchFresh sent nothing: " + first);
            }
            try {
                Http.post(at(a, "/ping"), new byte[] {'{', '}'}, 1000);
                check(false, "no context: post went out");
            } catch (IOException e) {
                check(first.get() == 0, "no context: post sent nothing: " + first);
            }
            check(!Http.OPENER.allowed(new URL(at(a, "/x"))), "no context: the opener of the downloads allows no address");
            Http.sNet = kept;
            got = fetch(at(a, "/download/x"));
            check("asset".equals(got) && first.get() == 1, "no context: control, with the context the request goes: " + got);
        } finally {
            Http.sNet = kept;
            a.stop(0);
        }
    }

    /** a loop of redirects ends after the hop limit, not after the JDK's twenty */
    private static void loop(SSLContext ctx) throws Exception {
        AtomicInteger hits = new AtomicInteger();
        HttpsServer a = tls(ctx, ex -> {
            hits.incrementAndGet();
            redirect(ex, "https://127.0.0.1:" + ex.getLocalAddress().getPort() + "/again");
        });
        try {
            String got = fetch(at(a, "/start"));
            check(got.contains("too many redirects") && hits.get() <= 6, "loop: stops at the hop limit: " + hits + " requests, " + got);
        } finally {
            a.stop(0);
        }
    }

    /** a redirect off https is refused before it is connected */
    private static void scheme(SSLContext ctx) throws Exception {
        AtomicInteger plain = new AtomicInteger();
        HttpServer p = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        p.createContext("/", ex -> {
            plain.incrementAndGet();
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        p.start();
        HttpsServer a = tls(ctx, ex -> redirect(ex, "http://127.0.0.1:" + p.getAddress().getPort() + "/x"));
        try {
            String got = fetch(at(a, "/start"));
            check(got.startsWith("IOException") && plain.get() == 0, "scheme: a redirect to http is not connected: " + plain + " " + got);
        } finally {
            a.stop(0);
            p.stop(0);
        }
    }

    /** a GET whose connection ends before an answer is sent once: no hidden resend (control: the plain JDK connection resends) */
    private static void closing(SSLContext ctx) throws Exception {
        try (SSLServerSocket ss = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            AtomicInteger accepted = new AtomicInteger();
            Thread t = new Thread(() -> {
                try {
                    while (true) {
                        SSLSocket c = (SSLSocket) ss.accept();
                        accepted.incrementAndGet();
                        try {
                            InputStream in = c.getInputStream();
                            StringBuilder sb = new StringBuilder();
                            for (int b; (b = in.read()) >= 0; ) {
                                sb.append((char) b);
                                if (sb.toString().endsWith("\r\n\r\n")) break;
                            }
                        } catch (IOException ignored) {
                        }
                        c.close();
                    }
                } catch (IOException ignored) {
                }
            }, "closing-receiver");
            t.setDaemon(true);
            t.start();
            String u = "https://127.0.0.1:" + ss.getLocalPort() + "/x";
            HttpsURLConnection plain = (HttpsURLConnection) new URL(u).openConnection();
            try {
                plain.getResponseCode();
            } catch (IOException expected) {
            }
            check(accepted.get() == 2, "closing: control, the plain JDK connection is resent behind the caller's back: " + accepted);
            accepted.set(0);
            String got = fetch(u);
            check(got.startsWith("IOException") && accepted.get() == 1, "closing: Http.fetch sends the request once: " + accepted + " " + got);
            accepted.set(0);
            try {
                Http.fetchFresh(u, 10);
            } catch (IOException expected) {
            }
            check(accepted.get() == 1, "closing: Http.fetchFresh sends the request once: " + accepted);
        }
    }
}
