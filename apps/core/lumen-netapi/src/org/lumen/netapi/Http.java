// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The HTTP/1.1 of the API: one request read with hard limits, one JSON answer written, then the connection closes. */
public final class Http {
    public static final int MAX_HEAD = 8 * 1024, MAX_BODY = 4 * 1024;

    private Http() {}

    /** One request: method, path (no query), headers by lower-case name, body text. */
    public static final class Request {
        public final String method, path;
        public final Map<String, String> headers;
        public final String body;

        public Request(String method, String path, Map<String, String> headers, String body) {
            this.method = method;
            this.path = path;
            this.headers = headers;
            this.body = body;
        }

        public String header(String name) { return headers.get(name.toLowerCase(Locale.ROOT)); }
    }

    /** One answer: status and a JSON body. */
    public static final class Response {
        public final int status;
        public final String json;

        public Response(int status, String json) {
            this.status = status;
            this.json = json;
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
        int got = 0;
        while (got < length) {
            int n = in.read(body, got, length - got);
            if (n < 0) throw new Bad(400, "bad_request", "body shorter than Content-Length");
            got += n;
        }
        String target = start[1];
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        return new Request(start[0], path, headers, new String(body, StandardCharsets.UTF_8));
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
        byte[] body = r.json.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + r.status + " " + reason(r.status) + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    static String reason(int status) {
        switch (status) {
            case 200: return "OK";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 409: return "Conflict";
            case 413: return "Payload Too Large";
            case 415: return "Unsupported Media Type";
            case 429: return "Too Many Requests";
            case 500: return "Internal Server Error";
            case 501: return "Not Implemented";
            case 503: return "Service Unavailable";
            case 504: return "Gateway Timeout";
            default: return "Error";
        }
    }
}
