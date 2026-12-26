// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.lumen.control.utils.LanAddress;

/**
 * The API's socket: HTTP on one TCP port, one request per connection, LAN peers only (any other peer is closed with no
 * answer), at most {@link #MAX_CONNECTIONS} at once, each on its own daemon thread.
 */
public final class HttpServer {
    public static final int PORT = 8070;
    static final int MAX_CONNECTIONS = 8;
    static final int READ_TIMEOUT_MS = 10_000;
    /** How long {@link #stop} waits for the accept thread to leave accept() (it holds the port until then). */
    static final int STOP_WAIT_MS = 1_000;
    private final int readTimeoutMs;

    /** Where the server writes what goes wrong (a log on Android, nothing in tests). */
    public interface Log {
        void warn(String what, Throwable t);
    }

    /**
     * What answers the requests: the network API's Router, or a Store module's own web page (lumen-module-web
     * WebAccess: the CEC tools and EDID info modules), so every Lumen HTTP port has this one server.
     */
    public interface Handler {
        Http.Response handle(Http.Request r);

        /** The answer to a request that could not be read (too large, malformed, too slow). */
        Http.Response refuse(int status, String code, String message);
    }

    private final Handler router;
    private final int port;
    private final Log log;
    final Predicate<InetAddress> lan;
    private final AtomicInteger open = new AtomicInteger();
    /** The bound port, null while stopped. */
    volatile ServerSocket socket;
    Thread acceptor;
    private boolean ended;

    public HttpServer(Handler router, int port, Log log) {
        this(router, port, log, LanAddress::isLan, READ_TIMEOUT_MS);
    }

    HttpServer(Handler router, int port, Log log, Predicate<InetAddress> lan, int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
        this.router = router;
        this.port = port;
        this.log = log;
        this.lan = lan;
    }

    /**
     * Binds and starts accepting; false when the port is taken (the API then stays off), and after {@link #stop}: whoever starts it on another
     * thread may come too late, and a port that opens then would stay open with the row switched off.
     */
    public synchronized boolean start() {
        if (ended) return false;
        if (socket != null) return true;
        try {
            ServerSocket s = new ServerSocket();
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(port));
            socket = s;
        } catch (IOException e) {
            log.warn("port " + port, e);
            return false;
        }
        ServerSocket s = socket;
        acceptor = thread("netapi-accept", () -> accept(s));
        return true;
    }

    /**
     * Closes the port and returns once it is free. A thread blocked in accept() keeps the listening socket open in the
     * kernel until it wakes, so a start right after a bare close (the menu row off and on again) could find the port
     * still taken and leave the API off.
     */
    public synchronized void stop() {
        ServerSocket s = socket;
        Thread t = acceptor;
        ended = true;
        socket = null;
        acceptor = null;
        if (s == null) return;
        try {
            s.close();
        } catch (IOException ignored) {
            // closing
        }
        if (t == null || t == Thread.currentThread()) return;
        try {
            t.join(STOP_WAIT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public boolean running() { return socket != null; }

    /** The bound port (the real one when started on port 0 in tests), -1 when stopped. */
    public int localPort() {
        ServerSocket s = socket;
        return s == null ? -1 : s.getLocalPort();
    }

    private void accept(ServerSocket s) {
        while (socket == s) {
            Socket c;
            try {
                c = s.accept();
            } catch (IOException e) {
                if (socket == s) log.warn("accept", e);
                return;
            }
            if (!lan.test(c.getInetAddress())) {
                close(c);
                continue;
            }
            if (open.incrementAndGet() > MAX_CONNECTIONS) {
                open.decrementAndGet();
                close(c);
                continue;
            }
            thread("netapi-conn", () -> {
                try {
                    serve(c);
                } finally {
                    open.decrementAndGet();
                    close(c);
                }
            });
        }
    }

    private void serve(Socket c) {
        try {
            c.setSoTimeout(readTimeoutMs);
            Http.Response r;
            try {
                Http.Request q = Http.read(c.getInputStream());
                if (q == null) return;
                r = router.handle(q);
            } catch (Http.Bad b) {
                r = router.refuse(b.status, b.code, b.getMessage());
            }
            Http.write(c.getOutputStream(), r);
        } catch (SocketTimeoutException e) {
            // a peer that sends nothing in time gets nothing
        } catch (IOException e) {
            log.warn("connection", e);
        }
    }

    private static void close(Socket c) {
        try {
            c.close();
        } catch (IOException ignored) {
            // gone already
        }
    }

    private static Thread thread(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
        return t;
    }
}
