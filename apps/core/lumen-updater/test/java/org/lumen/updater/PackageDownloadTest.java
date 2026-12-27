// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.download.ReleaseServer.FAST;
import static org.lumen.download.ReleaseServer.dl;
import static org.lumen.download.ReleaseServer.fresh;
import static org.lumen.download.ReleaseServer.random;
import static org.lumen.download.ReleaseServer.same;
import static org.lumen.download.ReleaseServer.sha;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lumen.download.HttpError;
import org.lumen.download.HttpRequest;
import org.lumen.download.ParallelDownload;
import org.lumen.download.ReleaseServer;

/**
 * The download of a package (PackageDownload): it waits for the network, tries again, checks the whole file against its
 * sha256 and loads it once more if that is wrong. Over the shared ParallelDownload, against the server of the tests of
 * apps/core/lumen-download, which answers as GitHub does.
 */
public final class PackageDownloadTest {
    @TempDir
    File dir;
    private final List<ReleaseServer> servers = new ArrayList<>();
    private final List<HttpServer> refusing = new ArrayList<>();
    private final byte[] good = random(2 << 20, 10), bad = good.clone();

    private ReleaseServer server(byte[] data) throws IOException {
        ReleaseServer s = new ReleaseServer(data);
        servers.add(s);
        return s;
    }

    @AfterEach
    void stop() {
        servers.forEach(ReleaseServer::stop);
        refusing.forEach(s -> s.stop(0));
    }

    static final class Host implements PackageDownload.Host {
        final String want;
        final ReleaseServer s;
        final byte[] good;
        int offline, completes, verifies, offlineChecks;
        /** How often it says that nobody has asked it to stop, and whether the user lets the bytes come. */
        int goesOn = Integer.MAX_VALUE;
        boolean wanted = true;
        final List<Long> slept = new ArrayList<>();

        Host(String want, ReleaseServer s, byte[] good) {
            this.want = want;
            this.s = s;
            this.good = good;
        }

        @Override
        public boolean online() { return offlineChecks-- <= 0; }

        @Override
        public boolean stopRequested() { return goesOn-- <= 0; }

        @Override
        public void sleep(long ms) { slept.add(ms); }

        @Override
        public void offline(long have, long total) { offline++; }

        @Override
        public void complete() { completes++; }

        @Override
        public boolean progress(long bytes, long total, long speed) { return wanted; }

        @Override
        public boolean verified(File f) throws IOException {
            verifies++;
            String h;
            try {
                h = sha(Files.readAllBytes(f.toPath()));
            } catch (Exception e) {
                throw new IOException(e);
            }
            if (s != null && good != null) s.data = good;   // the corruption was on the way: the next pass is clean
            return h.equals(want);
        }
    }

    @Test
    void aFileThatWasDamagedOnTheWay() throws Exception {
        bad[12345] ^= 1;
        ReleaseServer s = server(bad);
        Host h = new Host(sha(good), s, good);
        h.offlineChecks = 2;
        File f = fresh(dir, "hash.zip");
        String tag = new PackageDownload(dl(FAST), h).fetch(s.url(), f, good.length, sha(good), false);
        assertThat(tag).isEqualTo("\"v1\"");
        assertThat(h.slept).containsExactly(5_000L, 5_000L);
        assertWithMessage("the file is the right one").that(same(f, good)).isTrue();
        assertWithMessage("says each time that all of it is there").that(h.completes).isEqualTo(2);
        assertWithMessage("looks at the whole file").that(h.verifies).isEqualTo(2);
        assertWithMessage("waits for the network").that(h.offline).isEqualTo(2);
    }

    @Test
    void aFileThatStaysWrongIsNotKept() throws Exception {
        bad[12345] ^= 1;
        ReleaseServer s = server(bad);
        Host h = new Host(sha(good), s, null);
        File f = fresh(dir, "hash2.zip");
        assertThrows(PackageDownload.HashMismatch.class, () -> new PackageDownload(dl(FAST), h).fetch(s.url(), f, good.length, sha(good), false));
        assertThat(h.verifies).isEqualTo(1 + PackageDownload.HASH_RETRIES);
        for (File left : List.of(f, ParallelDownload.part(f), ParallelDownload.state(f))) assertWithMessage("%s", left).that(left.exists()).isFalse();
    }

