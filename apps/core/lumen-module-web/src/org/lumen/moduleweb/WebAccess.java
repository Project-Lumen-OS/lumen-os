// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleweb;

import static org.lumen.netapi.Http.fields;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.netapi.Http;
import org.lumen.netapi.HttpServer;
import org.lumen.netapi.Pairing;

/**
 * The web page of a Store module that a phone or a computer on the LAN opens (the CEC tools and EDID info modules),
 * served by lumen-netapi's HttpServer (LAN peers only, small requests, one per connection):
 * <ul>
 *   <li>the module's own files ({@link Files}, its assets/web) to read with GET: plain names only (letters, digits,
 *       '-', '_', a dot between them), of the types in {@link #TYPES}; anything else is 404, so no path leaves the
 *       folder ("..", "%2e", a leading dot or slash, a backslash);</li>
 *   <li>{@code POST /api/pair} with the code shown on the projector ({"pin":"123456"}): lumen-netapi's Pairing (a
 *       token whose SHA-256 alone is kept, a new code after every pairing, a minute's wait after 5 wrong codes);</li>
 *   <li>every other {@code /api/} path only with {@code Authorization: Bearer <token>} of a paired client (401 before
 *       the module's {@link Api} is asked); {@code DELETE /api/pair} forgets the caller's token.</li>
 * </ul>
 * Every answer carries {@link #CSP} and the other headers of {@link #secure}: the page runs its own scripts only, talks
 * to this server only, and no other site may frame it. The QR code on the module's screen carries the address and the
 * code as a fragment ({@code #pair=CODE}): a browser never sends a fragment, so the code reaches no log.
 */
public final class WebAccess implements HttpServer.Handler {
    public static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; connect-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; "
            + "form-action 'self'";
    /** A file name of the page: segments of letters, digits, '-' and '_' joined by single dots, '/' between them. */
    static final Pattern FILE = Pattern.compile("(?:[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*/)*[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*");
    /** The types the page has; a file of another type is not served. */
    static final Map<String, String> TYPES = new LinkedHashMap<>();

    static {
        TYPES.put("html", "text/html; charset=utf-8");
        TYPES.put("js", "text/javascript; charset=utf-8");
        TYPES.put("css", "text/css; charset=utf-8");
        TYPES.put("svg", "image/svg+xml");
        TYPES.put("txt", "text/plain; charset=utf-8");
        TYPES.put("webmanifest", "application/manifest+json");
        TYPES.put("json", Http.JSON);
    }

    /** The module's page files (assets/web on Android): the text of {@code name}, null when there is none. */
    public interface Files {
        String text(String name);
    }

    /** The module's own /api/ paths, asked only for a paired client. {@code path} is the part after "/api/". */
    public interface Api {
        Http.Response handle(Http.Request r, String path, String client);
    }

    private final Pairing pairing;
    private final Files files;
    private final Api api;
    private final Runnable codeChanged;

    /** {@code codeChanged} runs after a pairing try that changed the code (shown on the projector again). */
    public WebAccess(Pairing pairing, Files files, Api api, Runnable codeChanged) {
        this.pairing = pairing;
        this.files = files;
        this.api = api;
        this.codeChanged = codeChanged == null ? () -> {} : codeChanged;
    }

    @Override public Http.Response handle(Http.Request r) {
        return secure(route(r));
    }

    @Override public Http.Response refuse(int status, String code, String message) {
        return secure(error(status, code, message));
    }

    private Http.Response route(Http.Request r) {
        String path = r.path == null ? "" : r.path;
        if ("OPTIONS".equals(r.method)) {
            return new Http.Response(204, null, "", new LinkedHashMap<>()).with("Allow", "GET, POST, DELETE, OPTIONS");
        }
        if (path.equals("/api/pair")) return pair(r);
        if (path.startsWith("/api/")) {
            String client = client(r);
            if (client == null) return error(401, "unauthorized", "pair with the code shown on the projector")
                    .with("WWW-Authenticate", "Bearer");
            Http.Response a = api.handle(r, path.substring("/api/".length()), client);
            return a != null ? a : error(404, "not_found", "no such path");
        }
        if (!"GET".equals(r.method)) return error(405, "method_not_allowed", "the page is read only");
        String name = path.equals("/") ? "index.html" : path.startsWith("/") ? path.substring(1) : "";
        String type = type(name);
        String text = type == null ? null : files.text(name);
        if (text == null) return error(404, "not_found", "no such file");
        return new Http.Response(200, type, text, new LinkedHashMap<>());
    }

