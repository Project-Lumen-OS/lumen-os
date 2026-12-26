// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;
import org.lumen.report.ReportProbe;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The real senders of the projector apps and the updater against a counting transport: the statistics
 * ping of StatsClient.maybeSend (its own thread, the real Post) and one automatic report of each kind through the real
 * ReportSender queue and upload. Both go to https://127.0.0.1 on a local port whose every accepted connection counts as
 * a send (the TLS handshake then fails: nothing is taken, nothing leaves the host).
 */
final class RealSenders implements AutoCloseable {
    private final ServerSocket server;
    private final AtomicInteger connections = new AtomicInteger();

    RealSenders() throws IOException {
        server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    connections.incrementAndGet();
                } catch (IOException e) {
                    // closed
                }
            }
        }, "counting transport");
        t.setDaemon(true);
        t.start();
    }

    /** The transport's addresses in the senders' own sources, the end of the first-run setup. */
    void install() {
        String base = "https://127.0.0.1:" + server.getLocalPort();
        Ping.URLS[0] = base + "/lumen/v1/ping";
        SystemProperties.VALUES.put("persist.lumen.report.url", base + "/report");
        for (String flag : new String[] {Settings.Secure.USER_SETUP_COMPLETE, Settings.Secure.TV_USER_SETUP_COMPLETE}) Settings.Secure.VALUES.put(flag, "1");
    }

    /**
     * App C's statistics ping and its automatic reports (crash, ANR, boot), each sent on its own: "ping=N crash=N anr=N
     * boot=N", the connections each made.
     */
    String send(Context c) throws Exception {
        install();
        StringBuilder out = new StringBuilder();
        int before = connections.get();
        StatsClient.maybeSend(c, new Fresh(), new Release("1.0.10", 1001099, "B1"), false);
        for (Thread t : Thread.getAllStackTraces().keySet()) if ("lumen-stats".equals(t.getName())) t.join(30_000);
        out.append("ping=").append(settle(before));
        for (String kind : ReportProbe.AUTOMATIC) {
            before = connections.get();
            ReportProbe.enqueue(c, kind);
            ReportProbe.sendDue(c);
            out.append(' ').append(kind).append('=').append(settle(before));
        }
        return out.toString();
    }

    /** The connections since BEFORE, once the accept thread has counted the last one. */
    private int settle(int before) throws InterruptedException {
        int n = -1;
        for (int i = 0; i < 20 && n != connections.get(); i++) {
            n = connections.get();
            Thread.sleep(25);
        }
        return connections.get() - before;
    }

    @Override public void close() throws IOException {
        server.close();
    }

    /** A host before its first send: every send is due. */
    private static final class Fresh implements StatsState {
        public String id() { return "0123456789abcdef0123456789abcdef"; }
        public String sentDay() { return ""; }
        public int sentVc() { return 0; }
        public String sentVersion() { return ""; }
        public int sentBoot() { return -1; }
        public long lastTry() { return 0; }
        public void setTry(long t) {}
        public void setSent(String day, int vc, String version, int boot) {}
        public String methodBuild() { return ""; }
        public String method() { return ""; }
    }
}
