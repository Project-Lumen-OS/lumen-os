// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.download;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.download.ReleaseServer.FAST;
import static org.lumen.download.ReleaseServer.ONE;
import static org.lumen.download.ReleaseServer.dl;
import static org.lumen.download.ReleaseServer.opener;
import static org.lumen.download.ReleaseServer.random;
import static org.lumen.download.ReleaseServer.same;
import static org.lumen.download.ReleaseServer.sha;

import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The parallel download: its plan of ranges, its count of connections, its speed, and all of it against a server that behaves as the releases of GitHub do. */
@Timeout(240)
final class DownloadTest {
    @TempDir File dir;

    private static void ok(String what, boolean cond) {
        assertWithMessage(what).that(cond).isTrue();
    }

    private File fresh(String name) { return ReleaseServer.fresh(dir, name); }

    @Test void thePlanOfRanges() {
        Segments s = Segments.plan(10L << 20, 4, 2L << 20);
        List<long[]> m = s.missing();
        ok("plan: 4 ranges", m.size() == 4);
        long at = 0;
        for (long[] r : m) {
            ok("plan: no gap at " + at, r[0] == at);
            at = r[1];
        }
        ok("plan: covers the file", at == 10L << 20);
        ok("plan: small file one range", Segments.plan(3L << 20, 4, 2L << 20).missing().size() == 1);
        ok("plan: tiny file one range", Segments.plan(10, 4, 2L << 20).missing().size() == 1);

        Segments t = Segments.plan(100, 2, 10);
        Segments.Seg a = t.claim(), b = t.claim();
        ok("claim: front half", a.pos == 0 && a.end == 50);
        ok("claim: back half", b.pos == 50 && b.end == 100);
        t.commit(a, t.reserve(a, 10));
        Segments.Seg c = t.claim();
        ok("claim: splits the largest range in use", c != null && c.pos == 75 && c.end == 100 && b.end == 75);
        ok("reserve: stops at the cut", t.reserve(b, 30) == 25);
        t.commit(b, 25);
        ok("reserve: range done after the cut", t.reserve(b, 5) == 0);
        t.release(b);
        ok("done counts written bytes", t.done() == 35);
        List<long[]> left = t.missing();
        ok("missing after split", left.size() == 2 && left.get(0)[0] == 10 && left.get(0)[1] == 50
                && left.get(1)[0] == 75 && left.get(1)[1] == 100);
        Segments u = Segments.plan(15, 1, 10);
        u.claim();
        ok("claim: no split below twice the minimum", u.claim() == null && !u.hasWork());
        ok("of: rejects overlapping ranges", Segments.of(100, 1, Arrays.asList(new long[] {0, 50}, new long[] {40, 60})) == null);
        ok("of: rejects ranges past the end", Segments.of(100, 1, Collections.singletonList(new long[] {90, 101})) == null);
    }

    /** The last ranges, too small to halve: a connection at least twice as fast takes over a slow one's rest. */
    @Test void aSlowRestGoesToAFasterConnection() {
        Segments s = Segments.plan(300, 2, 100);
        Segments.Seg a = s.claim(0, 0), b = s.claim(0, 0);
        s.commit(a, s.reserve(a, 150));
        s.release(a);
        s.commit(b, s.reserve(b, 10));
        ok("tail: no takeover while the slow range is new", s.claim(1000, 150) == null);
        Segments.Seg c = s.claim(3000, 150);
        ok("tail: a faster connection takes the whole rest of a slow one", c != null && c.pos == 160 && c.end == 300
                && b.end == 160);
        ok("tail: the slow one ends at its last written byte", s.reserve(b, 5) == 0);
        s.release(b);
        ok("tail: the taken rest is not handed back at once", s.claim(3500, 1 << 20) == null && s.done() == 160);

        Segments e = Segments.plan(300, 2, 100);
        Segments.Seg x = e.claim(0, 0), y = e.claim(0, 0);
        e.commit(x, e.reserve(x, 150));
        e.release(x);
        e.commit(y, e.reserve(y, 60));          // 20 bytes/s, 4.5 s left
        ok("tail: no takeover by a connection less than twice as fast", e.claim(3000, 40) == null);
        ok("tail: no takeover by a connection of unknown speed", e.claim(3000, 0) == null);
        Segments.Seg z = e.claim(3000, 41);
        ok("tail: takeover by one twice as fast", z != null && z.pos == 210 && y.end == 210);

        Segments g = Segments.plan(300, 2, 100);
        Segments.Seg u = g.claim(0, 0), v = g.claim(0, 0);
        g.commit(u, g.reserve(u, 150));
        g.release(u);
        g.commit(v, g.reserve(v, 140));         // 10 bytes left, read in 0.2 s
        ok("tail: no takeover of a rest that ends soon", g.claim(3000, 1 << 20) == null);

        Segments h = Segments.plan(300, 2, 100);
        Segments.Seg m = h.claim(0, 0), n = h.claim(0, 0);
        h.commit(m, h.reserve(m, 150));
        h.release(m);
        h.reserve(n, 30);                       // a connection with nothing written, 30 bytes in flight
        Segments.Seg w = h.claim(5000, 1);
        ok("tail: a stalled connection keeps only the bytes in flight", w != null && w.pos == 180 && n.end == 180);
    }