    /** A net that answers the first connections with these codes, 0: not at all, and then as the server does. */
    private ParallelDownload after(int... codes) throws IOException {
        HttpServer refuses = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        refusing.add(refuses);
        refuses.createContext("/", x -> {
            x.sendResponseHeaders(Integer.parseInt(x.getRequestURI().getPath().substring(1)), -1);
            x.close();
        });
        refuses.start();
        HttpRequest.Opener net = ReleaseServer.opener();
        AtomicInteger next = new AtomicInteger();
        return new ParallelDownload(new HttpRequest.Opener() {
            @Override
            public HttpURLConnection open(String url) throws IOException {
                int i = next.getAndIncrement();
                if (i >= codes.length) return net.open(url);
                if (codes[i] == 0) throw new IOException("no route to host");
                return net.open("http://127.0.0.1:" + refuses.getAddress().getPort() + "/" + codes[i]);
            }

            @Override
            public boolean allowed(URL u) { return net.allowed(u); }
        }, r -> new Thread(r, "dl-test"), FAST, m -> { });
    }

    /** Five seconds longer after each try that failed, and a minute at most. */
    @Test
    void aServerThatIsBusyIsAskedAgainLater() throws Exception {
        ReleaseServer s = server(good);
        Host h = new Host(sha(good), s, null);
        File f = fresh(dir, "busy.zip");
        assertThat(new PackageDownload(after(0, 503, 403, 0, 500, 0, 0, 0, 0, 0, 0, 0, 503), h).fetch(s.url(), f, good.length, sha(good), false)).isEqualTo("\"v1\"");
        assertThat(h.slept).containsExactly(5_000L, 10_000L, 15_000L, 20_000L, 25_000L, 30_000L, 35_000L, 40_000L, 45_000L, 50_000L, 55_000L, 60_000L, 60_000L).inOrder();
        assertThat(same(f, good)).isTrue();
    }

    @Test
    void aFileThatWasTakenAwayIsNotAskedForAgain() throws Exception {
        Host h = new Host("x", null, null);
        HttpError e = assertThrows(HttpError.class, () -> new PackageDownload(after(410), h).fetch("http://127.0.0.1/f.zip", fresh(dir, "410.zip"), good.length, "x", false));
        assertThat(e.code).isEqualTo(410);
        assertThat(h.slept).isEmpty();
    }

    /** Pause and Cancel: before the first byte, while the bytes come, and after the last one. */
    @Test
    void aStopIsNoVerifiedFile() throws Exception {
        ReleaseServer s = server(good);
        Host before = new Host(sha(good), null, null);
        before.goesOn = 0;
        assertThat(new PackageDownload(dl(FAST), before).fetch(s.url(), fresh(dir, "before.zip"), good.length, sha(good), false)).isNull();
        assertThat(s.stableHits.get()).isEqualTo(0);

        s.holdEnd = 1 << 10;                                       // it cannot end before the user is asked
        Host within = new Host(sha(good), null, null);
        within.wanted = false;
        try {
            assertThat(new PackageDownload(dl(FAST), within).fetch(s.url(), fresh(dir, "within.zip"), good.length, sha(good), false)).isNull();
        } finally {
            s.holdEnd = 0;
        }

        Host behind = new Host(sha(good), null, null);
        behind.goesOn = 1;
        File f = fresh(dir, "behind.zip");
        assertThat(new PackageDownload(dl(FAST), behind).fetch(s.url(), f, good.length, sha(good), false)).isNull();
        assertThat(before.verifies + within.verifies + behind.verifies).isEqualTo(0);
        assertThat(same(f, good)).isTrue();                        // it is looked at when the download goes on
    }

    @Test
    void aFileThatIsGoneIsNotAskedForAgain() throws Exception {
        ReleaseServer s = server(good);
        s.gone = true;
        File f = fresh(dir, "g.zip");
        HttpError e = assertThrows(HttpError.class,
                () -> new PackageDownload(dl(FAST), new Host("x", null, null)).fetch(s.url(), f, good.length, "x", false));
        assertThat(e.code).isEqualTo(404);
        assertThat(s.stableHits.get()).isEqualTo(1);
    }

    @Test
    void aCompleteFileNeedsNoNetwork() throws Exception {
        ReleaseServer s = server(good);
        File f = fresh(dir, "complete.zip");
        Files.write(f.toPath(), good);
        Host h = new Host(sha(good), null, null);
        h.offlineChecks = 1000;
        assertThat(new PackageDownload(dl(FAST), h).fetch(s.url(), f, good.length, sha(good), true)).isEmpty();
        assertThat(h.offline).isEqualTo(0);
        assertThat(s.stableHits.get()).isEqualTo(0);
    }
}
