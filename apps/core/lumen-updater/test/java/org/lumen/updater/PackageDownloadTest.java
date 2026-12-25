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
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lumen.download.HttpError;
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
    private final byte[] good = random(2 << 20, 10), bad = good.clone();

    private ReleaseServer server(byte[] data) throws IOException {
        ReleaseServer s = new ReleaseServer(data);
        servers.add(s);
        return s;
    }

    @AfterEach
    void stop() { servers.forEach(ReleaseServer::stop); }

    static final class Host implements PackageDownload.Host {
        final String want;
        final ReleaseServer s;
        final byte[] good;
        int offline, verifies, offlineChecks;

        Host(String want, ReleaseServer s, byte[] good) {
            this.want = want;
            this.s = s;
            this.good = good;
        }

        @Override
        public boolean online() { return offlineChecks-- <= 0; }

        @Override
        public boolean stopRequested() { return false; }

        @Override
        public void sleep(long ms) { }

        @Override
        public void offline(long have, long total) { offline++; }

        @Override
        public boolean progress(long bytes, long total, long speed) { return true; }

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
        assertThat(tag).isNotNull();
        assertWithMessage("the file is the right one").that(same(f, good)).isTrue();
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
        assertThat(new PackageDownload(dl(FAST), h).fetch(s.url(), f, good.length, sha(good), true)).isNotNull();
        assertThat(h.offline).isEqualTo(0);
        assertThat(s.stableHits.get()).isEqualTo(0);
    }
}