    @Test void connectionsAreAddedWhileTheTotalGrows() {
        ConnectionScaler s = new ConnectionScaler(4, 8, 1.10);
        ok("scaler starts at 4", s.target() == 4);
        ok("scaler: the first window is a warm-up", s.onWindow(1.0, true) == 4);
        ok("scaler: a window without data decides nothing", s.onWindow(0, true) == 4);
        ok("scaler adds after the first measure", s.onWindow(4.0, true) == 5);
        ok("scaler: the window after an addition is a warm-up", s.onWindow(9.0, true) == 5);
        ok("scaler adds while the total grows", s.onWindow(4.8, true) == 6);
        s.onWindow(0, true);
        ok("scaler: a window with a failed connection decides nothing", s.onWindow(5.0, false) == 6);
        ok("scaler grows on after a failed window", s.onWindow(6.0, true) == 7);
        s.onWindow(0, true);
        ok("scaler stops when it no longer grows", s.onWindow(6.2, true) == 7);
        ok("scaler stays settled", s.onWindow(50.0, true) == 7);
        ConnectionScaler g = new ConnectionScaler(4, 8, 1.10);
        double v = 1;
        for (int i = 0; i < 20; i++) g.onWindow(v *= 2, true);
        ok("scaler caps at 8", g.target() == 8);
        ok("scaler start above max", new ConnectionScaler(9, 8, 1.1).target() == 8);
    }

    @Test void theSpeed() {
        Rate r = new Rate(10000);
        ok("rate: nothing at first", r.add(0, 0) == 0);
        ok("rate: nothing under a second", r.add(500, 500) == 0);
        ok("rate: bytes per second", r.add(1000, 1000) == 1000);
        r.add(20000, 1000);
        ok("rate: old samples drop out", r.add(21000, 3000) == 2000);
    }

    @Test void severalConnectionsAtOnce() throws Exception {
        byte[] d = random(8 << 20, 1);
        ReleaseServer s = new ReleaseServer(d);
        s.perConnBps = 2L << 20;
        // the ranges crawl from their middle until a fifth connection is open: the counts below are the server's own
        // events, not a race of the 300 ms windows against the throttle (CI under IO load, a busy Mac: once 4)
        s.trickleUntil = 5;
        File f = fresh("par.zip");
        long t0 = System.nanoTime();
        String tag = dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        double par = (System.nanoTime() - t0) / 1e9;
        ok("parallel: content", same(f, d));
        ok("parallel: etag", "\"v1\"".equals(tag));
        ok("parallel: no state left", !ParallelDownload.part(f).exists() && !ParallelDownload.state(f).exists());
        ok("parallel: at least 4 connections at once (" + s.maxActive.get() + ")", s.maxActive.get() >= 4);
        ok("parallel: adds connections while the total grows (" + s.maxActive.get() + ")", s.maxActive.get() >= 5);
        ok("parallel: served once (" + s.served.get() + ")", s.served.get() <= d.length + (1 << 20));
        ReleaseServer one = new ReleaseServer(d);
        one.perConnBps = 2L << 20;
        File g = fresh("one.zip");
        t0 = System.nanoTime();
        dl(ONE).run(one.url(), g, d.length, sha(d), (b, t, sp) -> true);
        double single = (System.nanoTime() - t0) / 1e9;
        ok("one connection: content", same(g, d));
        // printed, not judged: the wall time of a host under IO load says nothing about the connections (CI)
        System.out.printf("speed-up through a 2 MB/s per connection throttle: one %.1f s, parallel %.1f s, x%.1f%n",
                single, par, single / par);
        s.stop();
        one.stop();
    }

