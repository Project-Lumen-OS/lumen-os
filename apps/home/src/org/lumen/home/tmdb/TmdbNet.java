// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.tmdb;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.download.HttpRequest;
import org.lumen.home.App;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;

/**
 * Connections to TMDB (api.themoviedb.org, image.tmdb.org) where the network's DNS hides them (Lumen OS
 * 1.0.5; in Russia both resolve to 127.0.0.1 while the real addresses answer). The system DNS is asked
 * first; when its answer is empty or not a public address ({@link #publicAddress}), DNS over HTTPS is
 * asked ({@link #DOH}: Google with a client subnet, then Cloudflare; their JSON APIs; an answer of
 * loopback, 0.0.0.0 or a private address counts as none), the address kept for {@link #TTL_MS}. The request
 * then goes to that address with the real host name everywhere it matters: TLS SNI, the certificate
 * check (the platform's trust store in the handshake, then its hostname verifier against the real
 * host) and the Host header. A plain HTTP/1.1 GET over that TLS socket, not HttpsURLConnection: Android's
 * connection sets the TLS host name to the URL's host itself after the socket factory, which for an
 * address would drop SNI. No proxy, no mirror: TMDB's own servers. Other hosts, and TMDB where the DNS
 * answers properly, go through HttpURLConnection as before. Worker threads only.
 */
public final class TmdbNet {
    private TmdbNet() {}

    public static final String API_HOST = "api.themoviedb.org", IMAGE_HOST = "image.tmdb.org";
    static final long TTL_MS = 3 * 3600_000L, FAIL_MS = 10 * 60_000L;
    private static final int TIMEOUT_MS = 6000;
    /**
     * DNS over HTTPS, in this order. In Russia TMDB's own name servers answer 127.0.0.1 to Russian
     * resolvers, so plain DoH gets the same; Google with a client subnet
     * outside Russia (193.0.0.0/24, RIPE's own block) gets the real addresses. Cloudflare (no client
     * subnet) for networks where that fails. Only public A records count (a CNAME chain is followed by the
     * answer itself: its A records are read, the CNAMEs skipped).
     */
    public static final String[] DOH = {
            "https://dns.google/resolve?type=A&edns_client_subnet=193.0.0.0/24&name=",
            "https://cloudflare-dns.com/dns-query?type=A&name="};

    /** What was found for a host until {@code until}: "" = the system DNS is fine, null = no address. */
    private record Known(String ip, long until) {}

    private static final Map<String, Known> sHosts = new ConcurrentHashMap<>();

    public static boolean routed(String host) {
        return API_HOST.equalsIgnoreCase(host) || IMAGE_HOST.equalsIgnoreCase(host);
    }

    /** One answer: the status, a redirect's Location, the body (200 only). */
    public static final class Response {
        public int code;
        public String location;
        public String server;   // the Server header (diagnostics)
        public byte[] body;
    }

    /**
     * GET {@code url} with {@code accept}, at most {@code max} bytes of body, no redirects followed (the
     * caller decides). A TMDB host the DNS hides goes to its real address (see the class comment).
     */
    public static Response fetch(String url, String accept, int max) throws IOException {
        URL u = new URL(url);
        String host = u.getHost();
        if ("https".equalsIgnoreCase(u.getProtocol()) && routed(host)) {
            String ip = address(host);
            if (ip == null) throw new IOException("no address for " + host);
            if (!ip.isEmpty()) return via(u, ip, accept, max);
        }
        Response r = system(u, accept, max);
        if (refused(r.code) && "https".equalsIgnoreCase(u.getProtocol()) && routed(host)) {
            // the system's edge refuses this network (seen as 403 from a Russian line): its real address instead
            String ip = dohInstead(host);
            if (ip != null) return via(u, ip, accept, max);
        }
        return r;
    }

    private static Response via(URL u, String ip, String accept, int max) throws IOException {
        String host = u.getHost().toLowerCase(Locale.ROOT);
        Response r = direct(host, ip, u.getPort() > 0 ? u.getPort() : 443, u.getFile().isEmpty() ? "/" : u.getFile(), accept, max);
        if (r.code != 200) Log.w(App.TAG, "tmdb http " + r.code + " " + host + " via " + ip + (r.server != null ? " " + r.server : ""));
        return r;
    }

    /** An answer that says this edge refuses the client (not a missing file): 403, 451. */
    public static boolean refused(int code) {
        return code == 403 || code == 451;
    }

