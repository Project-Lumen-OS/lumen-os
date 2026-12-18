// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.lumen.download.ParallelDownload;
import org.lumen.download.RedirectMock;

import static org.lumen.dsuinstall.DsuTests.check;
import static org.lumen.dsuinstall.DsuTests.dir;
import static org.lumen.dsuinstall.DsuTests.eq;
import static org.lumen.dsuinstall.DsuTests.t;

/**
 * The Google services download (Fetch over the shared apps/core/lumen-download) against a local server that acts as
 * GitHub releases on a bad line: a stable URL that redirects to a CDN link, Range with ETag, a speed limit per
 * connection (the per-connection shaping seen from Russia), one connection that goes silent after 16 KB (a frozen
 * flow), the whole path frozen for a while (rounds that bring nothing), a first answer that never comes, 404 and 503,
 * a redirect off the allowed hosts. Every case has a time limit, so a hang is a red case, never a stuck suite.
 * No case judges the wall clock: what a case proves is made by the server's own events (four ranges open at once
 * before any byte, a stop after so many bytes until the next round or the next try, a cancel on the first answer),
 * so a busy host (CI under IO load: fsync of the .part and its state file takes seconds) only makes a case slower.
 * Run from GoogleTests (the name of every case holds "google download", -Donly=google).
 */
final class FetchTests {
    private FetchTests() {}

    /** GitHub releases in small: /stable/NAME redirects to /cdn/NAME (or to cdnHost), Range answers with Content-Range. */
    static final class Hub {
        final HttpServer http;
        final ExecutorService pool = Executors.newCachedThreadPool(r -> {
            Thread th = new Thread(r, "fetch-hub");
            th.setDaemon(true);
            return th;
        });
        final byte[] data;
        volatile boolean ranges = true, closing;
        /** 404 or 503 on the stable URL (0 = the redirect) */
        volatile int stableCode;
        /** the host the redirect names ("127.0.0.1" = this server) */
        volatile String cdnHost = "127.0.0.1";
        volatile long perConnBps;
        /** the n-th range answer sends 16 KB, then nothing more (a flow frozen on the way); frozenFrom/To: its range */
        volatile int freezeNth;
        volatile long frozenFrom = -1, frozenTo = -1;
        /** the first n probes (Range bytes=0-0) never get an answer */
        final AtomicInteger silentProbes = new AtomicInteger();
        /** each time freezeEvery more bytes went out, the whole path stops until the client starts its next round (a
         *  new request on the stable URL); a range answer of an earlier round sends nothing more after that. Bytes are
         *  counted before they go out, and the count and the freeze at a mark are one step under the hub's lock (see
         *  pass): exactly one chunk reaches each mark and it is the last one out before the freeze, however many
         *  connections send at once, so a file meets every mark below its size and each mark is one freeze */
        volatile long freezeEvery, nextFreeze = Long.MAX_VALUE;
        volatile boolean frozen;
        final AtomicInteger freezes = new AtomicInteger();
        /** no range answer sends a byte until this many range requests are open at once (0 = no gate), once */
        volatile int gate;
        private int atGate;
        volatile boolean gateOpen;
        /** no byte at or past this offset of the file goes out until it is raised (a try that cannot finish): holdFrom */
        volatile long tailFrom = Long.MAX_VALUE;
        /** runs on every request to the stable URL, after it is counted */
        volatile Runnable onStable;
        final AtomicInteger stableHits = new AtomicInteger(), rangeHits = new AtomicInteger(), active = new AtomicInteger(),
                maxActive = new AtomicInteger();
        final AtomicLong served = new AtomicLong(), bodyBytes = new AtomicLong();
        /** where each range request (not the probe) starts, and the requests that met at the gate */
        final List<Long> starts = Collections.synchronizedList(new ArrayList<>()), gated = Collections.synchronizedList(new ArrayList<>());

        Hub(byte[] data) throws IOException {
            this.data = data;
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 64);
            http.setExecutor(pool);
            http.createContext("/stable/", this::stable);
            http.createContext("/cdn/", this::cdn);
            http.start();
        }

