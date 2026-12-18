// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.img;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import org.lumen.download.ParallelDownload;

/**
 * The download of one picture by address (plain Java, the host test runs it against a local server). It goes over the
 * one request of every Lumen app (apps/core/lumen-download, ParallelDownload.request): a redirect is followed by hand,
 * at most five hops, and {@code allowed} (the switch "No contact with Lumen servers") is asked before EVERY connection,
 * the first address and each hop, so an address the switch has cut is never connected, whatever an earlier answer
 * said. Clear text is upgraded to https at every address (the app's network security config refuses it). A host that
 * has a way of its own ({@link Routed}: TMDB's image host through TmdbNet, which reaches it where the network's DNS
 * hides it) is asked that way at the first address, and its answer is the answer (no redirect is followed there).
 */
final class ArtDownload {
    static final int MAX_BYTES = 12 * 1024 * 1024;
    private static final int TIMEOUT_MS = 6000;
    private static final String UA = "Lumen-Home/1.0 (Android TV)";
    private static final String ACCEPT = "image/webp,image/*;q=0.9";

    private ArtDownload() {}

    /** A host with its own way to the network: asked instead of a plain connection. */
    interface Routed {
        boolean handles(String host);

        /** The picture at url (200 only, at most MAX_BYTES), null for any other answer. */
        byte[] get(String url, String accept, int max) throws IOException;
    }

    /** The picture at url, or null when it is refused, missing or too large to ask. */
    static byte[] get(String url, Predicate<String> allowed, Routed routed, Consumer<String> log) throws Exception {
        return get(url, allowed, routed, log, ArtDownload::https);
    }

    /** {@link #get} with its own rule for the scheme of every address (the host test's local server is plain http). */
    static byte[] get(String url, Predicate<String> allowed, Routed routed, Consumer<String> log, UnaryOperator<String> upgrade)
            throws Exception {
        String first = upgrade.apply(url);
        if (routed.handles(new URL(first).getHost())) {
            if (!allowed.test(first)) {
                log.accept("img refused " + first);
                return null;
            }
            return routed.get(first, ACCEPT, MAX_BYTES);
        }
        ParallelDownload.Opener opener = new ParallelDownload.Opener() {
            @Override public HttpURLConnection open(String u) throws IOException {
                HttpURLConnection c = (HttpURLConnection) new URL(upgrade.apply(u)).openConnection();
                c.setConnectTimeout(TIMEOUT_MS);
                c.setReadTimeout(TIMEOUT_MS);
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept", ACCEPT);
                return c;
            }

            @Override public boolean allowed(URL u) {
                String p = u.getProtocol();
                return ("http".equals(p) || "https".equals(p)) && allowed.test(upgrade.apply(u.toString()));
            }
        };
        HttpURLConnection c;
        try {
            c = ParallelDownload.request(opener, first, x -> { }, null);
        } catch (ParallelDownload.Refused e) {              // the switch, or another scheme: nothing was connected
            log.accept("img refused " + e.getMessage());
            return null;
        }
        try {
            int code = c.getResponseCode();
            if (code != 200) {
                log.accept("img http " + code + " " + c.getURL());
                return null;
            }
            if (c.getContentLengthLong() > MAX_BYTES) return null;
            try (InputStream in = c.getInputStream()) {
                return readAll(in);
            }
        } finally {
            c.disconnect();
        }
    }

    /** http becomes https: the app's network security config allows no clear text. */
    static String https(String url) {
        return url.regionMatches(true, 0, "http://", 0, 7) ? "https://" + url.substring(7) : url;
    }

    /** All of in (at most MAX_BYTES), null for no stream. */
    static byte[] readAll(InputStream in) throws IOException {
        if (in == null) return null;
        ByteArrayOutputStream bo = new ByteArrayOutputStream(64 * 1024);
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (bo.size() > MAX_BYTES) throw new IllegalStateException("image too large");
        }
        return bo.toByteArray();
    }
}
