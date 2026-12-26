// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.download;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The releases of GitHub in small, on this computer, for the tests of every app that downloads: /stable/f.zip redirects to /cdn/GEN/f.zip, an
 * older GEN answers 403, Range with ETag and If-Range, a throttle for each connection, cut connections, a server that ignores Range. Below it
 * a download with the times of a test.
 */
public final class ReleaseServer {
    final HttpServer http;
    public volatile byte[] data;
    volatile String etag = "\"v1\"";
    public volatile boolean ignoreRange, gone;
    volatile long perConnBps;
    /**
     * The slowRange-th range request is sent at slowBps, as one crawling connection of a projector: 1 KB pieces at a
     * steady pace (no catching up after a busy moment of the host). At slowCap bytes the server closes it.
     */
    volatile int slowRange;
    volatile long slowBps, slowCap;
    /** What the slow answer sent of its length, once it ended (-1 before). */
    volatile long slowSent = -1, slowLen;
    /**
     * While above 0, every answer keeps back its last holdEnd bytes (read again every 10 ms): a download that cannot
     * finish, so a stop by the progress callback never comes after the last byte, however late its tick is.
     */
    public volatile int holdEnd;
    /**
     * While fewer than trickleUntil answers were open at once (maxActive), the second half of every range answer
     * crawls (1 KB per 10 ms, at most 512 KB each, then full speed again): the download's speed windows always see
     * data, however late a busy host runs them, and no range ends before the connection count could grow.
     */
    volatile int trickleUntil;
    /** An answer whose file changed under it (swapAt) ends there: the CDN serves the new file only. */
    volatile boolean dropStale;
    final AtomicInteger ranges = new AtomicInteger();
    volatile int cutAfter;
    volatile long expireAt = -1, swapAt = -1;
    volatile byte[] swapData;
    final AtomicInteger cuts = new AtomicInteger(), gen = new AtomicInteger(), wholeFirst = new AtomicInteger();
    final AtomicLong served = new AtomicLong();
    final AtomicInteger active = new AtomicInteger(), maxActive = new AtomicInteger();
    public final AtomicInteger stableHits = new AtomicInteger(), refused = new AtomicInteger(), fullBodies = new AtomicInteger();
    final List<Long> rangeStarts = Collections.synchronizedList(new ArrayList<>());