        String url() { return "http://127.0.0.1:" + http.getAddress().getPort() + "/stable/g.zip"; }

        void freezeEvery(long bytes) {
            freezeEvery = bytes;
            nextFreeze = bytes;
        }

        void holdFrom(long offset) {
            synchronized (this) {
                tailFrom = offset;
                notifyAll();
            }
        }

        void stop() {
            synchronized (this) {
                closing = true;
                notifyAll();
            }
            http.stop(0);
            pool.shutdownNow();
        }

        private void stable(HttpExchange x) throws IOException {
            synchronized (this) {
                stableHits.incrementAndGet();
                frozen = false;             // the client starts a new round: the path is open again
                notifyAll();
            }
            Runnable r = onStable;
            if (r != null) r.run();
            if (stableCode != 0) {
                x.sendResponseHeaders(stableCode, -1);
            } else {
                x.getResponseHeaders().add("Location", "http://" + cdnHost + ":" + http.getAddress().getPort() + "/cdn/g.zip");
                x.sendResponseHeaders(302, -1);
            }
            x.close();
        }

        /** waits until the server stops (an answer that never comes, a flow that never goes on) */
        private synchronized void hold() {
            try {
                while (!closing) wait();
            } catch (InterruptedException e) {
                // the server stops
            }
        }

        /** waits while the path is frozen; false when the server stops meanwhile or the client gave round up */
        private synchronized boolean thawed(int round) {
            try {
                while (!closing && frozen) wait();
            } catch (InterruptedException e) {
                return false;
            }
            return !closing && !stale(round);
        }

        /**
         * Lets the next n bytes of an answer of round go out, the last of them before offset end of the file: waits
         * while the path is frozen or those bytes are held back (tailFrom); false when the server stops meanwhile or
         * the client gave round up. Counting the bytes and freezing at the next mark are one step under the hub's
         * lock, so two connections that pass a mark at once never both move it on (that lost a freeze, and with it a
         * round, under a busy scheduler), and no byte goes out between the freeze and the next round.
         */
        private synchronized boolean pass(int round, int n, long end) {
            try {
                while (!closing && (frozen || end > tailFrom)) wait();
            } catch (InterruptedException e) {
                return false;
            }
            if (closing || stale(round)) return false;
            if (served.addAndGet(n) >= nextFreeze) {
                nextFreeze += freezeEvery;
                frozen = true;
                freezes.incrementAndGet();
            }
            return true;
        }

