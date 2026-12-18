// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmireport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;

import org.lumen.control.vcontrol.Json;
import org.lumen.privacy.LumenServers;

/**
 * The one send of an HDMI report: the body of {@link HdmiReport#json} (the user's press, never by itself), gzip, one
 * POST to Lumen's report server ({@link #URL}, docs/privacy/endpoints.tsv), no other header that names the projector
 * (no install id, no cookie). Refused before any connection while "No contact with Lumen servers" is on. The server
 * answers 201 {"code": "LH-XXXXXX", "token": ..., "link": ...}: the code names the report, the token (a secret only
 * this answer carries; the server keeps its SHA-256) lets the Telegram bot tell its sender the status, the link opens
 * the bot with it.
 */
public final class Upload {
    private Upload() {}

    public static final String URL = LumenServers.STATS + "hdmi";
    public static final int TIMEOUT_MS = 20_000, MAX_ANSWER = 4096;
    /** The server's caps of a body (lumen_reports.HDMI_MAX_GZIP, HDMI_MAX_JSON). */
    public static final int MAX_GZIP = 32 * 1024, MAX_JSON = 96 * 1024;
    public static final Pattern CODE = Pattern.compile("LH-[0-9A-HJKMNP-TV-Z]{6}");
    public static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{22,43}");
    public static final String LINK_PREFIX = "https://t.me/";

    /** Why a send did not happen: NO_CONTACT, TOO_BIG, NETWORK, BUSY (429), REFUSED (4xx), SERVER (5xx), ANSWER. */
    public static final class Failure extends Exception {
        public static final String NO_CONTACT = "no_contact", TOO_BIG = "too_big", NETWORK = "network", BUSY = "busy",
                REFUSED = "refused", SERVER = "server", ANSWER = "answer";
        public final String why;

        public Failure(String why, String detail) {
            super(why + (detail == null ? "" : ": " + detail));
            this.why = why;
        }
    }

    /** The server's answer: the report's code, the status token and the bot link ("" when the server gave none). */
    public static final class Result {
        public final String code, token, link;

        Result(String code, String token, String link) {
            this.code = code;
            this.token = token;
            this.link = link;
        }
    }

    /** Sends {@code json} to {@code url}; {@code noContact}: the switch "No contact with Lumen servers" is on. */
    public static Result send(String url, String json, boolean noContact) throws Failure {
        if (!LumenServers.allowed(url, noContact)) throw new Failure(Failure.NO_CONTACT, null);
        byte[] raw = json.getBytes(StandardCharsets.UTF_8);
        if (raw.length > MAX_JSON) throw new Failure(Failure.TOO_BIG, raw.length + " bytes");
        byte[] body = gzip(raw);
        if (body.length > MAX_GZIP) throw new Failure(Failure.TOO_BIG, body.length + " bytes gzip");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Content-Encoding", "gzip");
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream o = c.getOutputStream()) {
                o.write(body);
            }
            int status = c.getResponseCode();
            if (status == 429) throw new Failure(Failure.BUSY, null);
            if (status >= 400 && status < 500) throw new Failure(Failure.REFUSED, Integer.toString(status));
            if (status != 201) throw new Failure(Failure.SERVER, Integer.toString(status));
            return answer(read(c.getInputStream()));
        } catch (IOException e) {
            throw new Failure(Failure.NETWORK, e.getClass().getSimpleName());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** The server's 201 body as a Result: a code, a token and a link that holds that token (or none). */
    @SuppressWarnings("unchecked")
    static Result answer(String text) throws Failure {
        Object v;
        try {
            v = Json.parse(text);
        } catch (Json.BadJson e) {
            throw new Failure(Failure.ANSWER, "not JSON");
        }
        if (!(v instanceof Map)) throw new Failure(Failure.ANSWER, "not an object");
        Map<String, Object> m = (Map<String, Object>) v;
        Object code = m.get("code"), token = m.get("token"), link = m.get("link");
        if (!(code instanceof String) || !CODE.matcher((String) code).matches()) throw new Failure(Failure.ANSWER, "code");
        if (!(token instanceof String) || !TOKEN.matcher((String) token).matches()) throw new Failure(Failure.ANSWER, "token");
        String l = link instanceof String ? (String) link : "";
        if (!l.startsWith(LINK_PREFIX) || !l.endsWith("=h_" + token) || l.length() > 200) l = "";
        return new Result((String) code, (String) token, l);
    }

    static byte[] gzip(byte[] raw) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(b)) {
            z.write(raw);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return b.toByteArray();
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        try (InputStream i = in) {
            while ((n = i.read(buf)) > 0) {
                b.write(buf, 0, n);
                if (b.size() > MAX_ANSWER) throw new IOException("answer too long");
            }
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
