// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.download;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The one way in which the apps of Lumen OS ask a server for something: every connection is judged before it is made, also the ones that a
 * redirect leads to, and a question that nobody wants any more ends at once. A large file is fetched by {@link ParallelDownload}, which asks
 * here too. Plain Java, no Android.
 */
public final class HttpRequest {
    private HttpRequest() {}

    /** Opens a connection; each app's own Http opens HTTPS only with its User-Agent. */
    public interface Opener {
        HttpURLConnection open(String url) throws IOException;

        /**
         * Where a connection may go: asked by {@link #request} right before EVERY connection it opens (the first
         * address, each redirect hop, each range, each retry), so a switch that went on after an address was resolved
         * (the size probe's CDN link) still stops the next connection.
         */
        default boolean allowed(URL u) { return "https".equals(u.getProtocol()); }
    }

    /** The opener refused an address (a "no contact" switch that went on, another scheme or host): never retried. */
    public static final class Refused extends IOException {
        Refused(String why) { super(why); }
    }

    /** Redirects followed by hand (an opener that turns the automatic ones off): the most hops of one request. */
    static final int MAX_HOPS = 5;

    /**
     * The one request of every download step (the size probe, each range, a small file, a catalog): opens url with
     * the opener, lets setup add the headers and reads the answer. Every connection, the first one too, goes through
     * opener.allowed first: this is the one point where the switch is asked, whoever calls. Redirects (301, 302, 303,
     * 307, 308) are never left to the JDK, whatever the opener asked for: they are followed here, by hand, at most
     * MAX_HOPS times, and the next address goes through opener.allowed and then opener.open before any connection to
     * it, so what the opener refuses (a "no contact" switch that went on, another scheme or host) is never contacted.
     * Returns the connection of the final answer (its response code is read; the caller disconnects it); a connection
     * of a hop that was left is disconnected here. track (may be null) holds every connection while it is open, so an
     * abort can cut it.
     */
    public static HttpURLConnection request(Opener o, String url, Consumer<HttpURLConnection> setup,
            Set<HttpURLConnection> track) throws IOException {
        return request(o, url, setup, null, track);
    }

    /**
     * {@link #request} where {@code first} (may be null) is applied to the first connection only, never to a
     * redirect hop: a credential (an API key, a token) stays with the address it was given for.
     */
    public static HttpURLConnection request(Opener o, String url, Consumer<HttpURLConnection> setup,
            Consumer<HttpURLConnection> first, Set<HttpURLConnection> track) throws IOException {
        String at = url;
        for (int hop = 0; ; hop++) {
            URL u = new URL(at);
            if (!o.allowed(u)) {
                throw new Refused((hop > 0 ? "redirected off https: " : "https".equals(u.getProtocol()) ? "not allowed: " : "not https: ") + at);
            }
            HttpURLConnection c = o.open(at);
            c.setInstanceFollowRedirects(false);
            if (track != null) track.add(c);
            boolean answered = false;
            try {
                setup.accept(c);
                if (hop == 0 && first != null) first.accept(c);
                int code = c.getResponseCode();
                String loc = c.getHeaderField("Location");
                boolean redirect = code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
                if (!redirect || loc == null || loc.isEmpty()) {
                    answered = true;
                    return c;
                }
                if (hop >= MAX_HOPS) throw new IOException("too many redirects: " + url);
                URL next;
                try {
                    next = new URL(c.getURL(), loc);
                } catch (java.net.MalformedURLException e) {
                    throw new IOException("bad redirect: " + e.getMessage());
                }
                at = next.toString();
            } finally {
                if (!answered) {
                    if (track != null) track.remove(c);
                    c.disconnect();
                }
            }
        }
    }

    /** All of {@code in}, which must not be longer than {@code max}. */
    public static byte[] read(InputStream in, int max) throws IOException {
        byte[] all = in.readNBytes(max + 1);
        if (all.length > max) throw new IOException("larger than " + max + " bytes");
        return all;
    }

    /** Something that asks a server. Its connections are in {@code open} while they are open. */
    public interface Ask<T> {
        T run(Set<HttpURLConnection> open) throws IOException;
    }

    /**
     * Asks on a thread of its own and waits for the answer only as long as it is {@code wanted}: after a stop the connections are cut and
     * {@link Stopped} comes at once, also while a name server or a server says nothing. An answer that comes later is for nobody.
     */
    public static <T> T whileWanted(ThreadFactory threads, BooleanSupplier wanted, Ask<T> ask) throws IOException {
        Set<HttpURLConnection> open = ConcurrentHashMap.newKeySet();
        FutureTask<T> answer = new FutureTask<>(() -> ask.run(open));
        threads.newThread(answer).start();
        while (true) {
            try {
                return answer.get(100, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                if (wanted.getAsBoolean()) continue;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                if (e.getCause() instanceof IOException) throw (IOException) e.getCause();
                throw new IOException(e.getCause());
            }
            for (HttpURLConnection c : open) c.disconnect();
            throw new Stopped();
        }
    }

    /** Stopped by the caller (pause, cancel). */
    public static final class Stopped extends IOException {
        Stopped() { super("stopped"); }
    }
}
