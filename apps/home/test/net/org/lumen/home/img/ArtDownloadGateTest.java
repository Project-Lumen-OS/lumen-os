// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.img;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import org.lumen.download.RedirectMock;
import org.lumen.privacy.LumenServers;

/**
 * The art download (ArtDownload) under "No contact with Lumen servers", against the shared redirect test double: a
 * redirect is followed by hand and the switch is asked before EVERY connection, so a Lumen server named by a redirect is
 * never connected (the switch on from the start, or gone on during the first answer); a host that has a way of its own
 * (TMDB's image host) is asked of the switch before that way is used. Plain JDK, loopback only; run by test/net/run.sh.
 */
public final class ArtDownloadGateTest {
    private static int passed, failed;

    private static void check(boolean ok, String what) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    /** a host with a way of its own: counts how often that way is used */
    static final class Own implements ArtDownload.Routed {
        int used;

        @Override public boolean handles(String host) { return host.endsWith("tmdb.test"); }

        @Override public byte[] get(String url, String accept, int max) {
            used++;
            return "tmdb".getBytes(StandardCharsets.UTF_8);
        }
    }

    private static String get(String url, Predicate<String> allowed, Own own, List<String> log) {
        try {
            byte[] b = ArtDownload.get(url, allowed, own, log::add, u -> u);   // the local server is plain http
            return b == null ? "null" : new String(b, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    public static void main(String[] args) throws Exception {
        AtomicBoolean off = new AtomicBoolean();           // the switch: on = nothing to a Lumen server
        Predicate<String> gate = u -> LumenServers.allowed(u, off.get());
        Own own = new Own();
        List<String> log = new ArrayList<>();
        try (RedirectMock m = new RedirectMock()) {
            m.location = m.url("/ok");
            String got = get(m.url("/r"), gate, own, log);
            check("ok".equals(got) && m.hits() == 2, "control: the redirect is followed by hand: " + got + " " + m.hits());

            m.reset();
            off.set(true);
            m.location = "http://stats.lumen-os.net/lumen/v1/art.jpg";
            got = get(m.url("/r"), gate, own, log);
            check("null".equals(got) && m.proxied() == 0 && m.hits() == 1,
                    "the switch on: a redirect to a Lumen server is not connected: " + m.proxied() + " " + got);

            m.reset();
            off.set(false);
            m.location = "http://github.com/Project-Lumen-OS/lumen-installer/releases/download/index/art.jpg";
            m.beforeAnswer = () -> off.set(true);          // the switch goes on while the first answer is on its way
            got = get(m.url("/r"), gate, own, log);
            check("null".equals(got) && m.proxied() == 0 && m.hits() == 1,
                    "the switch went on during the first answer: the next hop is not connected: " + m.proxied() + " " + got);

            m.reset();
            off.set(false);
            m.location = "file:///etc/hostname";           // another scheme is not followed
            got = get(m.url("/r"), gate, own, log);
            check("null".equals(got) && m.hits() == 1, "a redirect to another scheme is refused: " + got);

            m.reset();
            off.set(false);
            m.location = m.url("/r");                      // a loop ends at the hop limit
            got = get(m.url("/r"), gate, own, log);
            check(m.hits() <= 6 && !"ok".equals(got), "a loop of redirects ends: " + m.hits() + " " + got);
        }
        // TMDB's image host: its own way, after the switch
        off.set(false);
        check("tmdb".equals(get("https://image.tmdb.test/t/p/w500/x.jpg", gate, own, log)) && own.used == 1, "the host's own way is used");
        own.used = 0;
        check("null".equals(get("https://image.tmdb.test/t/p/w500/x.jpg", u -> false, own, log)) && own.used == 0,
                "the switch cuts the host's own way before it is used");
        check("https://x/y".equals(ArtDownload.https("http://x/y")) && "https://x/y".equals(ArtDownload.https("HTTP://x/y")),
                "clear text is upgraded to https");
        System.out.println("art download gate passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }
}