    @Test void aStoppedDownloadGoesOn() throws Exception {
        byte[] d = random(6 << 20, 2);
        ReleaseServer s = new ReleaseServer(d);
        s.perConnBps = 512 << 10;
        File f = fresh("res.zip");
        boolean stopped = false;
        // no answer can end until the stop: on a busy host the 500 ms progress tick once came after the last byte
        s.holdEnd = 64 << 10;
        try {
            dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> b < d.length * 4L / 10);
        } catch (ParallelDownload.Stopped e) {
            stopped = true;
        }
        s.quiet();
        long have = ParallelDownload.have(f, d.length);
        ok("resume: stopped", stopped);
        ok("resume: no final file yet", !f.exists() && ParallelDownload.part(f).isFile());
        ok("resume: progress saved (" + have + ")", have >= d.length * 3L / 10 && have < d.length);
        long before = s.served.get();
        dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);   // a new instance: as after a restart
        ok("resume: content", same(f, d));
        ok("resume: only the rest fetched (" + (s.served.get() - before) + ")",
                s.served.get() - before <= d.length - have + (512 << 10));
        File g = fresh("res2.zip");
        boolean stopped2 = false;
        s.holdEnd = 64 << 10;           // the first try stops half way, it never ends with the whole file (CI once did)
        try {
            dl(FAST).run(s.url(), g, d.length, "another package", (b, t, sp) -> b < d.length / 2);
        } catch (ParallelDownload.Stopped e) {
            stopped2 = true;
        }
        s.quiet();
        ok("resume: the try for another package stopped half way", stopped2 && !g.exists());
        long served = s.served.get();
        dl(FAST).run(s.url(), g, d.length, sha(d), (b, t, sp) -> true);
        ok("resume: the state of another package is not used", same(g, d) && s.served.get() - served >= d.length);
        s.stop();
    }

    @Test void anExpiredLinkIsAskedForAgain() throws Exception {
        byte[] d = random(4 << 20, 3);
        ReleaseServer s = new ReleaseServer(d);
        s.perConnBps = 1L << 20;
        s.expireAt = 512 << 10;         // the links expire while the first ranges run, then every range is cut
        s.cutAfter = 300 << 10;
        s.cuts.set(4);
        File f = fresh("exp.zip");
        dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        ok("403: content", same(f, d));
        ok("403: refused at least once (" + s.refused.get() + ")", s.refused.get() >= 1);
        ok("403: link resolved again (" + s.stableHits.get() + ")", s.stableHits.get() >= 2);
        s.stop();
    }

    @Test void aLinkThatExpiresBeforeTheFirstRange() throws Exception {
        byte[] d = random(2 << 20, 13);
        ReleaseServer s = new ReleaseServer(d);
        s.expireAt = 1;                 // the link expires right after the probe: every first range request gets 403
        File f = fresh("refused.zip");
        ParallelDownload.Tuning tight = new ParallelDownload.Tuning(4, 8, 64 << 10, 300, 200, 800);
        dl(tight).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        ok("403 at the start: renewed and on at once, no stall", same(f, d) && s.refused.get() >= 1);
        s.stop();
    }

    /**
     * The switch "no contact" goes on after the size probe resolved the CDN link and before the download: not one range
     * request may reach the CDN (an opener like the updater's, whose own open() does not read the switch).
     */
    @Test void noContactAfterTheProbe() throws Exception {
        byte[] d = random(2 << 20, 14);
        ReleaseServer s = new ReleaseServer(d);
        java.util.concurrent.atomic.AtomicBoolean off = new java.util.concurrent.atomic.AtomicBoolean();
        ParallelDownload.Opener plain = opener();
        ParallelDownload.Opener o = new ParallelDownload.Opener() {
            @Override public HttpURLConnection open(String url) throws IOException { return plain.open(url); }

            @Override public boolean allowed(URL u) { return !off.get() && plain.allowed(u); }
        };
        File f = fresh("switch.zip");
        try {
            new ParallelDownload(o, r -> new Thread(r, "dl-test"), FAST, m -> {
                if (m.startsWith("download: ranges")) off.set(true);     // logged after the probe, before the first range
            }).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
            ok("switch after the probe: refused", false);
        } catch (IOException e) {
            ok("switch after the probe: refused (" + e.getMessage() + ")", true);
        }
        ok("switch after the probe: range requests " + s.ranges.get(),
                s.ranges.get() == 0 && !f.exists());
        s.stop();
    }

    @Test void aServerWithoutRanges() throws Exception {
        byte[] d = random(3 << 20, 4);
        ReleaseServer s = new ReleaseServer(d);
        s.ignoreRange = true;
        File f = fresh("norange.zip");
        dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        ok("no Range: content", same(f, d));
        ok("no Range: no range request after the probe", s.rangeStarts.isEmpty());
        ok("no Range: probe, probe of the CDN link, one download (" + s.fullBodies.get() + ")", s.fullBodies.get() == 3);
        s.stop();
    }

    @Test void aRangeLostOnTheRedirect() throws Exception {
        byte[] d = random(2 << 20, 11);
        ReleaseServer s = new ReleaseServer(d);
        s.wholeFirst.set(1);
        File f = fresh("redirect.zip");
        dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        ok("Range lost on the redirect: content", same(f, d));
        ok("Range lost on the redirect: the CDN link asked directly, ranges used", !s.rangeStarts.isEmpty());
        s.stop();
    }

    /** answers 3xx to `to` (no Location when empty) or, with no `to`, 200; counts its requests and notes the Range */
    static final class Hop {
        final HttpServer http;
        final AtomicInteger hits = new AtomicInteger();
        volatile String to, range;
        volatile int code = 302;
        volatile Runnable before;

        Hop() throws IOException {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            http.createContext("/", ex -> {
                hits.incrementAndGet();
                range = ex.getRequestHeaders().getFirst("Range");
                ex.getRequestBody().readAllBytes();
                Runnable b = before;
                if (b != null) b.run();
                String t = to;
                if (t != null && ex.getRequestURI().getPath().equals("/f")) {
                    if (!t.isEmpty()) ex.getResponseHeaders().add("Location", t);
                    ex.sendResponseHeaders(code, -1);
                } else {
                    byte[] body = "hello".getBytes();
                    ex.sendResponseHeaders(200, body.length);
                    ex.getResponseBody().write(body);
                }
                ex.close();
            });
            http.start();
        }

        int port() { return http.getAddress().getPort(); }

        String url() { return "http://127.0.0.1:" + port() + "/f"; }

        void reset() { hits.set(0); range = null; before = null; to = null; code = 302; }
    }

    /** an opener that turned the automatic redirects off, as the installer's: only http://127.0.0.1, nothing while off */
    static ParallelDownload.Opener byHand(java.util.concurrent.atomic.AtomicBoolean off) {
        return new ParallelDownload.Opener() {
            @Override
            public HttpURLConnection open(String url) throws IOException {
                if (off.get()) throw new IOException("switch on");
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(2000);
                c.setReadTimeout(2000);
                c.setUseCaches(false);
                return c;
            }

            @Override
            public boolean allowed(URL u) { return !off.get() && "http".equals(u.getProtocol()) && "127.0.0.1".equals(u.getHost()); }
        };
    }

    @Test void everyRedirectIsJudged() throws Exception {
        Hop a = new Hop(), b = new Hop();
        java.util.concurrent.atomic.AtomicBoolean off = new java.util.concurrent.atomic.AtomicBoolean();
        ParallelDownload.Opener o = byHand(off);
        try {
            for (int code : new int[] { 301, 302, 303, 307, 308 }) {
                a.reset(); b.reset();
                a.code = code;
                a.to = b.url();
                java.util.Set<HttpURLConnection> track = java.util.concurrent.ConcurrentHashMap.newKeySet();
                HttpURLConnection c = ParallelDownload.request(o, a.url(), x -> x.setRequestProperty("Range", "bytes=0-0"), track);
                ok("by hand " + code + ": ends at the target", c.getResponseCode() == 200 && c.getURL().toString().equals(b.url())
                        && a.hits.get() == 1 && b.hits.get() == 1);
                ok("by hand " + code + ": the headers go on to the target", "bytes=0-0".equals(b.range));
                ok("by hand " + code + ": only the final connection is tracked", track.size() == 1 && track.contains(c));
                c.disconnect();
            }
            // the switch goes on while the first answer is on its way: the second server is never asked
            a.reset(); b.reset();
            a.to = b.url();
            a.before = () -> off.set(true);
            java.util.Set<HttpURLConnection> track = java.util.concurrent.ConcurrentHashMap.newKeySet();
            try {
                ParallelDownload.request(o, a.url(), x -> { }, track);
                ok("switch on before the redirect: refused", false);
            } catch (IOException e) {
                ok("switch on before the redirect: refused", true);
            }
            ok("switch on before the redirect: the second server got " + b.hits.get() + " requests", b.hits.get() == 0 && a.hits.get() == 1);
            ok("switch on before the redirect: no connection left tracked", track.isEmpty());
            off.set(false);
            // another host, another scheme: refused before any connection
            for (String to : new String[] { "http://localhost:" + b.port() + "/f", "file:///etc/hostname", "https://127.0.0.1:" + b.port() + "/f" }) {
                a.reset(); b.reset();
                a.to = to;
                try {
                    ParallelDownload.request(o, a.url(), x -> { }, null);
                    ok("redirect to " + to + ": refused", false);
                } catch (IOException e) {
                    ok("redirect to " + to + ": refused", true);
                }
                ok("redirect to " + to + ": the target got " + b.hits.get() + " requests", b.hits.get() == 0 && a.hits.get() == 1);
            }
            // a loop ends after MAX_HOPS redirects
            a.reset();
            a.to = a.url();
            try {
                ParallelDownload.request(o, a.url(), x -> { }, null);
                ok("loop: refused", false);
            } catch (IOException e) {
                ok("loop: refused (" + e.getMessage() + ")", String.valueOf(e.getMessage()).startsWith("too many redirects"));
            }
            ok("loop: " + a.hits.get() + " requests", a.hits.get() == ParallelDownload.MAX_HOPS + 1);
            // a relative address is read against the address that answered
            a.reset();
            a.to = "/g";
            HttpURLConnection rel = ParallelDownload.request(o, a.url(), x -> { }, null);
            ok("relative redirect: ends on the same server", rel.getResponseCode() == 200 && rel.getURL().getPath().equals("/g") && a.hits.get() == 2);
            rel.disconnect();
            // a redirect with no address is the answer itself; an opener that asks for automatic redirects gets none
            a.reset(); b.reset();
            a.to = "";
            HttpURLConnection c = ParallelDownload.request(o, a.url(), x -> { }, null);
            ok("no Location: the answer is returned", c.getResponseCode() == 302);
            c.disconnect();
            a.reset(); b.reset();
            a.to = b.url();
            c = ParallelDownload.request(opener(), a.url(), x -> { }, null);
            ok("an opener that asks for automatic redirects: followed by hand all the same",
                    c.getResponseCode() == 200 && a.hits.get() == 1 && b.hits.get() == 1);
            c.disconnect();
            // ... and the hop is judged: a host that opener refuses is never connected
            a.reset(); b.reset();
            a.to = "http://localhost:" + b.port() + "/f";
            try {
                ParallelDownload.request(opener(), a.url(), x -> { }, null);
                ok("an opener that asks for automatic redirects: a refused host is not followed", false);
            } catch (IOException e) {
                ok("an opener that asks for automatic redirects: a refused host is not followed", true);
            }
            ok("an opener that asks for automatic redirects: the refused host got " + b.hits.get() + " requests", b.hits.get() == 0);
        } finally {
            a.http.stop(0);
            b.http.stop(0);
        }
    }

    /** a header given as `first` goes to the first address only; the switch going on stops the hop (the shared test double) */
    @Test void aCredentialStaysAtTheFirstAddress() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean off = new java.util.concurrent.atomic.AtomicBoolean();
        ParallelDownload.Opener o = new ParallelDownload.Opener() {
            @Override public HttpURLConnection open(String url) throws IOException {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(2000);
                c.setReadTimeout(2000);
                return c;
            }

            @Override public boolean allowed(URL u) { return !(off.get() && u.getHost().endsWith("lumen-os.net")); }
        };
        try (RedirectMock m = new RedirectMock()) {
            m.location = m.url("/ok");
            HttpURLConnection c = ParallelDownload.request(o, m.url("/r"), x -> x.setRequestProperty("X-Plain", "1"),
                    x -> x.setRequestProperty("X-Key", "secret"), null);
            ok("first: the redirect is followed", c.getResponseCode() == 200 && m.hits() == 2);
            c.disconnect();
            java.util.List<String> got = m.requests();
            ok("first: the credential went to the first address", got.get(0).contains("X-Key: secret"));
            ok("first: the credential did not follow the redirect", !got.get(1).contains("X-Key"));
            ok("first: the plain header goes on", got.get(1).contains("X-Plain: 1"));
            // the switch goes on while the first answer is on its way: the next address is never connected
            m.reset();
            m.location = "http://stats.lumen-os.net/lumen/v1/x";
            m.beforeAnswer = () -> off.set(true);
            try {
                ParallelDownload.request(o, m.url("/r"), x -> { }, null);
                ok("gate: the hop to a Lumen server is refused", false);
            } catch (ParallelDownload.Refused e) {
                ok("gate: the hop to a Lumen server is refused", true);
            }
            ok("gate: connections to the second host: " + m.proxied(), m.proxied() == 0 && m.hits() == 1);
            off.set(false);
        }
    }

    @Test void aWeakEtag() throws Exception {
        byte[] d = random(2 << 20, 12);
        ReleaseServer s = new ReleaseServer(d);
        s.etag = "W/\"v1\"";
        File f = fresh("weak.zip");
        dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        ok("weak ETag: content", same(f, d));
        ok("weak ETag: no If-Range, ranges used (" + s.fullBodies.get() + " whole answers)",
                !s.rangeStarts.isEmpty() && s.fullBodies.get() == 0);
        s.stop();
    }

    @Test void cutConnectionsAreMadeAgain() throws Exception {
        byte[] d = random(4 << 20, 5);
        ReleaseServer s = new ReleaseServer(d);
        s.cutAfter = 100 << 10;
        s.cuts.set(6);
        File f = fresh("cut.zip");
        dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        ok("cut connections: content", same(f, d));
        s.stop();
    }

    @Test void aFileThatChangesOnTheServer() throws Exception {
        byte[] d = random(4 << 20, 6), d2 = random(4 << 20, 7);
        ReleaseServer s = new ReleaseServer(d);
        s.perConnBps = 1L << 20;
        s.swapData = d2;
        s.swapAt = d.length / 3;
        // the old file's answers end at the swap, so the client always asks again and meets the new ETag: before, that
        // waited for a fifth connection, which a busy host's late speed window did not open before the old file was in
        s.dropStale = true;
        File f = fresh("swap.zip");
        dl(FAST).run(s.url(), f, d.length, sha(d2), (b, t, sp) -> true);
        ok("changed during the download: the new file, whole", same(f, d2));
        ReleaseServer t = new ReleaseServer(d);
        File g = fresh("swap2.zip");
        t.holdEnd = 64 << 10;           // stopped at a third, never with the whole old file
        try {
            dl(FAST).run(t.url(), g, d.length, "k", (b, x, sp) -> b < d.length / 3);
        } catch (ParallelDownload.Stopped e) {
            // expected
        }
        t.quiet();
        ok("changed between runs: the first try stopped at a third", !g.exists() && ParallelDownload.part(g).isFile());
        t.data = d2;
        t.etag = "\"v2\"";
        dl(FAST).run(t.url(), g, d.length, "k", (b, x, sp) -> true);
        ok("changed between runs: the new file, whole", same(g, d2));
        s.stop();
        t.stop();
    }

    @Test void aFileOfAnOlderAppGoesOn() throws Exception {
        byte[] d = random(4 << 20, 8);
        ReleaseServer s = new ReleaseServer(d);
        File f = fresh("legacy.zip");
        Files.write(f.toPath(), Arrays.copyOf(d, 1 << 20));
        dl(FAST).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        ok("one-connection partial: content", same(f, d));
        long first = Long.MAX_VALUE;
        synchronized (s.rangeStarts) {
            for (long a : s.rangeStarts) first = Math.min(first, a);
        }
        ok("one-connection partial: continues after its bytes (" + first + ")", first >= 1 << 20);
        s.stop();
    }

    /**
     * One connection crawls (8 KB/s) while the others get 2 MB/s: the end of the file must not wait for it. Every range
     * is too small to halve (1 MB each, minSplit 1 MB), so only the takeover of its unread rest by a connection at least
     * twice as fast gets the file done before the crawl would. The server's own count proves it, not the wall clock (CI
     * under IO load took 10.4 s with the takeover working): the client hung up on the slow answer after a few KB. A slow
     * answer that reaches 256 KB (32 s of crawl) is closed by the server; the retry is fast, the case red.
     */
    @Test void theEndDoesNotWaitForACrawlingConnection() throws Exception {
        byte[] d = random(4 << 20, 10);
        ReleaseServer s = new ReleaseServer(d);
        s.perConnBps = 2L << 20;
        s.slowRange = 2;
        s.slowBps = 8 << 10;
        s.slowCap = 256 << 10;
        File f = fresh("tail.zip");
        ParallelDownload.Tuning whole = new ParallelDownload.Tuning(4, 8, 1 << 20, 300, 200, 5000);
        dl(whole).run(s.url(), f, d.length, sha(d), (b, t, sp) -> true);
        s.quiet();
        ok("slow connection: content", same(f, d));
        ok("slow connection: its rest moves to a fast one (the slow answer sent " + s.slowSent + " of " + s.slowLen
                + " bytes)", s.slowLen == 1 << 20 && s.slowSent >= 0 && s.slowSent < s.slowCap);
        s.stop();
    }

    /**
     * A name server or a server that says nothing, while the user stops: before the first byte, and with a connection that hangs beside others
     * that work. The run is over at once, and the thread that hangs changes no file when it comes back.
     */
    @Test void aStopWaitsForNobody() throws Exception {
        byte[] d = random(4 << 20, 16);
        for (int silentFrom : new int[] {0, 3}) {
            ReleaseServer s = new ReleaseServer(d);
            s.holdEnd = 64 << 10;
            CountDownLatch speaks = new CountDownLatch(1);
            AtomicInteger opened = new AtomicInteger(), hang = new AtomicInteger();
            ParallelDownload.Opener net = opener(), o = new ParallelDownload.Opener() {
                @Override public HttpURLConnection open(String url) throws IOException {
                    if (opened.getAndIncrement() >= silentFrom) {
                        hang.incrementAndGet();
                        try {
                            speaks.await();
                        } catch (InterruptedException e) {
                            throw new IOException(e);
                        }
                    }
                    return net.open(url);
                }

                @Override public boolean allowed(URL u) { return net.allowed(u); }
            };
            List<Thread> threads = Collections.synchronizedList(new java.util.ArrayList<>());
            File f = fresh("silent" + silentFrom + ".zip");
            ParallelDownload one = new ParallelDownload(o, r -> {
                Thread t = new Thread(r, "dl-test");
                threads.add(t);
                return t;
            }, FAST, m -> { });
            assertThrows(ParallelDownload.Stopped.class, () -> one.run(s.url(), f, d.length, sha(d), (b, t, sp) -> hang.get() == 0));
            ok("silent from " + silentFrom + ": it still hangs", speaks.getCount() == 1 && hang.get() > 0);
            ok("silent from " + silentFrom + ": what came is kept", ParallelDownload.state(f).isFile() == (silentFrom > 0));
            ParallelDownload.discard(f);
            speaks.countDown();
            s.quiet();
            for (Thread t : threads) t.join();
            ok("silent from " + silentFrom + ": nothing is written afterwards", !f.exists() && !ParallelDownload.part(f).exists() && !ParallelDownload.state(f).exists());
            s.stop();
        }
    }

    @Test void aFileThatIsGone() throws Exception {
        ReleaseServer s = new ReleaseServer(random(1 << 20, 9));
        s.gone = true;
        int code = 0;
        try {
            dl(FAST).run(s.url(), fresh("gone.zip"), 1 << 20, "k", (b, t, sp) -> true);
        } catch (HttpError e) {
            code = e.code;
        }
        ok("404: reported to the caller", code == 404);
        s.stop();
    }

}
