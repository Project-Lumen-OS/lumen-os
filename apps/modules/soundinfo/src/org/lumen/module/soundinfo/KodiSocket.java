// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * Kodi's JSON-RPC over TCP on this device only (127.0.0.1:{@link Kodi#PORT}): one connection kept open, one request
 * at a time; Kodi's own notifications on the same connection are passed over until the answer with the request's id
 * comes. A silent Kodi costs at most {@link #ANSWER_MS}.
 */
final class KodiSocket implements Kodi.Wire, java.io.Closeable {
    static final int CONNECT_MS = 300, ANSWER_MS = 400;
    private static final int MAX_ANSWER = 256 * 1024;
    private Socket socket;
    private Reader in;
    private OutputStream out;

    @Override public synchronized String call(String request) {
        try {
            if (socket == null) {
                Socket s = new Socket();
                s.connect(new InetSocketAddress("127.0.0.1", Kodi.PORT), CONNECT_MS);
                s.setSoTimeout(ANSWER_MS);
                socket = s;
                in = new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8);
                out = s.getOutputStream();
            }
            out.write(request.getBytes(StandardCharsets.UTF_8));
            out.flush();
            String id = idOf(request);
            StringBuilder b = new StringBuilder();
            long until = System.currentTimeMillis() + ANSWER_MS;
            char[] buf = new char[4096];
            while (System.currentTimeMillis() < until && b.length() < MAX_ANSWER) {
                int end;
                while ((end = objectEnd(b, 0)) > 0) {
                    String one = b.substring(0, end).trim();
                    b.delete(0, end);
                    if (id != null && id.equals(idOf(one))) return one;
                }
                int n = in.read(buf);
                if (n < 0) break;
                b.append(buf, 0, n);
            }
            close();
            return null;
        } catch (SocketTimeoutException e) {
            close();
            return null;
        } catch (IOException | RuntimeException e) {
            close();
            return null;
        }
    }

    /** The "id" of one JSON-RPC message as text, null when it has none. */
    static String idOf(String json) {
        Object v = Kodi.at(Kodi.parse(json), "id");
        return v == null ? null : v.toString();
    }

    /** The end of the first whole JSON object or array in {@code s} from {@code from} (strings respected), or -1. */
    static int objectEnd(CharSequence s, int from) {
        int depth = 0;
        boolean str = false, esc = false;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (str) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') str = false;
                continue;
            }
            if (c == '"') str = true;
            else if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') {
                depth--;
                if (depth == 0) return i + 1;
                if (depth < 0) return -1;
            }
        }
        return -1;
    }

    @Override public synchronized void close() {
        try {
            if (socket != null) socket.close();
        } catch (IOException e) {
            // closed either way
        }
        socket = null;
        in = null;
        out = null;
    }
}