    private static Response system(URL u, String accept, int max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        try {
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", accept);
            Response r = new Response();
            r.code = c.getResponseCode();
            r.location = c.getHeaderField("Location");
            if (r.code == 200) {
                long len = c.getContentLengthLong();
                if (len > max) throw new IOException("answer too large");
                try (InputStream in = c.getInputStream()) {
                    r.body = HttpRequest.read(in, max);
                }
            }
            return r;
        } finally {
            c.disconnect();
        }
    }

    private static final String UA = "Lumen-Home/1.0 (Android TV)";

    /** HTTP/1.1 GET over TLS to {@code ip}, everything else about {@code host}. */
    static Response direct(String host, String ip, int port, String path, String accept, int max) throws IOException {
        byte[] addr = v4(ip);
        if (addr == null) throw new IOException("bad address");
        Socket raw = new Socket();
        SSLSocket s = null;
        try {
            raw.connect(new InetSocketAddress(InetAddress.getByAddress(host, addr), port), TIMEOUT_MS);
            raw.setSoTimeout(TIMEOUT_MS);
            s = (SSLSocket) HttpsURLConnection.getDefaultSSLSocketFactory().createSocket(raw, host, port, true);
            SSLParameters p = s.getSSLParameters();
            p.setServerNames(Collections.singletonList(new SNIHostName(host)));
            s.setSSLParameters(p);
            s.startHandshake(); // the chain against the platform's trust store
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.getSession())) {
                throw new SSLPeerUnverifiedException("certificate is not for " + host);
            }
            OutputStream out = s.getOutputStream();
            String req = "GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nUser-Agent: " + UA + "\r\nAccept: " + accept
                    + "\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return readResponse(new BufferedInputStream(s.getInputStream()), max);
        } finally {
            try {
                if (s != null) s.close();
                else raw.close();
            } catch (IOException e) {
                // the answer is read, or its own error is on the way
            }
        }
    }

    /** Parses an HTTP/1.1 answer: status line, headers, then a body by Content-Length, chunks or to the end. */
    public static Response readResponse(InputStream in, int max) throws IOException {
        Matcher status = STATUS.matcher(line(in));
        if (!status.matches()) throw new IOException("bad status line");
        Response r = new Response();
        r.code = Integer.parseInt(status.group(1));
        Map<String, String> head = new HashMap<>();
        for (String h = line(in); !h.isEmpty(); h = line(in)) {
            int c = h.indexOf(':');
            if (c > 0) head.put(h.substring(0, c).trim().toLowerCase(Locale.ROOT), h.substring(c + 1).trim());
        }
        r.location = head.get("location");
        r.server = head.get("server");
        if (r.code != 200) return r;
        if (head.getOrDefault("transfer-encoding", "").toLowerCase(Locale.ROOT).contains("chunked")) {
            r.body = chunks(in, max);
        } else {
            String length = head.getOrDefault("content-length", "");
            boolean known = length.matches("\\d{1,18}");
            if (known && Long.parseLong(length) > max) throw new IOException("answer too large");
            r.body = known ? exactly(in, Integer.parseInt(length)) : HttpRequest.read(in, max);
        }
        return r;
    }

    private static final Pattern STATUS = Pattern.compile("HTTP/1\\.\\S* (\\d{3})( .*)?");
    private static final Pattern CHUNK = Pattern.compile("\\s*([0-9a-fA-F]{1,7})\\s*(;.*)?");

    private static byte[] chunks(InputStream in, int max) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream(16 * 1024);
        while (true) {
            Matcher size = CHUNK.matcher(line(in));
            if (!size.matches()) throw new IOException("bad chunk");
            int n = Integer.parseInt(size.group(1), 16);
            if (n == 0) return all.toByteArray();
            if (all.size() + n > max) throw new IOException("answer too large");
            all.write(exactly(in, n));
            line(in); // CRLF after the chunk
        }
    }

    private static byte[] exactly(InputStream in, int n) throws IOException {
        byte[] b = in.readNBytes(n);
        if (b.length < n) throw new IOException("answer cut short");
        return b;
    }

    /** One header line (CRLF or LF), at most 8 KB. */
    private static String line(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("header too long");
        }
        if (c < 0 && sb.length() == 0) throw new IOException("connection closed");
        return sb.toString();
    }

    /** "" when the system DNS gives public addresses, else an address from DNS over HTTPS, else null. */
    static String address(String host) {
        long now = SystemClock.elapsedRealtime();
        Known known = sHosts.get(host);
        if (known != null && known.until > now) return known.ip;
        List<byte[]> sys = new ArrayList<>();
        try {
            for (InetAddress a : InetAddress.getAllByName(host)) sys.add(a.getAddress());
        } catch (Throwable ignored) {
            // no answer: DNS over HTTPS below
        }
        String ip = null;
        if (systemUsable(sys)) {
            ip = "";
            Log.i(App.TAG, "tmdb dns " + host + ": system");
        } else {
            ip = viaDoh(host);
            Log.i(App.TAG, "tmdb dns " + host + ": system " + (sys.isEmpty() ? "none" : "not public") + ", doh "
                    + (ip != null ? "ok" : "failed"));
        }
        sHosts.put(host, new Known(ip, now + (ip != null ? TTL_MS : FAIL_MS)));
        return ip;
    }

    /** The system's address refused us: DNS over HTTPS for this host from now on (TTL), or null. */
    static String dohInstead(String host) {
        String ip = viaDoh(host);
        Log.i(App.TAG, "tmdb dns " + host + ": system refused, doh " + (ip != null ? "ok" : "failed"));
        if (ip != null) sHosts.put(host, new Known(ip, SystemClock.elapsedRealtime() + TTL_MS));
        return ip;
    }

    /** The system DNS answer can be used: some addresses, every one of them public. */
    public static boolean systemUsable(List<byte[]> addresses) {
        if (addresses == null || addresses.isEmpty()) return false;
        for (byte[] a : addresses) if (!publicAddress(a)) return false;
        return true;
    }

    /**
     * A public unicast address: not loopback, unspecified (0.0.0.0, ::), private (10/8, 172.16/12,
     * 192.168/16, fc00::/7), shared (100.64/10), link-local, multicast or reserved; what a DNS that hides
     * a host answers is one of those.
     */
    public static boolean publicAddress(byte[] address) {
        InetAddress a;
        try {
            a = InetAddress.getByAddress(address);           // ::ffff:a.b.c.d becomes a.b.c.d
        } catch (UnknownHostException e) {
            return false;                                    // neither 4 nor 16 bytes
        }
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF;
        if (b.length == 16) return (b0 & 0xFE) != 0xFC;      // fc00::/7
        return b0 != 0 && b0 < 240 && !(b0 == 100 && b1 >= 64 && b1 < 128);
    }

    /** What is asked of a DoH answer. Gson fills it in by these names, which Cloudflare and Google share. */
    private static final class Doh {
        List<Row> Answer;
    }

    private static final class Row {
        int type;
        String data;
    }

    private static final int TYPE_A = 1;

    /** The A records of a DoH answer, public ones only. */
    public static List<String> parseDoh(String json) {
        Doh doh;
        try {
            doh = new Gson().fromJson(json, Doh.class);
        } catch (JsonParseException e) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        if (doh != null && doh.Answer != null) for (Row r : doh.Answer) {
            byte[] b = r != null && r.type == TYPE_A && r.data != null ? v4(r.data) : null;
            if (b != null && publicAddress(b)) out.add(r.data);
        }
        return out;
    }

    static byte[] v4(String s) {
        String[] p = s.split("\\.");
        if (p.length != 4) return null;
        byte[] b = new byte[4];
        for (int i = 0; i < 4; i++) {
            int v;
            try {
                v = Integer.parseInt(p[i]);
            } catch (NumberFormatException e) {
                return null;
            }
            if (v < 0 || v > 255) return null;
            b[i] = (byte) v;
        }
        return b;
    }

    /** The first address that a DNS over HTTPS gives, null when none does. */
    private static String viaDoh(String host) {
        for (String doh : DOH) {
            String ip = viaDoh(doh, host);
            if (ip != null) return ip;
        }
        return null;
    }

    private static String viaDoh(String base, String host) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + host).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setRequestProperty("Accept", "application/dns-json");
            if (c.getResponseCode() != 200) return null;
            List<String> ips;
            try (InputStream in = c.getInputStream()) {
                ips = parseDoh(new String(HttpRequest.read(in, 64 * 1024), StandardCharsets.UTF_8));
            }
            return ips.isEmpty() ? null : ips.get(0);
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** GET {@code url} (through {@link #fetch}) as UTF-8 text, at most {@code max} bytes; null unless 200. */
    public static String get(String url, int max) throws IOException {
        Response r = fetch(url, "application/json", max);
        return r.code == 200 && r.body != null ? new String(r.body, StandardCharsets.UTF_8) : null;
    }
}
