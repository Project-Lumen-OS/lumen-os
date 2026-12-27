// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.ToNumberPolicy;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The HTTP/1.1 of the API: one request read with hard limits, one answer written, then the connection closes. */
public final class Http {
    public static final int MAX_HEAD = 8 * 1024, MAX_BODY = 4 * 1024;
    public static final String JSON = "application/json; charset=utf-8";

    /**
     * It reads as its clients need it: also single quotes and bare words, for the open Home Assistant client sends Python's str(dict). A text that is nested more than 255 deep is refused, for a host of the
     * LAN could otherwise end the process with one. It writes HTML characters as &#92;u00XX and leaves out what has no value.
     */
    private static final Gson GSON = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();

    private Http() {}

    /** The fields of a JSON object, each a name and its value, in the order that the client gets them. */
    public static Map<String, Object> fields(Object... namesAndValues) {
        Map<String, Object> all = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) all.put((String) namesAndValues[i], namesAndValues[i + 1]);
        return all;
    }

    /** An answer in JSON. A map in it is an object, a list or an array a list, and a field without a value is left out. */
    public static Response json(int status, Object body) { return new Response(status, GSON.toJson(body)); }

    /** What a JSON text says: a Map, a List, a String, a Long, a Double, a Boolean, or null. */
    public static Object parse(String text) throws Bad {
        try {
            return GSON.fromJson(text, Object.class);
        } catch (JsonParseException e) {
            throw new Bad(400, "bad_request", "the body is not JSON");
        }
    }

    /**
     * One request: method, path (without the query), the query's fields (decoded, the first of a repeated name), headers
     * by lower-case name, body text.
     */
    public static final class Request {
        public final String method, path;
        public final Map<String, String> query;
        public final Map<String, String> headers;
        public final String body;

        /** {@code target} is the request line's target: the path, then optionally {@code ?} and the query. */
        public Request(String method, String target, Map<String, String> headers, String body) {
            int q = target.indexOf('?');
            this.method = method;
            this.path = q < 0 ? target : target.substring(0, q);
            this.query = q < 0 ? new LinkedHashMap<>() : query(target.substring(q + 1));
            this.headers = headers;
            this.body = body;
        }

        public String header(String name) { return headers.get(name.toLowerCase(Locale.ROOT)); }

        /** The token of {@code Authorization: Bearer TOKEN}, null without one. */
        public String bearer() {
            String a = header("authorization");
            if (a == null || !a.regionMatches(true, 0, "Bearer ", 0, 7)) return null;
            String t = a.substring(7).trim();
            return t.isEmpty() ? null : t;
        }

        /** A field of the query, null when the request has none of that name. */
        public String param(String name) { return query.get(name); }
    }

    /** The fields of a query string ({@code a=1&b=x%20y}): decoded, the first of a repeated name kept. */
    static Map<String, String> query(String q) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String field : q.split("&")) {
            if (field.isEmpty()) continue;
            String[] kv = field.split("=", 2);
            String k = decode(kv[0]), v = kv.length < 2 ? "" : decode(kv[1]);
            if (k != null && v != null) out.putIfAbsent(k, v);
        }
        return out;
    }

    /** %XX and + decoded as UTF-8; null for a broken escape. */
    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** One answer: status, its body and its type, and the header lines it adds (CORS, Location, a page's CSP). */
    public static final class Response {
        public final int status;
        /** The body text, JSON unless {@link #type} names another type; empty for an answer without a body. */
        public final String body;
        /** Content-Type, null for an answer without a body (204, 302). */
        public final String type;
        public final Map<String, String> headers;

        /** A JSON answer. */
        public Response(int status, String json) {
            this(status, JSON, json, new LinkedHashMap<>());
        }

        public Response(int status, String type, String body, Map<String, String> headers) {
            this.status = status;
            this.type = type;
            this.body = body;
            this.headers = headers;
        }

        /** This answer with one more header line (a new answer: answers are values). */
        public Response with(String name, String value) {
            Map<String, String> h = new LinkedHashMap<>(headers);
            h.put(name, value);
            return new Response(status, type, body, h);
        }
    }

    /** A request the server answers with an error at once. */
    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;
        public final int status;
        public final String code;

        public Bad(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }

    /** Reads one request; null when the peer closed before sending anything. */
    public static Request read(InputStream in) throws IOException, Bad {
        String head = head(in);
        if (head == null) return null;
        String[] lines = head.split("\r\n");
        String[] start = lines[0].split(" ");
        if (start.length != 3 || !start[2].startsWith("HTTP/1.")) throw new Bad(400, "bad_request", "not an HTTP/1.x request line");
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int c = lines[i].indexOf(':');
            if (c <= 0) throw new Bad(400, "bad_request", "bad header line");
            headers.put(lines[i].substring(0, c).trim().toLowerCase(Locale.ROOT), lines[i].substring(c + 1).trim());
        }
        if (headers.containsKey("transfer-encoding")) throw new Bad(400, "bad_request", "send the body with Content-Length");
        int length = 0;
        String cl = headers.get("content-length");
        if (cl != null) {
            try {
                length = Integer.parseInt(cl);
            } catch (NumberFormatException e) {
                throw new Bad(400, "bad_request", "bad Content-Length");
            }
            if (length < 0) throw new Bad(400, "bad_request", "bad Content-Length");
            if (length > MAX_BODY) throw new Bad(413, "too_large", "body over " + MAX_BODY + " bytes");
        }
        byte[] body = new byte[length];
        try {
            new DataInputStream(in).readFully(body);
        } catch (EOFException e) {
            throw new Bad(400, "bad_request", "body shorter than Content-Length");
        }
        return new Request(start[0], start[1], headers, new String(body, StandardCharsets.UTF_8));
    }

    /** The head up to the blank line, at most {@link #MAX_HEAD} bytes. */
    private static String head(InputStream in) throws IOException, Bad {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int state = 0;                                    // matched characters of \r\n\r\n
        while (true) {
            int c = in.read();
            if (c < 0) {
                if (b.size() == 0) return null;
                throw new Bad(400, "bad_request", "request ended in its head");
            }
            if (b.size() >= MAX_HEAD) throw new Bad(413, "too_large", "head over " + MAX_HEAD + " bytes");
            b.write(c);
            state = c == '\r' ? (state == 2 ? 3 : 1) : c == '\n' && (state == 1 || state == 3) ? state + 1 : 0;
            if (state == 4) break;
        }
        String s = b.toString(StandardCharsets.ISO_8859_1.name());
        return s.substring(0, s.length() - 4);
    }

    public static void write(OutputStream out, Response r) throws IOException {
        byte[] body = r.body.getBytes(StandardCharsets.UTF_8);
        StringBuilder head = new StringBuilder("HTTP/1.1 ").append(r.status).append(' ').append(reason(r.status)).append("\r\n");
        if (r.type != null) head.append("Content-Type: ").append(r.type).append("\r\n");
        if (r.status != 204) head.append("Content-Length: ").append(body.length).append("\r\n");   // RFC 9110 15.3.5
        head.append("Cache-Control: no-store\r\n");
        for (Map.Entry<String, String> h : r.headers.entrySet()) head.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    static String reason(int status) {
        return switch (status) {
            case 200 -> "OK";
            case 204 -> "No Content";
            case 302 -> "Found";
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 409 -> "Conflict";
            case 413 -> "Payload Too Large";
            case 415 -> "Unsupported Media Type";
            case 429 -> "Too Many Requests";
            case 500 -> "Internal Server Error";
            case 501 -> "Not Implemented";
            case 503 -> "Service Unavailable";
            case 504 -> "Gateway Timeout";
            default -> "Error";
        };
    }
    }
}
