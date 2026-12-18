// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.Predicate;

import org.lumen.download.ParallelDownload;

/**
 * {@link Http} over HttpURLConnection (HTTPS only: Home's network security config refuses clear text). Worker threads.
 * Every request goes over the one request of every Lumen app (apps/core/lumen-download, ParallelDownload.request): a
 * redirect is followed by hand, at most five hops, and the switch ({@code allowed}) is asked before EVERY connection,
 * the first address and each hop; the caller's headers (the Unsplash key) go to the first address only.
 */
final class UrlHttp implements Http {
    private static final int CONNECT_MS = 15_000, READ_MS = 30_000;
    /** Who asks (Wikimedia's API policy wants an app to name itself and where to reach its makers). */
    static final String USER_AGENT = "LumenOS-Home/1 (https://lumen-os.net)";
    /** A JSON answer read at most (a Commons page of 50 files with their details is far below). */
    private static final int MAX_TEXT = 2 << 20;

    /** May this address be asked now (lumen-privacy NoContact: never a Lumen server while "No contact" is on). */
    private final Predicate<String> allowed;

    UrlHttp(Predicate<String> allowed) {
        this.allowed = allowed;
    }

    @Override
    public Reply get(String url, String... headers) throws IOException {
        return reply(connect(url, headers));
    }

    @Override
    public InputStream open(String url, String... headers) throws IOException {
        final HttpURLConnection c = connect(url, headers);
        int code = c.getResponseCode();
        if (code != 200) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        return new FilterInputStream(c.getInputStream()) {
            @Override
            public void close() throws IOException {
                try {
                    super.close();
                } finally {
                    c.disconnect();
                }
            }
        };
    }

    /** The answer of a GET of url, after at most five redirects, each asked of {@code allowed} before it is connected. */
    private HttpURLConnection connect(String url, String[] headers) throws IOException {
        return ParallelDownload.request(opener, url, c -> { }, c -> {
            for (int i = 0; i + 1 < headers.length; i += 2) c.setRequestProperty(headers[i], headers[i + 1]);
        }, null);
    }

    private final ParallelDownload.Opener opener = new ParallelDownload.Opener() {
        @Override
        public HttpURLConnection open(String url) throws IOException {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(CONNECT_MS);
            c.setReadTimeout(READ_MS);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", USER_AGENT);
            return c;
        }

        @Override
        public boolean allowed(URL u) {
            return UrlHttp.this.allowed.test(u.toString());
        }
    };

    private static Reply reply(HttpURLConnection c) throws IOException {
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Reply(code, in == null ? "" : text(in));
        } finally {
            c.disconnect();
        }
    }

    private static String text(InputStream in) throws IOException {
        try (InputStream src = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            for (int r; (r = src.read(buf)) > 0; ) {
                if (b.size() + r > MAX_TEXT) throw new IOException("answer too long");
                b.write(buf, 0, r);
            }
            return b.toString("UTF-8");
        }
    }
}
