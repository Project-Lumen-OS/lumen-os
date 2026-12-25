// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.img;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.download.RedirectMock;
import org.lumen.privacy.LumenServers;

/**
 * The download of pictures (ArtDownload) under "No contact with Lumen servers", against the shared redirect test double: a
 * redirect is followed by hand and the switch is asked before EVERY connection. A host that has a way of its own (the
 * pictures of TMDB) is asked of the switch before that way is used.
 */
public final class ArtDownloadGateTest {
    private static final String TMDB = "https://image.tmdb.test/t/p/w500/x.jpg";
    private final AtomicBoolean on = new AtomicBoolean();           // the switch: on = nothing to a Lumen server
    private final Own own = new Own();
    private final RedirectMock m;

    ArtDownloadGateTest() throws IOException { m = new RedirectMock(); }

    @AfterEach
    void close() { m.close(); }

    /** a host with a way of its own: counts how often that way is used */
    static final class Own implements ArtDownload.Routed {
        int used;

        @Override public boolean handles(String host) { return host.endsWith("tmdb.test"); }

        @Override public byte[] get(String url, String accept, int max) {
            used++;
            return "tmdb".getBytes(StandardCharsets.UTF_8);
        }
    }

    private String get(String url) { return get(url, u -> LumenServers.allowed(u, on.get())); }

    private String get(String url, Predicate<String> allowed) {
        try {
            byte[] b = ArtDownload.get(url, allowed, own, l -> { }, u -> u);   // the local server is plain http
            return b == null ? "nothing" : new String(b, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    @Test
    void aRedirectIsFollowed() {
        m.location = m.url("/ok");
        assertThat(get(m.url("/r"))).isEqualTo("ok");
        assertThat(m.hits()).isEqualTo(2);
    }

    @Test
    void withTheSwitchOnNoRedirectLeadsToALumenServer() {
        on.set(true);
        m.location = "http://stats.lumen-os.net/lumen/v1/art.jpg";
        assertThat(get(m.url("/r"))).isEqualTo("nothing");
        assertThat(m.hits()).isEqualTo(1);
        assertThat(m.proxied()).isEqualTo(0);
    }

    @Test
    void theSwitchGoesOnDuringTheFirstAnswer() {
        m.location = "http://github.com/Project-Lumen-OS/lumen-installer/releases/download/index/art.jpg";
        m.beforeAnswer = () -> on.set(true);
        assertThat(get(m.url("/r"))).isEqualTo("nothing");
        assertThat(m.hits()).isEqualTo(1);
        assertThat(m.proxied()).isEqualTo(0);
    }

    @Test
    void aRedirectToAFileOrInACircle() {
        m.location = "file:///etc/hostname";
        assertThat(get(m.url("/r"))).isEqualTo("nothing");
        assertThat(m.hits()).isEqualTo(1);
        m.reset();
        m.location = m.url("/r");
        assertThat(get(m.url("/r"))).isNotEqualTo("ok");
        assertThat(m.hits()).isAtMost(6);
    }

    @Test
    void theOwnWayOfAHost() {
        assertThat(get(TMDB)).isEqualTo("tmdb");
        assertThat(own.used).isEqualTo(1);
        assertWithMessage("the switch comes first").that(get(TMDB, u -> false)).isEqualTo("nothing");
        assertThat(own.used).isEqualTo(1);
    }

    @Test
    void anOpenAddressIsAskedForOverHttps() {
        assertThat(ArtDownload.https("http://example.org/y")).isEqualTo("https://example.org/y");
        assertThat(ArtDownload.https("HTTP://example.org/y")).isEqualTo("https://example.org/y");
    }
}
