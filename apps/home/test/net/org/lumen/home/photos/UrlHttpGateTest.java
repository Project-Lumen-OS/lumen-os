// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.lumen.download.RedirectMock;
import org.lumen.privacy.LumenServers;

/**
 * The Gallery's requests (UrlHttp) under "No contact with Lumen servers", against the shared redirect test double: a
 * redirect is followed by hand, the switch is asked before EVERY connection (the first address and each hop), and the
 * Unsplash key goes to the first address only. A Lumen server named by a redirect is never connected, whether the switch
 * was on from the start or went on during the first answer. Plain JDK, loopback only; run by test/net/run.sh.
 */
public final class UrlHttpGateTest {
    private static int passed, failed;

    private static void check(boolean ok, String what) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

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

    public static void main(String[] args) throws Exception {
        AtomicBoolean off = new AtomicBoolean();           // the switch: on = nothing to a Lumen server
        UrlHttp h = new UrlHttp(u -> LumenServers.allowed(u, off.get()));
        try (RedirectMock m = new RedirectMock()) {
            m.location = m.url("/ok");
            String got = get(h, m.url("/r"), "Authorization", "Client-ID KEY", "Accept-Version", "v1");
            check("200 ok".equals(got) && m.hits() == 2, "control: the redirect is followed by hand: " + got + " " + m.hits());
            List<String> seen = m.requests();
            check(seen.get(0).contains("Authorization: Client-ID KEY") && seen.get(0).contains("Accept-Version: v1"),
                    "the key goes to the first address");
            check(!seen.get(1).contains("Authorization") && !seen.get(1).contains("Accept-Version"), "the key does not follow the redirect");
            check(seen.get(1).contains(UrlHttp.USER_AGENT), "the User-Agent goes on");
            check("ok".equals(open(h, m.url("/r"))), "control: the photo stream follows the redirect too");

            m.reset();
            off.set(true);
            m.location = "http://stats.lumen-os.net/lumen/v1/photo.jpg";
            got = get(h, m.url("/r"));
            check(got.startsWith("IOException") && m.proxied() == 0 && m.hits() == 1,
                    "the switch on: a redirect to a Lumen server is not connected: " + m.proxied() + " " + got);
            got = open(h, m.url("/r"));
            check(got.startsWith("IOException") && m.proxied() == 0, "the switch on: the photo stream is not redirected to a Lumen server: " + m.proxied() + " " + got);

            m.reset();
            off.set(false);
            m.location = "http://github.com/Project-Lumen-OS/lumen-installer/releases/download/index/photo.jpg";
            m.beforeAnswer = () -> off.set(true);          // the switch goes on while the first answer is on its way
            got = get(h, m.url("/r"), "Authorization", "Client-ID KEY");
            check(got.startsWith("IOException") && m.proxied() == 0 && m.hits() == 1,
                    "the switch went on during the first answer: the next hop is not connected: " + m.proxied() + " " + got);
        }
        System.out.println("url http gate passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }
}
