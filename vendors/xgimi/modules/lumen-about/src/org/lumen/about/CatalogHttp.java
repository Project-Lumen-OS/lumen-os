// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.function.Predicate;

import org.lumen.download.ParallelDownload;

/**
 * One read of a small file by its address (Lumen Installer's signed catalog and its signature). It goes over the one
 * request of every Lumen app (apps/core/lumen-download, ParallelDownload.request): the redirects, which GitHub answers
 * with for a release file, are followed by hand, at most five, and {@code allowed} is asked before EVERY connection,
 * the first address and each hop, so an address the switch "No contact with Lumen servers" has cut is never connected,
 * whatever the first answer said. Plain Java (the host test runs it against a local server).
 */
final class CatalogHttp {
    private static final int CONNECT_MS = 10_000, READ_MS = 15_000;

    private CatalogHttp() {}

    /** The answer of address (200 only, at most max bytes); every address on the way must pass allowed. */
    static byte[] get(String address, int max, Predicate<URL> allowed) throws IOException {
        ParallelDownload.Opener opener = new ParallelDownload.Opener() {
            @Override public HttpURLConnection open(String url) throws IOException {
                HttpURLConnection h = (HttpURLConnection) URI.create(url).toURL().openConnection();
                h.setConnectTimeout(CONNECT_MS);
                h.setReadTimeout(READ_MS);
                h.setRequestProperty("User-Agent", "lumen-about");
                return h;
            }

            @Override public boolean allowed(URL u) { return allowed.test(u); }
        };
        HttpURLConnection h = ParallelDownload.request(opener, address, x -> { }, null);
        try {
            if (h.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException(address + ": HTTP " + h.getResponseCode());
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) {
                    if (out.size() + n > max) throw new IOException(address + ": more than " + max + " bytes");
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            }
        } finally {
            h.disconnect();
        }
    }
}
