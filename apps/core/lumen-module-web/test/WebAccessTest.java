// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleweb;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.lumen.netapi.Http;
import org.lumen.netapi.HttpServer;
import org.lumen.netapi.Pairing;

/**
 * WebAccess without Android: the page's files open and nothing else of the disk (path tricks), every /api/ path only
 * for a paired token (auth_guard), pairing by the projector's code with lumen-netapi's limits, the security headers on
 * every answer, and the same through a real socket of HttpServer.
 */
public final class WebAccessTest {
    static int checks, failures;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + what);
        }
    }

    static final Map<String, String> FILES = new HashMap<>();

    static {
        FILES.put("index.html", "<!doctype html><title>t</title>");
        FILES.put("js/app.js", "console.log(1)");
        FILES.put("css/style.css", "body{}");
        FILES.put("icons/icon.svg", "<svg/>");
        FILES.put("samples/sample-frames.txt", "RX 0F 83");
        FILES.put("secret.bin", "nope");
        FILES.put("server.py", "nope");
    }

    static final AtomicLong NOW = new AtomicLong(1_000_000);

    /**
     * A loader as forgiving as a file system or an asset manager: decodes %XX, takes backslashes for slashes, folds
     * "." and "..", drops what follows ';', '#' or a NUL. WebAccess must never hand it such a name (path_guard).
     */
    static String naive(String name) {
        String n;
        try {
            n = java.net.URLDecoder.decode(name, "UTF-8");
        } catch (Exception e) {
            n = name;
        }
        n = n.replace('\\', '/');
        for (char c : new char[] {';', '#', '\0'}) {
            int cut = n.indexOf(c);
            if (cut >= 0) n = n.substring(0, cut);
        }
        java.util.Deque<String> parts = new java.util.ArrayDeque<>();
        for (String p : n.split("/")) {
            p = p.trim();
            if (p.isEmpty() || p.equals(".")) continue;
            if (p.equals("..")) {
                parts.pollLast();
                continue;
            }
            parts.add(p);
        }
        String key = String.join("/", parts);
        while (key.endsWith(".")) key = key.substring(0, key.length() - 1);
        if (key.startsWith(".")) key = key.substring(1);
        return FILES.get(key);
    }
    static final Map<String, String> STORE = new HashMap<>();
    static final Pairing PAIRING = new Pairing(new Pairing.Store() {
        @Override public String get(String key) { return STORE.get(key); }

        @Override public void put(String key, String value) { STORE.put(key, value); }
    }, new SecureRandom(), NOW::get);
    static final List<String> API_CALLS = new ArrayList<>();
    static final AtomicInteger CODE_SHOWN = new AtomicInteger();
    static final WebAccess WEB = new WebAccess(PAIRING, WebAccessTest::naive, (r, path, client) -> {
        API_CALLS.add(r.method + " " + path + " " + client);
        return path.equals("x") ? new Http.Response(200, "{\"x\":1}") : null;
    }, CODE_SHOWN::incrementAndGet);

    static Http.Response req(String method, String target, String body, String... headers) {
        Map<String, String> h = new LinkedHashMap<>();
        for (int k = 0; k + 1 < headers.length; k += 2) h.put(headers[k].toLowerCase(java.util.Locale.ROOT), headers[k + 1]);
        return WEB.handle(new Http.Request(method, target, h, body == null ? "" : body));
    }

    static String token() {
        Http.Response r = req("POST", "/api/pair", "{\"pin\":\"" + PAIRING.pin() + "\",\"client\":\"test\"}");
        Map<String, Object> o = WebAccess.object(r.body);
        return o == null ? null : (String) o.get("token");
    }

    static boolean secured(Http.Response r) {
        return WebAccess.CSP.equals(r.headers.get("Content-Security-Policy"))
                && "nosniff".equals(r.headers.get("X-Content-Type-Options"))
                && "DENY".equals(r.headers.get("X-Frame-Options"))
                && "no-referrer".equals(r.headers.get("Referrer-Policy"));
    }

    public static void main(String[] args) throws Exception {
        // the page's files
        Http.Response index = req("GET", "/", null);
        check("index served", index.status == 200 && index.body.startsWith("<!doctype") && index.type.startsWith("text/html"));
        check("index secured", secured(index));
        check("js type", req("GET", "/js/app.js", null).type.startsWith("text/javascript"));
        check("css type", req("GET", "/css/style.css", null).type.startsWith("text/css"));
        check("svg type", "image/svg+xml".equals(req("GET", "/icons/icon.svg", null).type));
        check("txt with a query", req("GET", "/samples/sample-frames.txt?x=1", null).status == 200);
        check("no such file", req("GET", "/nope.js", null).status == 404);
        check("csp has no inline script", !WebAccess.CSP.contains("script-src 'self' 'unsafe-inline'")
                && WebAccess.CSP.contains("frame-ancestors 'none'") && WebAccess.CSP.contains("connect-src 'self'"));
        // path tricks: nothing outside the page's plain names, nothing of another type
        String[] tricks = {"/../index.html", "/js/../index.html", "/%2e%2e/index.html", "/js/%2e%2e/app.js", "/.index.html",
            "//index.html", "/js//app.js", "/js\\app.js", "/index.html/", "/index.html.", "/ index.html", "/secret.bin",
            "/server.py", "/index", "/js/app.js%00.css", "/..", "/./index.html", "/js/./app.js", "/C:/x.js",
            "/index.html;x.js", "/~/x.js", "/js/app.js#x"};
        for (String t : tricks) {
            Http.Response r = req("GET", t, null);
            check("trick " + t + " -> 404", r.status == 404 && secured(r));
        }
        check("type of no name", WebAccess.type(null) == null && WebAccess.type("") == null);
        check("files only by GET", req("PUT", "/index.html", "x").status == 405 && req("POST", "/js/app.js", "x").status == 405
                && req("DELETE", "/index.html", null).status == 405);
        check("options", req("OPTIONS", "/api/x", null).status == 204);

        // auth_guard: every /api/ path needs a paired token, asked before the module's api
        Http.Response no = req("GET", "/api/x", null);
        check("api without a token -> 401", no.status == 401 && "Bearer".equals(no.headers.get("WWW-Authenticate")) && secured(no));
        check("api with an unknown token -> 401", req("GET", "/api/x", null, "Authorization", "Bearer abc").status == 401);
        check("api with a basic header -> 401", req("GET", "/api/x", null, "Authorization", "Basic abc").status == 401);
        check("api with an empty bearer -> 401", req("GET", "/api/x", null, "Authorization", "Bearer ").status == 401);
        check("api in the query is not a token", req("GET", "/api/x?token=abc", null).status == 401);
        check("the module api was not asked", API_CALLS.isEmpty());

        // pairing
        int shown = CODE_SHOWN.get();
        check("pair without a code -> 400", req("POST", "/api/pair", "{}").status == 400);
        check("pair with junk -> 400", req("POST", "/api/pair", "pin=123456").status == 400);
        check("pair by GET -> 405", req("GET", "/api/pair", null).status == 405);
        String pin = PAIRING.pin();
        String wrong = pin.equals("000000") ? "111111" : "000000";
        check("wrong code -> 401", req("POST", "/api/pair", "{\"pin\":\"" + wrong + "\"}").status == 401);
        String t = token();
        check("right code -> token", t != null && t.length() > 20);
        check("the code changes after a pairing", !pin.equals(PAIRING.pin()));
        check("the screen shows the new code", CODE_SHOWN.get() > shown);
        Http.Response ok = req("GET", "/api/x", null, "Authorization", "Bearer " + t);
        check("api with the token", ok.status == 200 && "{\"x\":1}".equals(ok.body) && secured(ok));
        check("the module api got the client", API_CALLS.size() == 1 && API_CALLS.get(0).equals("GET x test"));
        check("unknown api path -> 404", req("GET", "/api/y", null, "Authorization", "Bearer " + t).status == 404);
        check("lower-case bearer", req("GET", "/api/x", null, "Authorization", "bearer " + t).status == 200);
        for (int k = 0; k < Pairing.MAX_TRIES; k++) req("POST", "/api/pair", "{\"pin\":\"" + (PAIRING.pin().equals("000000") ? "111111" : "000000") + "\"}");
        Http.Response locked = req("POST", "/api/pair", "{\"pin\":\"" + PAIRING.pin() + "\"}");
        check("after 5 wrong codes even the right one waits -> 429", locked.status == 429 && secured(locked));
        NOW.addAndGet(Pairing.LOCK_MS);
        String t2 = token();
        check("after the wait the code pairs", t2 != null);
        check("forget by DELETE", req("DELETE", "/api/pair", null, "Authorization", "Bearer " + t2).status == 200
                && req("GET", "/api/x", null, "Authorization", "Bearer " + t2).status == 401);
        check("forget without a token -> 401", req("DELETE", "/api/pair", null).status == 401);
        PAIRING.reset();
        check("the row off forgets every client", req("GET", "/api/x", null, "Authorization", "Bearer " + t).status == 401);

        // Core answers as JSON
        Map<String, Object> core = new LinkedHashMap<>();
        core.put("b", true);
        core.put("a", new int[] {1, 2});
        core.put("c", new String[] {"x\"y"});
        core.put("d", 7L);
        core.put("skip", new Object());
        check("core json", WebAccess.json(core).toString().equals("{\"a\":[1,2],\"b\":true,\"c\":[\"x\\\"y\"],\"d\":7}"));

        // through a real socket: refused requests get the same headers
        HttpServer server = new HttpServer(WEB, 0, (w, e) -> {});
        if (server.start()) {
            try {
                String big = "GET /" + "a".repeat(Http.MAX_HEAD + 10) + " HTTP/1.1\r\nHost: x\r\n\r\n";
                String answer = raw(server.localPort(), big);
                check("an oversized request is refused with the headers", answer.startsWith("HTTP/1.1 4")
                        && answer.contains("Content-Security-Policy: " + WebAccess.CSP));
                String get = raw(server.localPort(), "GET /api/x HTTP/1.1\r\nHost: x\r\n\r\n");
                check("socket api without a token -> 401", get.startsWith("HTTP/1.1 401"));
            } finally {
                server.stop();
            }
        }
        System.out.println("WebAccessTest: " + checks + " checks, " + failures + " failures");
        if (failures > 0) System.exit(1);
    }

    static String raw(int port, String request) throws Exception {
        try (Socket s = new Socket(InetAddress.getLoopbackAddress(), port)) {
            s.setSoTimeout(5_000);
            OutputStream o = s.getOutputStream();
            o.write(request.getBytes(StandardCharsets.ISO_8859_1));
            o.flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            try {
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            } catch (java.io.IOException closed) {
                // the server closed after its answer
            }
            return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
        }
    }
}