        /** a range request waits here until gate of them are open together; false when the server stops meanwhile */
        private boolean waitGate(long a) {
            synchronized (this) {
                if (gate == 0 || gateOpen) return true;
                gated.add(a);
                if (++atGate >= gate) {
                    gateOpen = true;
                    notifyAll();
                }
                while (!gateOpen && !closing) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        return false;
                    }
                }
                return !closing;
            }
        }

        /** an answer of an earlier round while the path freezes per round: its client gave that round up */
        private boolean stale(int round) { return freezeEvery > 0 && round != stableHits.get(); }

        private void cdn(HttpExchange x) throws IOException {
            int round = stableHits.get();
            String range = x.getRequestHeaders().getFirst("Range");
            boolean probe = "bytes=0-0".equals(range);
            if (probe && silentProbes.getAndDecrement() > 0) {
                hold();
                x.close();
                return;
            }
            if (!thawed(round)) { x.close(); return; }
            long a = 0, b = data.length - 1;
            boolean partial = range != null && ranges;
            int nth = 0;
            if (partial) {
                String[] r = range.substring("bytes=".length()).split("-", -1);
                a = Long.parseLong(r[0]);
                if (!r[1].isEmpty()) b = Math.min(b, Long.parseLong(r[1]));
                x.getResponseHeaders().add("Content-Range", "bytes " + a + "-" + b + "/" + data.length);
                if (!probe) {
                    nth = rangeHits.incrementAndGet();
                    starts.add(a);
                    if (nth == freezeNth) {
                        frozenFrom = a;
                        frozenTo = b + 1;
                    }
                }
            }
            x.getResponseHeaders().add("ETag", "\"g1\"");
            x.getResponseHeaders().add("Accept-Ranges", "bytes");
            long len = b - a + 1;
            maxActive.accumulateAndGet(active.incrementAndGet(), Math::max);
            try (OutputStream o = x.getResponseBody()) {
                if (partial && !probe && !waitGate(a)) return;
                x.sendResponseHeaders(partial ? 206 : 200, len);
                long t0 = System.nanoTime(), sent = 0, bps = perConnBps;
                while (sent < len) {
                    int n = (int) Math.min(16384, len - sent);
                    if (!pass(round, n, a + sent + n)) break;
                    o.write(data, (int) (a + sent), n);
                    o.flush();
                    sent += n;
                    if (!probe) bodyBytes.addAndGet(n);
                    if (nth > 0 && nth == freezeNth) { hold(); break; }
                    if (bps > 0) {
                        long wait = t0 + sent * 1_000_000_000L / bps - System.nanoTime();
                        if (wait > 0) Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                    }
                }
            } catch (IOException | InterruptedException e) {
                // the client hung up (a dropped connection, a stop, a cancel)
            } finally {
                active.decrementAndGet();
                x.close();
            }
        }
    }

    static Google.Zip zipOf(byte[] data, String url) {
        Google.Zip z = new Google.Zip();
        z.name = "MindTheGapps-test-arm-ATV.zip";
        z.size = data.length;
        z.sha256 = Bin.hex(Bin.sha256(data));
        z.url = url;
        return z;
    }

    static byte[] random(int n, long seed) {
        byte[] b = new byte[n];
        new Random(seed).nextBytes(b);
        return b;
    }

    /** short limits for the tests: ranges of 64 KB, a round without data for 500 ms fails, 1 s silent connection */
    static Fetch.Net net(int rounds, long pauseMs) {
        return new Fetch.Net(new ParallelDownload.Tuning(4, 8, 64 << 10, 300, 200, 500), 1000, 1000, rounds, pauseMs);
    }

    /**
     * net() for a case whose claim is not about a silent path (a checked file, a cancel, a refusal, HTTP codes): a round
     * fails only after 60 s without data, so the host's own stalls cannot decide the verdict (CI land run 48028479905:
     * on a loaded host a round of the 600 KB "other bytes" case got no data for 500 ms twice and ended as net, not bad;
     * the case's own limit still bounds a hang)
     */
    static Fetch.Net quiet(int rounds, long pauseMs) {
        return new Fetch.Net(new ParallelDownload.Tuning(4, 8, 64 << 10, 300, 200, 60000), 1000, 1000, rounds, pauseMs);
    }

    /** A cancel flag the case and the time limit share. */
    static final class Watch implements Fetch.Progress {
        volatile boolean cancel;
        volatile long done;
        final long cancelAt;

        Watch(long cancelAt) { this.cancelAt = cancelAt; }

        @Override public void at(long d, long total) { done = d; }

        @Override public boolean cancelled() { return cancel || done >= cancelAt; }
    }

    /** Fetch.get with a time limit: past it the case is red (a hang), and the download is cancelled. */
    static String get(Google.Zip z, File d, Watch w, Fetch.Net net, long limitMs) throws Exception {
        FutureTask<String> task = new FutureTask<>(() -> Fetch.get(z, d, w, net));
        Thread th = new Thread(task, "fetch-test");
        th.setDaemon(true);
        th.start();
        try {
            return task.get(limitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            w.cancel = true;
            throw new AssertionError("no result within " + limitMs + " ms (a hang)");
        }
    }

    static File file(File d, Google.Zip z) { return new File(d, "google/" + z.name); }

    /** the missing ranges the state file of the download names (pos end per line after 4 header lines) */
    static List<long[]> missing(File f) throws IOException {
        List<String> l = Files.readAllLines(ParallelDownload.state(f).toPath());
        List<long[]> r = new ArrayList<>();
        for (String s : l.subList(4, l.size())) {
            String[] a = s.trim().split(" ");
            r.add(new long[] {Long.parseLong(a[0]), Long.parseLong(a[1])});
        }
        return r;
    }

    /** every range request since starts.clear() began inside a missing range: no byte already kept is asked again */
    static void onlyMissing(Hub h, List<long[]> miss) {
        check(!h.starts.isEmpty(), "no range was asked");
        for (long a : new ArrayList<>(h.starts)) {
            boolean in = false;
            for (long[] m : miss) in |= a >= m[0] && a < m[1];
            check(in, "range from " + a + " asks bytes already kept");
        }
    }

    static void all() throws Exception {
        System.setProperty("lumen.test.http", "1");
        Fetch.log = s -> { };
        final byte[] small = random(600 << 10, 1);
        t("google download: the projector's settings: 4 to 8 range connections, a silent connection dropped, rounds again", () -> {
            check(Fetch.Net.DEFAULT.connectMs > 0 && Fetch.Net.DEFAULT.connectMs <= 20000, "connect limit " + Fetch.Net.DEFAULT.connectMs);
            check(Fetch.Net.DEFAULT.readMs > 0 && Fetch.Net.DEFAULT.readMs <= 20000, "read limit " + Fetch.Net.DEFAULT.readMs);
            check(Fetch.Net.DEFAULT.rounds >= 3, "rounds " + Fetch.Net.DEFAULT.rounds);
            check(Fetch.Net.DEFAULT.pauseMs > 0 && Fetch.Net.DEFAULT.pauseMs << 4 <= 60000, "pause " + Fetch.Net.DEFAULT.pauseMs);
        });
        t("google download: several connections at once (the projector's tuning): no byte before four ranges are open together", () -> {
            byte[] data = random(12 << 20, 2);
            Hub h = new Hub(data);
            h.gate = 4;                     // a download over fewer connections at once never gets a byte: a hang
            try {
                Google.Zip z = zipOf(data, h.url());
                File d = dir("fetch_par");
                Fetch.Net n = new Fetch.Net(Fetch.Net.DEFAULT.tuning, Fetch.Net.DEFAULT.connectMs, Fetch.Net.DEFAULT.readMs, 2, 50);
                eq(get(z, d, new Watch(Long.MAX_VALUE), n, 60000), null, "result");
                List<Long> met = new ArrayList<>(h.gated);
                check(h.gateOpen && met.size() == 4 && new HashSet<>(met).size() == 4, "four ranges of their own at once: " + met);
                check(h.maxActive.get() >= 4, "connections at once: " + h.maxActive.get());
                check(Fetch.ready(z, new File(d.getPath())), "ready");
                check(Arrays.equals(Files.readAllBytes(file(d, z).toPath()), data), "content");
            } finally { h.stop(); }
        });
        t("google download: fresh, checked, ready; the root side accepts it; the second call asks nothing", () -> {
            byte[] z = GoogleTests.zip(GoogleTests.FILES, null);
            Hub h = new Hub(z);
            try {
                Google.Zip gz = Google.parseAllow(GoogleTests.allow(z, GoogleTests.FILES, h.url())).get(0);
                File d = dir("fetch1");
                check(!Fetch.ready(gz, d), "not ready before");
                eq(get(gz, d, new Watch(Long.MAX_VALUE), quiet(2, 50), 10000), null, "result");
                check(Fetch.ready(gz, d), "ready");
                eq(Google.checkZip(file(d, gz), gz), null, "root side accepts it");
                int hits = h.stableHits.get();
                eq(get(gz, d, new Watch(Long.MAX_VALUE), quiet(2, 50), 10000), null, "again");
                eq(h.stableHits.get(), hits, "no request the second time");
                check(!ParallelDownload.part(file(d, gz)).exists() && !ParallelDownload.state(file(d, gz)).exists(), "no part left");
            } finally { h.stop(); }
        });
        t("google download: no contact with Lumen servers: nothing asked of a Lumen address, another one goes on", () -> {
            byte[] data = random(256 << 10, 5);
            Hub h = new Hub(data);
            try {
                Fetch.noContact = () -> true;
                File d = dir("fetch_nocontact");
                Google.Zip lumen = zipOf(data, "https://github.com/Project-Lumen-OS/lumen-os/releases/download/t/g.zip");
                eq(get(lumen, d, new Watch(Long.MAX_VALUE), quiet(2, 50), 10000), Fetch.NET + ": " + Fetch.NO_CONTACT, "Lumen address cut");
                check(!Fetch.ready(lumen, d), "nothing kept");
                Google.Zip other = zipOf(data, h.url());
                eq(get(other, d, new Watch(Long.MAX_VALUE), quiet(2, 50), 10000), null, "another address goes on");
                Fetch.noContact = () -> false;
                check(!Fetch.cut(lumen.url) && !Fetch.cut("https://lumen-os.net/x"), "switch off: nothing cut");
                Fetch.noContact = () -> true;
                check(Fetch.cut("https://lumen-os.net/x") && Fetch.cut("https://stats.lumen-os.net/v1") && !Fetch.cut(h.url()), "what is cut");
            } finally { Fetch.noContact = () -> false; h.stop(); }
        });
        t("google download: no contact with Lumen servers: a redirect from an allowed address to a Lumen server is never connected", () -> {
            byte[] data = random(256 << 10, 5);
            // http: the JDK itself follows it (it never goes from http to https), so the old download was red here, but
            // the scheme refuses it too; https: only the switch refuses it, at every hop
            for (String to : new String[] {"http://stats.lumen-os.net/lumen/v1/g.zip", "https://stats.lumen-os.net/lumen/v1/g.zip"}) {
                try (RedirectMock m = new RedirectMock()) {
                    // the switch is on from the start: the first address (loopback, no Lumen server) goes out, its redirect must not
                    Fetch.noContact = () -> true;
                    m.location = to;
                    File d = dir("fetch_redirect_cut");
                    Google.Zip z = zipOf(data, m.url("/r"));
                    String r = get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 50), 10000);
                    check(r != null && r.startsWith(Fetch.NET + ": redirected off https"), "refused at the hop, no retry rounds: " + r);
                    eq(m.proxied(), 0, "connections to the Lumen host " + to);
                    eq(m.hits(), 1, "requests to the first host " + to);
                    check(!Fetch.ready(z, d), "nothing kept");
                    // the switch goes on while the first answer is on its way
                    Fetch.noContact = () -> false;
                    m.reset();
                    m.location = to;
                    m.beforeAnswer = () -> Fetch.noContact = () -> true;
                    r = get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 50), 10000);
                    check(r != null && r.startsWith(Fetch.NET), "refused after the switch went on: " + r);
                    eq(m.proxied(), 0, "connections to the Lumen host " + to + ", the switch went on during the first answer");
                } finally { Fetch.noContact = () -> false; }
            }
        });
        t("google download: a cancel keeps every range, the next try fetches only the missing bytes", () -> {
            byte[] data = random(3 << 20, 3);
            Hub h = new Hub(data);
            h.perConnBps = 512 << 10;       // every range partly in when the cancel comes
            h.holdFrom(data.length - (64 << 10));
            try {
                Google.Zip z = zipOf(data, h.url());
                File d = dir("fetch_resume");
                // the last 64 KB never come and no limit ends the round or a connection: only the cancel at 1 MB ends it;
                // no save on the way either, so what is kept is what the cancel itself saved
                Fetch.Net held = new Fetch.Net(new ParallelDownload.Tuning(4, 8, 64 << 10, 300, 120000, 120000), 1000, 120000, 2, 50);
                eq(get(z, d, new Watch(1 << 20), held, 60000), Fetch.CANCELLED, "cancelled");
                long have = ParallelDownload.have(file(d, z), z.size);
                check(have >= 1 << 20 && have <= h.tailFrom, "kept " + have);
                check(!Fetch.ready(z, d), "not ready");
                List<long[]> miss = missing(file(d, z));
                h.perConnBps = 0;
                h.holdFrom(Long.MAX_VALUE);
                h.starts.clear();
                eq(get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 50), 15000), null, "finished");
                onlyMissing(h, miss);
                check(Arrays.equals(Files.readAllBytes(file(d, z).toPath()), data), "content");
            } finally { h.stop(); }
        });
        t("google download: the half .part of the older one-connection download goes on, only the rest is sent", () -> {
            Hub h = new Hub(small);
            try {
                Google.Zip z = zipOf(small, h.url());
                File d = dir("fetch_legacy");
                new File(d, "google").mkdirs();
                Files.write(ParallelDownload.part(file(d, z)).toPath(), Arrays.copyOf(small, small.length / 2));
                eq(get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 50), 10000), null, "result");
                check(Fetch.ready(z, d), "ready");
                onlyMissing(h, Collections.singletonList(new long[] {small.length / 2, small.length}));
                check(Arrays.equals(Files.readAllBytes(file(d, z).toPath()), small), "content");
            } finally { h.stop(); }
        });
        t("google download: one connection goes silent after 16 KB (a frozen flow): its range goes on elsewhere", () -> {
            byte[] data = random(2 << 20, 4);
            Hub h = new Hub(data);
            h.perConnBps = 1 << 20;
            h.freezeNth = 2;
            try {
                Google.Zip z = zipOf(data, h.url());
                File d = dir("fetch_frozen");
                eq(get(z, d, new Watch(Long.MAX_VALUE), net(2, 50), 15000), null, "result");
                check(Fetch.ready(z, d), "ready");
                // the frozen answer never sends more: the rest of its range came over another request, from inside it
                long from = h.frozenFrom, to = h.frozenTo;
                boolean elsewhere = false;
                for (long a : new ArrayList<>(h.starts)) elsewhere |= a > from && a < to;
                check(from >= 0 && elsewhere, "the frozen range " + from + "-" + to + " asked again from inside: " + h.starts);
            } finally { h.stop(); }
        });
        t("google download: the first answer never comes: the connection is dropped and the round starts again", () -> {
            Hub h = new Hub(small);
            h.silentProbes.set(1);
            try {
                Google.Zip z = zipOf(small, h.url());
                File d = dir("fetch_silent");
                eq(get(z, d, new Watch(Long.MAX_VALUE), net(3, 50), 10000), null, "result");
                check(h.stableHits.get() >= 2, "rounds " + h.stableHits.get());
                check(Fetch.ready(z, d), "ready");
            } finally { h.stop(); }
        });
        t("google download: the whole path freezes again and again: every round that brought bytes counts as progress", () -> {
            byte[] data = random(3 << 20, 5);
            Hub h = new Hub(data);
            h.perConnBps = 1 << 20;
            // marks at 700 KB, 1.4, 2.1 and 2.8 MB of the 3 MB: the chunk that reaches one is the last out before the path
            // freezes until the client gives the round up and starts the next, so 4 freezes at least, the last one with
            // more than 256 KB still to come: 5 rounds or more, 4 failed ones, more than the 3 rounds in a row the net
            // allows without a new byte. No save on the way: a round's bytes count once the given-up round saved them.
            h.freezeEvery(700 << 10);
            try {
                Google.Zip z = zipOf(data, h.url());
                File d = dir("fetch_freeze");
                Fetch.Net n = new Fetch.Net(new ParallelDownload.Tuning(4, 8, 64 << 10, 300, 120000, 500), 1000, 1000, 3, 50);
                eq(get(z, d, new Watch(Long.MAX_VALUE), n, 60000), null, "result");
                check(h.freezes.get() >= 4 && h.stableHits.get() >= 5, "rounds " + h.stableHits.get() + " for " + h.freezes.get() + " freezes");
                check(Arrays.equals(Files.readAllBytes(file(d, z).toPath()), data), "content");
            } finally { h.stop(); }
        });
        t("google download: 503 tries every round, then net; 404 at once; a cancel in the pause ends it", () -> {
            Hub h = new Hub(small);
            h.stableCode = 503;
            try {
                Google.Zip z = zipOf(small, h.url());
                File d = dir("fetch_503");
                check(get(z, d, new Watch(Long.MAX_VALUE), quiet(3, 20), 10000).startsWith(Fetch.NET), "503 is net");
                eq(h.stableHits.get(), 3, "one probe per round");
                h.stableHits.set(0);
                h.stableCode = 404;
                check(get(z, d, new Watch(Long.MAX_VALUE), quiet(3, 20), 10000).startsWith(Fetch.NET + ": HTTP 404"), "404 is net");
                eq(h.stableHits.get(), 1, "404: no second try");
                h.stableCode = 503;
                Watch w = new Watch(Long.MAX_VALUE);
                h.stableHits.set(0);
                h.onStable = () -> w.cancel = true;     // the cancel comes with the first answer: the try is in its pause
                // the pause is 2 minutes: a cancel that did not end it is a hang of the case
                eq(get(z, d, w, quiet(5, 60000), 10000), Fetch.CANCELLED, "cancelled in the pause");
                eq(h.stableHits.get(), 1, "no try after the cancel");
                check(!Fetch.ready(z, d), "not ready");
            } finally { h.stop(); }
        });
        t("google download refused: other bytes (deleted), a file of another size (nothing kept), a redirect off the hosts", () -> {
            byte[] other = small.clone();
            other[other.length / 3] ^= 1;
            for (boolean ranges : new boolean[] {true, false}) {
                Hub h = new Hub(other);
                h.ranges = ranges;
                try {
                    Google.Zip z = zipOf(small, h.url());
                    File d = dir("fetch_other");
                    eq(get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 20), 10000), Fetch.BAD, "other bytes, ranges " + ranges);
                    check(!Fetch.ready(z, d) && new File(d, "google").list().length == 0, "deleted, ranges " + ranges);
                } finally { h.stop(); }
            }
            Hub h = new Hub(Arrays.copyOf(small, small.length + 10));
            try {
                Google.Zip z = zipOf(small, h.url());
                File d = dir("fetch_longer");
                eq(get(z, d, new Watch(Long.MAX_VALUE), quiet(3, 20), 10000), Fetch.BAD, "longer file");
                eq(h.stableHits.get(), 1, "refused at once");
                check(new File(d, "google").list().length == 0, "nothing kept");
            } finally { h.stop(); }
            h = new Hub(small);
            h.cdnHost = "localhost";
            try {
                Google.Zip z = zipOf(small, h.url());
                File d = dir("fetch_offhost");
                check(String.valueOf(get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 20), 10000)).startsWith(Fetch.NET + ": redirected off https"), "redirect off the hosts");
                check(!Fetch.ready(z, d) && h.bodyBytes.get() == 0, "nothing taken");
            } finally { h.stop(); }
        });
        t("google download: a cancel before the first byte keeps nothing ready", () -> {
            Hub h = new Hub(small);
            h.perConnBps = 64 << 10;
            try {
                Google.Zip z = zipOf(small, h.url());
                File d = dir("fetch_cancel");
                Watch w = new Watch(Long.MAX_VALUE);
                w.cancel = true;
                eq(get(z, d, w, quiet(2, 20), 10000), Fetch.CANCELLED, "cancelled");
                check(!Fetch.ready(z, d), "not ready");
            } finally { h.stop(); }
        });
        t("google download refused: only https (plain http only to 127.0.0.1 in the tests)", () -> {
            File d = dir("fetch5");
            check(Fetch.get(zipOf(small, "http://example.org/g.zip"), d, null).startsWith(Fetch.NET), "http refused");
            check(Fetch.get(zipOf(small, "ftp://example.org/g.zip"), d, null) != null, "ftp refused");
            check(!new File(d, "google").exists() || new File(d, "google").list().length == 0, "nothing written");
        });
    }
}