    /** The type of a page file, null when the name is not a plain name of a served type. */
    static String type(String name) {
        if (name == null || !FILE.matcher(name).matches()) return null;
        int dot = name.lastIndexOf('.');
        return dot < 0 ? null : TYPES.get(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private Http.Response pair(Http.Request r) {
        if ("DELETE".equals(r.method)) {
            String token = bearer(r);
            if (token == null || pairing.client(token) == null) return error(401, "unauthorized", "not paired");
            pairing.forget(token);
            return Http.json(200, fields("forgotten", true));
        }
        if (!"POST".equals(r.method)) return error(405, "method_not_allowed", "POST the code");
        Map<String, Object> body = object(r.body);
        Object pin = body == null ? null : body.get("pin");
        if (!(pin instanceof String) || !((String) pin).matches("[0-9]{6}")) {
            return error(400, "bad_request", "{\"pin\":\"<the 6 digits shown on the projector>\"}");
        }
        Object name = body.get("client");
        String client = name instanceof String && !((String) name).trim().isEmpty() ? ((String) name).trim() : "browser";
        if (client.length() > 64) client = client.substring(0, 64);
        Pairing.Paired p = pairing.pair((String) pin, client);
        codeChanged.run();                                   // a pairing or the 5th miss gives a new code: show it
        switch (p.kind) {
            case TOKEN: return Http.json(200, fields("token", p.token));
            case LOCKED: return error(429, "too_many_attempts", "wait a minute, then use the new code");
            default: return error(401, "wrong_pin", "use the code shown on the projector");
        }
    }

    /** The paired client of the request's bearer token, null without one. */
    String client(Http.Request r) {
        String token = bearer(r);
        return token == null ? null : pairing.client(token);
    }

    static String bearer(Http.Request r) {
        String a = r.header("Authorization");
        if (a == null || !a.regionMatches(true, 0, "Bearer ", 0, 7)) return null;
        String t = a.substring(7).trim();
        return t.isEmpty() ? null : t;
    }

    /** Every answer: only this server's scripts and calls, no framing, no type guessing, no referrer. */
    static Http.Response secure(Http.Response r) {
        return r.with("Content-Security-Policy", CSP)
                .with("X-Content-Type-Options", "nosniff")
                .with("X-Frame-Options", "DENY")
                .with("Referrer-Policy", "no-referrer")
                .with("Cross-Origin-Opener-Policy", "same-origin")
                .with("Cross-Origin-Resource-Policy", "same-origin");
    }

    public static Http.Response error(int status, String code, String message) {
        return Http.json(status, fields("error", fields("code", code, "message", message)));
    }

    /** The JSON object of a request body, null when the body is not one. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(String body) {
        try {
            return Http.parse(body) instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
        } catch (Http.Bad e) {
            return null;
        }
    }

    /**
     * An answer of Lumen Core as the page's answer: 200 with its fields; 409 when Core refused (its reason); 501 when
     * this unit's Core has no such capability (an older Core, or a family without it: the page hides the action); 403
     * when Core does not trust the module; 502 when Core did not answer.
     */
    public static Http.Response core(Map<String, Object> r) {
        if (r == null) return error(502, "no_core", "Lumen Core did not answer");
        if (Boolean.TRUE.equals(r.get(CoreProtocol.KEY_REFUSED))) {
            return error(409, "refused", String.valueOf(r.get(CoreProtocol.KEY_REASON)));
        }
        if (Boolean.TRUE.equals(r.get(CoreProtocol.KEY_OK))) {
            Map<String, Object> said = values(r);
            said.remove(CoreProtocol.KEY_OK);
            return Http.json(200, said);
        }
        Object e = r.get(CoreProtocol.KEY_ERROR);
        if (CoreProtocol.ERR_UNKNOWN_OP.equals(e)) {
            return error(501, "no_capability", "this projector's Lumen Core does not offer it (Core API 8 or newer)");
        }
        if (CoreProtocol.ERR_DENIED.equals(e)) return error(403, "denied", "Lumen Core does not trust this module");
        return error(502, "core_error", String.valueOf(e));
    }

    /** What an answer of Lumen Core says for a page: its texts, numbers, yes and no, and the arrays of texts and numbers, by their names. */
    public static Map<String, Object> values(Map<String, Object> core) {
        Map<String, Object> out = new TreeMap<>();
        if (core != null) core.forEach((name, v) -> {
            if (v instanceof String || v instanceof Boolean || v instanceof Integer || v instanceof Long || v instanceof String[] || v instanceof int[]) out.put(name, v);
        });
        return out;
    }
}