    public ReleaseServer(byte[] data) throws IOException {
        this.data = data;
        http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 64);
        http.setExecutor(Executors.newCachedThreadPool());
        http.createContext("/stable/", this::stable);
        http.createContext("/cdn/", this::cdn);
        http.start();
    }

    public String url() { return "http://127.0.0.1:" + http.getAddress().getPort() + "/stable/f.zip"; }

    public void stop() { http.stop(0); }

    /** Ends the hold and waits until every answer has ended, also those of a stopped client (their bytes counted). */
    void quiet() throws InterruptedException {
        holdEnd = 0;
        while (active.get() > 0) Thread.sleep(10);
    }

    private void stable(HttpExchange x) throws IOException {
        stableHits.incrementAndGet();
        if (gone) {
            x.sendResponseHeaders(404, -1);
        } else {
            x.getResponseHeaders().add("Location", "/cdn/" + gen.get() + "/f.zip");
            x.sendResponseHeaders(302, -1);
        }
        x.close();
    }

    private void cdn(HttpExchange x) throws IOException {
        int g = Integer.parseInt(x.getRequestURI().getPath().split("/")[2]);
        if (g != gen.get()) {
            refused.incrementAndGet();
            x.sendResponseHeaders(403, -1);
            x.close();
            return;
        }
        byte[] d = data;
        String range = x.getRequestHeaders().getFirst("Range");
        String ifRange = x.getRequestHeaders().getFirst("If-Range");
        long a = 0, b = d.length - 1, bps = perConnBps;
        boolean slow = false;
        // RFC 9110: a weak validator in If-Range never matches; wholeFirst = a client that lost Range on the redirect
        boolean partial = range != null && !ignoreRange && wholeFirst.getAndDecrement() <= 0
                && (ifRange == null || ifRange.equals(etag) && !ifRange.startsWith("W/"));
        if (partial) {
            String[] r = range.substring("bytes=".length()).split("-", -1);
            a = Long.parseLong(r[0]);
            if (!r[1].isEmpty()) b = Math.min(b, Long.parseLong(r[1]));
            if (!"bytes=0-0".equals(range)) {
                rangeStarts.add(a);
                if (ranges.incrementAndGet() == slowRange) {
                    bps = slowBps;
                    slow = true;
                }
            }
            x.getResponseHeaders().add("Content-Range", "bytes " + a + "-" + b + "/" + d.length);
        } else {
            fullBodies.incrementAndGet();
        }
        x.getResponseHeaders().add("ETag", etag);
        x.getResponseHeaders().add("Accept-Ranges", "bytes");
        long len = b - a + 1;
        int now = active.incrementAndGet();
        maxActive.accumulateAndGet(now, Math::max);
        boolean cut = cuts.getAndDecrement() > 0;
        long sent = 0;
        try (OutputStream o = x.getResponseBody()) {
            // a cut answer is chunked: closing it early ends the body at once, as a dropped connection would
            x.sendResponseHeaders(partial ? 206 : 200, cut ? 0 : len);
            long t0 = System.nanoTime(), paced = 0, trickled = 0;
            while (sent < len) {
                boolean trickle = partial && len > 1 && sent >= len / 2 && trickled < (512 << 10)
                        && maxActive.get() < trickleUntil;
                int n = (int) Math.min(slow || trickle ? 1024 : 16384, len - sent);
                if (cut && sent + n > cutAfter) break;
                if (dropStale && data != d) break;
                if (slow && slowCap > 0 && sent + n > slowCap) break;
                n = held(len, sent, n);
                o.write(d, (int) (a + sent), n);
                sent += n;
                long total = served.addAndGet(n);
                if (expireAt >= 0 && total >= expireAt) {
                    expireAt = -1;
                    gen.incrementAndGet();
                }
                if (swapAt >= 0 && total >= swapAt) {
                    swapAt = -1;
                    data = swapData;
                    etag = "\"v2\"";
                }
                if (slow) {
                    Thread.sleep(n * 1000L / bps);
                } else if (trickle) {
                    trickled += n;
                    Thread.sleep(10);
                    t0 = System.nanoTime();     // the throttle goes on from here, no burst to catch up
                    paced = sent;
                } else if (bps > 0) {
                    long due = t0 + (sent - paced) * 1_000_000_000L / bps;
                    long wait = due - System.nanoTime();
                    if (wait > 0) Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                }
            }
        } catch (IOException | InterruptedException e) {
            // the client hung up (a cut range, a probe, a stop)
        } finally {
            if (slow) {
                slowLen = len;
                slowSent = sent;
            }
            active.decrementAndGet();
            x.close();
        }
    }

    /** Bytes of the next piece an answer of len bytes may send at sent: up to the hold line, or wait there. */
    private int held(long len, long sent, int n) throws InterruptedException {
        while (true) {
            long hold = holdEnd;
            if (hold <= 0 || sent + n <= len - hold) return n;
            if (sent < len - hold) return (int) (len - hold - sent);
            Thread.sleep(10);
        }
    }

    public static ParallelDownload.Opener opener() {
        return new ParallelDownload.Opener() {
            @Override
            public HttpURLConnection open(String url) throws IOException {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(2000);
                c.setReadTimeout(2000);           // below the 5 s stall of the test tuning, as 30 s is below 60 s
                c.setUseCaches(false);
                return c;
            }

            @Override
            public boolean allowed(URL u) { return "127.0.0.1".equals(u.getHost()); }
        };
    }

    public static final ParallelDownload.Tuning FAST = new ParallelDownload.Tuning(4, 8, 64 << 10, 300, 200, 5000);
    static final ParallelDownload.Tuning ONE = new ParallelDownload.Tuning(1, 1, 64 << 10, 300, 200, 5000);

    public static ParallelDownload dl(ParallelDownload.Tuning t) {
        return new ParallelDownload(opener(), r -> new Thread(r, "dl-test"), t, m -> { });
    }

    public static byte[] random(int n, long seed) {
        byte[] b = new byte[n];
        new Random(seed).nextBytes(b);
        return b;
    }

    public static String sha(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    public static File fresh(File dir, String name) {
        File f = new File(dir, name);
        ParallelDownload.discard(f);
        return f;
    }

    public static boolean same(File f, byte[] want) throws IOException {
        return f.isFile() && Arrays.equals(Files.readAllBytes(f.toPath()), want);
    }
}
