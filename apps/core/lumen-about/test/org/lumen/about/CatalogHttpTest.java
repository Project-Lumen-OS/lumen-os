// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import org.lumen.download.RedirectMock;
import org.lumen.privacy.LumenServers;

/**
 * The catalog read (CatalogHttp over the shared ParallelDownload.request) against the shared redirect test double:
 * a redirect is followed by hand, and the switch "No contact with Lumen servers" is asked before EVERY connection, so a
 * Lumen server named by a redirect is never connected, whether the switch was on from the start or went on during the
 * first answer. Run by run.sh (plain JDK, loopback only).
 */
public final class CatalogHttpTest {
    private static int passed, failed;

    private static void check(boolean ok, String what) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static String get(String url, Predicate<URL> allowed) {
        try {
            return new String(CatalogHttp.get(url, 1000, allowed), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "IOException: " + e.getMessage();
        }
    }

    public static void main(String[] args) throws Exception {
        AtomicBoolean off = new AtomicBoolean();           // the switch: on = nothing to a Lumen server
        // the switch alone (the scheme is the app's own rule in CatalogSource, pinned by check_repo.py): so a refusal here
        // is the switch's. The JDK never follows http to https by itself, so the redirects here lead to plain http names.
        Predicate<URL> gate = u -> LumenServers.allowed(u.toString(), off.get());
        try (RedirectMock m = new RedirectMock()) {
            m.location = m.url("/ok");
            String got = get(m.url("/r"), gate);
            check("ok".equals(got) && m.hits() == 2, "control: the redirect is followed by hand: " + got + " " + m.hits());

            m.reset();
            off.set(true);
            m.location = "http://stats.lumen-os.net/lumen/v1/catalog-v2.json";
            got = get(m.url("/r"), gate);
            check(got.startsWith("IOException") && m.proxied() == 0 && m.hits() == 1,
                    "the switch on: a redirect to a Lumen server is not connected: " + m.proxied() + " " + got);

            m.reset();
            off.set(false);
            m.location = "http://github.com/Project-Lumen-OS/lumen-installer/releases/download/index/catalog-v2.json";
            m.beforeAnswer = () -> off.set(true);          // the switch goes on while the first answer is on its way
            got = get(m.url("/r"), gate);
            check(got.startsWith("IOException") && m.proxied() == 0 && m.hits() == 1,
                    "the switch went on during the first answer: the next hop is not connected: " + m.proxied() + " " + got);

            m.reset();
            off.set(false);
            m.location = m.url("/r");                      // a loop ends at the hop limit
            got = get(m.url("/r"), gate);
            check(got.contains("too many redirects") && m.hits() <= 6, "a loop of redirects ends: " + m.hits() + " " + got);
        }
        System.out.println("catalog http passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }
}
