// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.dir;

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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;
import org.lumen.download.ParallelDownload;
import org.lumen.download.RedirectMock;

/**
 * The download of the Google services package from a server like GitHub on a bad line. No test judges the clock: the server's own events
 * prove what is asked (four ranges open at once before any byte, a stop after so many bytes), so a busy computer only makes it slower.
 */
@ExtendWith(FreshFolder.class)
final class FetchTest {
    private static final byte[] SMALL = random(600 << 10, 1);

    @BeforeAll
    static void anAddressOfThisComputerIsAllowed() {
        System.setProperty("lumen.test.http", "1");
        Fetch.log = s -> { };
    }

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
        /** the n-th range answer sends 16 KB, then nothing more (a flow frozen on the way), and so does every later answer from
         *  the same byte: a client that gave up before it had the 16 KB meets the same again. frozenFrom/To: its range;
         *  frozenRound: the round it belongs to */
        volatile int freezeNth, frozenRound;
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
            boolean partial = range != null && ranges, freezes = false;
            if (partial) {
                String[] r = range.substring("bytes=".length()).split("-", -1);
                a = Long.parseLong(r[0]);
                if (!r[1].isEmpty()) b = Math.min(b, Long.parseLong(r[1]));
                x.getResponseHeaders().add("Content-Range", "bytes " + a + "-" + b + "/" + data.length);
                if (!probe) {
                    int nth = rangeHits.incrementAndGet();
                    starts.add(a);
                    if (nth == freezeNth) {
                        frozenFrom = a;
                        frozenTo = b + 1;
                        frozenRound = round;
                    }
                    freezes = a == frozenFrom;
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
                    if (freezes) { hold(); break; }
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

    /** Past it a case is red as a hang. Longer than anything here takes on a busy computer. */
    private static final long HANG_MS = 100_000;
    /** A limit that no case waits for. */
    private static final int NEVER_MS = 120_000;

    /**
     * For the cases of a connection that goes silent: it is dropped after a second, the one limit that they wait for. A computer so busy
     * that a server which does answer needs longer than that only costs another try, and there are plenty of them.
     */
    static Fetch.Net silent() {
        return new Fetch.Net(new ParallelDownload.Tuning(4, 8, 64 << 10, 300, 200, NEVER_MS), NEVER_MS, 1000, 1000, 50);
    }

    /** For every other case (a checked file, a cancel, a refusal, HTTP codes): no limit ends a connection or a round, so a slow computer decides nothing. */
    static Fetch.Net quiet(int rounds, long pauseMs) {
        return new Fetch.Net(new ParallelDownload.Tuning(4, 8, 64 << 10, 300, 200, NEVER_MS), NEVER_MS, NEVER_MS, rounds, pauseMs);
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

    /** Fetch.get, cancelled when it hangs. */
    static String get(Google.Zip z, File d, Watch w, Fetch.Net net) throws Exception {
        FutureTask<String> task = new FutureTask<>(() -> Fetch.get(z, d, w, net));
        Thread th = new Thread(task, "fetch-test");
        th.setDaemon(true);
        th.start();
        try {
            return task.get(HANG_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            w.cancel = true;
            throw new AssertionError("no result within " + HANG_MS + " ms (a hang)");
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
        assertWithMessage("no range was asked").that(h.starts).isNotEmpty();
        for (long a : new ArrayList<>(h.starts)) {
            boolean in = false;
            for (long[] m : miss) in |= a >= m[0] && a < m[1];
            assertWithMessage("range from " + a + " asks bytes already kept").that(in).isTrue();
        }
    }

    /** google download: the projector's settings: 4 to 8 range connections, a silent connection dropped, rounds again */
    @Test
    void theLimitsOfTheProjector() throws Exception {
        assertWithMessage("connect limit " + Fetch.Net.DEFAULT.connectMs).that(Fetch.Net.DEFAULT.connectMs > 0 && Fetch.Net.DEFAULT.connectMs <= 20000).isTrue();
        assertWithMessage("read limit " + Fetch.Net.DEFAULT.readMs).that(Fetch.Net.DEFAULT.readMs > 0 && Fetch.Net.DEFAULT.readMs <= 20000).isTrue();
        assertWithMessage("rounds " + Fetch.Net.DEFAULT.rounds).that(Fetch.Net.DEFAULT.rounds >= 3).isTrue();
        assertWithMessage("pause " + Fetch.Net.DEFAULT.pauseMs).that(Fetch.Net.DEFAULT.pauseMs > 0 && Fetch.Net.DEFAULT.pauseMs << 4 <= 60000).isTrue();
    }

    /** google download: several connections at once (the projector's tuning): no byte before four ranges are open together */
    @Test
    void severalConnectionsAtOnce() throws Exception {
        byte[] data = random(12 << 20, 2);
        Hub h = new Hub(data);
        h.gate = 4;                     // a download over fewer connections at once never gets a byte: a hang
        try {
            Google.Zip z = zipOf(data, h.url());
            File d = dir();
            Fetch.Net n = new Fetch.Net(Fetch.Net.DEFAULT.tuning, Fetch.Net.DEFAULT.connectMs, Fetch.Net.DEFAULT.readMs, 2, 50);
            assertWithMessage("result").that(get(z, d, new Watch(Long.MAX_VALUE), n)).isNull();
            List<Long> met = new ArrayList<>(h.gated);
            assertWithMessage("four ranges of their own at once: " + met).that(h.gateOpen && met.size() == 4 && new HashSet<>(met).size() == 4).isTrue();
            assertWithMessage("connections at once: " + h.maxActive.get()).that(h.maxActive.get() >= 4).isTrue();
            assertWithMessage("ready").that(Fetch.ready(z, new File(d.getPath()))).isTrue();
            assertWithMessage("content").that(Arrays.equals(Files.readAllBytes(file(d, z).toPath()), data)).isTrue();
        } finally { h.stop(); }
    }

    /** google download: fresh, checked, ready; the root side accepts it; the second call asks nothing */
    @Test
    void aCheckedFileIsAskedForOnce() throws Exception {
        byte[] z = GoogleKit.zip(GoogleKit.FILES, null);
        Hub h = new Hub(z);
        try {
            Google.Zip gz = Google.parseAllow(GoogleKit.allow(z, GoogleKit.FILES, h.url())).get(0);
            File d = dir();
            assertWithMessage("not ready before").that(Fetch.ready(gz, d)).isFalse();
            assertWithMessage("result").that(get(gz, d, new Watch(Long.MAX_VALUE), quiet(2, 50))).isNull();
            assertWithMessage("ready").that(Fetch.ready(gz, d)).isTrue();
            assertWithMessage("root side accepts it").that(Google.checkZip(file(d, gz), gz)).isNull();
            int hits = h.stableHits.get();
            assertWithMessage("again").that(get(gz, d, new Watch(Long.MAX_VALUE), quiet(2, 50))).isNull();
            assertWithMessage("no request the second time").that(h.stableHits.get()).isEqualTo(hits);
            assertWithMessage("no part left").that(!ParallelDownload.part(file(d, gz)).exists() && !ParallelDownload.state(file(d, gz)).exists()).isTrue();
        } finally { h.stop(); }
    }

    /** google download: no contact with Lumen servers: nothing asked of a Lumen address, another one goes on */
    @Test
    void theSwitchForLumenServers() throws Exception {
        byte[] data = random(256 << 10, 5);
        Hub h = new Hub(data);
        try {
            Fetch.noContact = () -> true;
            File d = dir();
            Google.Zip lumen = zipOf(data, "https://github.com/Project-Lumen-OS/lumen-os/releases/download/t/g.zip");
            assertWithMessage("Lumen address cut").that(get(lumen, d, new Watch(Long.MAX_VALUE), quiet(2, 50))).isEqualTo(Fetch.NET + ": " + Fetch.NO_CONTACT);
            assertWithMessage("nothing kept").that(Fetch.ready(lumen, d)).isFalse();
            Google.Zip other = zipOf(data, h.url());
            assertWithMessage("another address goes on").that(get(other, d, new Watch(Long.MAX_VALUE), quiet(2, 50))).isNull();
            Fetch.noContact = () -> false;
            assertWithMessage("switch off: nothing cut").that(!Fetch.cut(lumen.url) && !Fetch.cut("https://lumen-os.net/x")).isTrue();
            Fetch.noContact = () -> true;
            assertWithMessage("what is cut").that(Fetch.cut("https://lumen-os.net/x") && Fetch.cut("https://stats.lumen-os.net/v1") && !Fetch.cut(h.url())).isTrue();
        } finally { Fetch.noContact = () -> false; h.stop(); }
    }

    /** google download: no contact with Lumen servers: a redirect from an allowed address to a Lumen server is never connected */
    @Test
    void aRedirectDoesNotGoAroundTheSwitch() throws Exception {
        byte[] data = random(256 << 10, 5);
        // http: the JDK itself follows it (it never goes from http to https), so the old download was red here, but
        // the scheme refuses it too; https: only the switch refuses it, at every hop
        for (String to : new String[] {"http://stats.lumen-os.net/lumen/v1/g.zip", "https://stats.lumen-os.net/lumen/v1/g.zip"}) {
            try (RedirectMock m = new RedirectMock()) {
                // the switch is on from the start: the first address (loopback, no Lumen server) goes out, its redirect must not
                Fetch.noContact = () -> true;
                m.location = to;
                File d = dir();
                Google.Zip z = zipOf(data, m.url("/r"));
                String r = get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 50));
                assertWithMessage("refused at the hop, no retry rounds: " + r).that(r != null && r.startsWith(Fetch.NET + ": redirected off https")).isTrue();
                assertWithMessage("connections to the Lumen host " + to).that(m.proxied()).isEqualTo(0);
                assertWithMessage("requests to the first host " + to).that(m.hits()).isEqualTo(1);
                assertWithMessage("nothing kept").that(Fetch.ready(z, d)).isFalse();
                // the switch goes on while the first answer is on its way
                Fetch.noContact = () -> false;
                m.reset();
                m.location = to;
                m.beforeAnswer = () -> Fetch.noContact = () -> true;
                r = get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 50));
                assertWithMessage("refused after the switch went on: " + r).that(r != null && r.startsWith(Fetch.NET)).isTrue();
                assertWithMessage("connections to the Lumen host " + to + ", the switch went on during the first answer").that(m.proxied()).isEqualTo(0);
            } finally { Fetch.noContact = () -> false; }
        }
    }

    /** google download: a cancel keeps every range, the next try fetches only the missing bytes */
    @Test
    void aStoppedDownloadGoesOn() throws Exception {
        byte[] data = random(3 << 20, 3);
        Hub h = new Hub(data);
        h.perConnBps = 512 << 10;       // every range partly in when the cancel comes
        h.holdFrom(data.length - (64 << 10));
        try {
            Google.Zip z = zipOf(data, h.url());
            File d = dir();
            // the last 64 KB never come and no limit ends the round or a connection: only the cancel at 1 MB ends it;
            // no save on the way either, so what is kept is what the cancel itself saved
            Fetch.Net held = new Fetch.Net(new ParallelDownload.Tuning(4, 8, 64 << 10, 300, NEVER_MS, NEVER_MS), NEVER_MS, NEVER_MS, 2, 50);
            assertWithMessage("cancelled").that(get(z, d, new Watch(1 << 20), held)).isEqualTo(Fetch.CANCELLED);
            long have = ParallelDownload.have(file(d, z), z.size);
            assertWithMessage("kept " + have).that(have >= 1 << 20 && have <= h.tailFrom).isTrue();
            assertWithMessage("not ready").that(Fetch.ready(z, d)).isFalse();
            List<long[]> miss = missing(file(d, z));
            h.perConnBps = 0;
            h.holdFrom(Long.MAX_VALUE);
            h.starts.clear();
            assertWithMessage("finished").that(get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 50))).isNull();
            onlyMissing(h, miss);
            assertWithMessage("content").that(Arrays.equals(Files.readAllBytes(file(d, z).toPath()), data)).isTrue();
        } finally { h.stop(); }
    }

    /** google download: the half .part of the older one-connection download goes on, only the rest is sent */
    @Test
    void theHalfFileOfTheFormerWayGoesOn() throws Exception {
        Hub h = new Hub(SMALL);
        try {
            Google.Zip z = zipOf(SMALL, h.url());
            File d = dir();
            new File(d, "google").mkdirs();
            Files.write(ParallelDownload.part(file(d, z)).toPath(), Arrays.copyOf(SMALL, SMALL.length / 2));
            assertWithMessage("result").that(get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 50))).isNull();
            assertWithMessage("ready").that(Fetch.ready(z, d)).isTrue();
            onlyMissing(h, Collections.singletonList(new long[] {SMALL.length / 2, SMALL.length}));
            assertWithMessage("content").that(Arrays.equals(Files.readAllBytes(file(d, z).toPath()), SMALL)).isTrue();
        } finally { h.stop(); }
    }

    /** google download: one connection goes silent after 16 KB (a frozen flow): its range goes on elsewhere */
    @Test
    void aSilentConnectionIsReplaced() throws Exception {
        byte[] data = random(2 << 20, 4);
        Hub h = new Hub(data);
        h.perConnBps = 1 << 20;
        h.freezeNth = 2;
        try {
            Google.Zip z = zipOf(data, h.url());
            File d = dir();
            assertWithMessage("result").that(get(z, d, new Watch(Long.MAX_VALUE), silent())).isNull();
            assertWithMessage("ready").that(Fetch.ready(z, d)).isTrue();
            assertWithMessage("the round went on without the frozen connection").that(h.stableHits.get()).isEqualTo(h.frozenRound);
            // an answer from the frozen byte never sends more: the rest of its range came over another request, from inside it
            long from = h.frozenFrom, to = h.frozenTo;
            boolean elsewhere = false;
            for (long a : new ArrayList<>(h.starts)) elsewhere |= a > from && a < to;
            assertWithMessage("the frozen range " + from + "-" + to + " asked again from inside: " + h.starts).that(from >= 0 && elsewhere).isTrue();
        } finally { h.stop(); }
    }

    /** google download: the first answer never comes: the connection is dropped and the round starts again */
    @Test
    void aServerThatNeverAnswers() throws Exception {
        Hub h = new Hub(SMALL);
        h.silentProbes.set(1);
        try {
            Google.Zip z = zipOf(SMALL, h.url());
            File d = dir();
            assertWithMessage("result").that(get(z, d, new Watch(Long.MAX_VALUE), silent())).isNull();
            assertWithMessage("rounds " + h.stableHits.get()).that(h.stableHits.get() >= 2).isTrue();
            assertWithMessage("a probe behind the silent one").that(h.silentProbes.get()).isLessThan(0);
            assertWithMessage("ready").that(Fetch.ready(z, d)).isTrue();
        } finally { h.stop(); }
    }

    /** google download: the whole path freezes again and again: every round that brought bytes counts as progress */
    @Test
    void everyRoundThatBringsBytesCounts() throws Exception {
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
            File d = dir();
            // a round that is given up waits for the read limit of the connections that sit in the frozen path, so it stays short here
            Fetch.Net n = new Fetch.Net(new ParallelDownload.Tuning(4, 8, 64 << 10, 300, NEVER_MS, 500), NEVER_MS, 1000, 3, 50);
            assertWithMessage("result").that(get(z, d, new Watch(Long.MAX_VALUE), n)).isNull();
            assertWithMessage("rounds " + h.stableHits.get() + " for " + h.freezes.get() + " freezes").that(h.freezes.get() >= 4 && h.stableHits.get() >= 5).isTrue();
            assertWithMessage("content").that(Arrays.equals(Files.readAllBytes(file(d, z).toPath()), data)).isTrue();
        } finally { h.stop(); }
    }

    /** google download: 503 tries every round, then net; 404 at once; a cancel in the pause ends it */
    @Test
    void theAnswersOfAServerWithoutTheFile() throws Exception {
        Hub h = new Hub(SMALL);
        h.stableCode = 503;
        try {
            Google.Zip z = zipOf(SMALL, h.url());
            File d = dir();
            assertWithMessage("503 is net").that(get(z, d, new Watch(Long.MAX_VALUE), quiet(3, 20)).startsWith(Fetch.NET)).isTrue();
            assertWithMessage("one probe per round").that(h.stableHits.get()).isEqualTo(3);
            h.stableHits.set(0);
            h.stableCode = 404;
            assertWithMessage("404 is net").that(get(z, d, new Watch(Long.MAX_VALUE), quiet(3, 20)).startsWith(Fetch.NET + ": HTTP 404")).isTrue();
            assertWithMessage("404: no second try").that(h.stableHits.get()).isEqualTo(1);
            h.stableCode = 503;
            Watch w = new Watch(Long.MAX_VALUE);
            h.stableHits.set(0);
            h.onStable = () -> w.cancel = true;     // the cancel comes with the first answer: the try is in its pause
            // the pause is longer than the limit of the case: a cancel that did not end it is a hang
            assertWithMessage("cancelled in the pause").that(get(z, d, w, quiet(5, HANG_MS))).isEqualTo(Fetch.CANCELLED);
            assertWithMessage("no try after the cancel").that(h.stableHits.get()).isEqualTo(1);
            assertWithMessage("not ready").that(Fetch.ready(z, d)).isFalse();
        } finally { h.stop(); }
    }

    /** google download refused: other bytes (deleted), a file of another size (nothing kept), a redirect off the hosts */
    @Test
    void otherBytesAreRefused() throws Exception {
        byte[] other = SMALL.clone();
        other[other.length / 3] ^= 1;
        for (boolean ranges : new boolean[] {true, false}) {
            Hub h = new Hub(other);
            h.ranges = ranges;
            try {
                Google.Zip z = zipOf(SMALL, h.url());
                File d = dir();
                assertWithMessage("other bytes, ranges " + ranges).that(get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 20))).isEqualTo(Fetch.BAD);
                assertWithMessage("deleted, ranges " + ranges).that(!Fetch.ready(z, d) && new File(d, "google").list().length == 0).isTrue();
            } finally { h.stop(); }
        }
        Hub h = new Hub(Arrays.copyOf(SMALL, SMALL.length + 10));
        try {
            Google.Zip z = zipOf(SMALL, h.url());
            File d = dir();
            assertWithMessage("longer file").that(get(z, d, new Watch(Long.MAX_VALUE), quiet(3, 20))).isEqualTo(Fetch.BAD);
            assertWithMessage("refused at once").that(h.stableHits.get()).isEqualTo(1);
            assertWithMessage("nothing kept").that(new File(d, "google").list().length == 0).isTrue();
        } finally { h.stop(); }
        h = new Hub(SMALL);
        h.cdnHost = "localhost";
        try {
            Google.Zip z = zipOf(SMALL, h.url());
            File d = dir();
            assertWithMessage("redirect off the hosts").that(String.valueOf(get(z, d, new Watch(Long.MAX_VALUE), quiet(2, 20))).startsWith(Fetch.NET + ": redirected off https")).isTrue();
            assertWithMessage("nothing taken").that(!Fetch.ready(z, d) && h.bodyBytes.get() == 0).isTrue();
        } finally { h.stop(); }
    }

    /** google download: a cancel before the first byte keeps nothing ready */
    @Test
    void aStopBeforeTheFirstByte() throws Exception {
        Hub h = new Hub(SMALL);
        h.perConnBps = 64 << 10;
        try {
            Google.Zip z = zipOf(SMALL, h.url());
            File d = dir();
            Watch w = new Watch(Long.MAX_VALUE);
            w.cancel = true;
            assertWithMessage("cancelled").that(get(z, d, w, quiet(2, 20))).isEqualTo(Fetch.CANCELLED);
            assertWithMessage("not ready").that(Fetch.ready(z, d)).isFalse();
        } finally { h.stop(); }
    }

    /** google download refused: only https (plain http only to 127.0.0.1 in the tests) */
    @Test
    void theSpaceIsAskedForFirst() throws Exception {
        Hub h = new Hub(SMALL);
        java.util.function.ToLongFunction<File> disk = Fetch.free;
        try {
            Google.Zip z = zipOf(SMALL, h.url());
            z.files.add(new Google.Entry("a".repeat(64), 100L << 20, "product/x"));
            long need = SMALL.length + (228L << 20);
            Fetch.free = d -> need - 1;
            File d = dir();
            assertThat(Fetch.get(z, d, null)).isEqualTo("space; needs 229 MiB, 228 MiB free");
            assertWithMessage("asked the server").that(h.stableHits.get()).isEqualTo(0);
            Fetch.free = x -> need;
            assertThat(Fetch.get(z, d, null)).isNull();
        } finally {
            Fetch.free = disk;
            h.stop();
        }
    }

    @Test
    void onlyASecureAddress() throws Exception {
        File d = dir();
        assertWithMessage("http refused").that(Fetch.get(zipOf(SMALL, "http://example.org/g.zip"), d, null).startsWith(Fetch.NET)).isTrue();
        assertWithMessage("ftp refused").that(Fetch.get(zipOf(SMALL, "ftp://example.org/g.zip"), d, null)).isNotNull();
        assertWithMessage("nothing written").that(!new File(d, "google").exists() || new File(d, "google").list().length == 0).isTrue();
    }
}
