// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.download.RedirectMock;
import org.lumen.privacy.LumenServers;

/**
 * The requests of the Gallery (UrlHttp) under "No contact with Lumen servers", against the shared redirect test double: a
 * redirect is followed by hand, the switch is asked before EVERY connection (the first address and each hop), and the
 * Unsplash key goes to the first address only.
 */
public final class UrlHttpGateTest {
    private final AtomicBoolean on = new AtomicBoolean();           // the switch: on = nothing to a Lumen server
    private final UrlHttp h = new UrlHttp(u -> LumenServers.allowed(u, on.get()));
    private final RedirectMock m;

    UrlHttpGateTest() throws IOException { m = new RedirectMock(); }

    @AfterEach
    void close() { m.close(); }

    private static String get(UrlHttp h, String url, String... headers) {
        try {
            Http.Reply r = h.get(url, headers);
            return r.code + " " + r.body;
        } catch (IOException e) {
            return "IOException: " + e.getMessage();
        }
    }

    private static String open(UrlHttp h, String url) {
        try (InputStream in = h.open(url)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "IOException: " + e.getMessage();
        }
    }

    @Test
    void theKeyStaysWithTheFirstAddress() {
        m.location = m.url("/ok");
        assertThat(get(h, m.url("/r"), "Authorization", "Client-ID KEY", "Accept-Version", "v1")).isEqualTo("200 ok");
        List<String> seen = m.requests();
        assertThat(seen).hasSize(2);
        assertThat(seen.get(0)).contains("Authorization: Client-ID KEY");
        assertThat(seen.get(0)).contains("Accept-Version: v1");
        assertThat(seen.get(1)).doesNotContain("Authorization");
        assertThat(seen.get(1)).doesNotContain("Accept-Version");
        assertThat(seen.get(1)).contains(UrlHttp.USER_AGENT);
        assertWithMessage("a photo follows the redirect too").that(open(h, m.url("/r"))).isEqualTo("ok");
    }

    @Test
    void withTheSwitchOnNoRedirectLeadsToALumenServer() {
        on.set(true);
        m.location = "http://stats.lumen-os.net/lumen/v1/photo.jpg";
        assertThat(get(h, m.url("/r"))).startsWith("IOException");
        assertThat(m.hits()).isEqualTo(1);
        assertThat(open(h, m.url("/r"))).startsWith("IOException");
        assertThat(m.proxied()).isEqualTo(0);
    }

    @Test
    void theSwitchGoesOnDuringTheFirstAnswer() {
        m.location = "http://github.com/Project-Lumen-OS/lumen-installer/releases/download/index/photo.jpg";
        m.beforeAnswer = () -> on.set(true);
        assertThat(get(h, m.url("/r"), "Authorization", "Client-ID KEY")).startsWith("IOException");
        assertThat(m.hits()).isEqualTo(1);
        assertThat(m.proxied()).isEqualTo(0);
    }
}
