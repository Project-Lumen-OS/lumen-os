// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

import static org.lumen.xgimi.phone.Say.eq;
import static org.lumen.xgimi.phone.Say.yes;

import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.lumen.control.ControlSink;

/** The sockets of the phone remote, end to end on loopback. */
final class VcontrolServerTest {
    private FakeSink sink;
    private Vcontrol remote;

    private void projector(String model) {
        sink = new FakeSink();
        remote = new Vcontrol(VcontrolModels.of(model), new FakeFacts(), sink);
    }

    /** The sockets end to end on loopback: UDP discovery answered to the phone port, TCP framed connect. */
    @Test void answersOverUdpAndTcp() throws Exception {
        int phonePort;
        try (DatagramSocket phone = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            phonePort = phone.getLocalPort();
            Endpoints e = new Endpoints(freeUdp(), freeUdp(), phonePort, freeTcp());
            projector("G0130");
            VcontrolServer s = new VcontrolServer(remote, e, (what, t) -> { });
            s.start();
            try {
                eq("tcp up on its port", Integer.valueOf(e.tcp()), s.tcpPort());
                phone.setSoTimeout(60_000);
                String d;
                try (DatagramSocket other = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
                    send(other, e.discovery(), "{\"action\":9998,\"msgid\":\"1\",\"appid\":\"1\"}");
                    d = receive(phone);
                }
                yes("udp discovery answered", d.startsWith("{\"action\":9999,") && d.contains("\"device\":\"goat_elegant\""));
                yes("udp answer names the phone and the TCP port", d.contains("\"phoneIp\":\"127.0.0.1\",\"port\":" + e.tcp() + "}"));
                send(phone, e.commands(), "{\"action\":20000,\"controlCmd\":{\"mode\":0,\"type\":5}}");
                send(phone, e.commands(), "{\"action\":10002,\"msgid\":\"4\"}");
                yes("udp heartbeat answered", receive(phone).startsWith("{\"action\":10003,"));
                eq("udp key ran", "REMOTE_KEY OK CLICK", sink.all());
                try (Socket c = new Socket(InetAddress.getLoopbackAddress(), e.tcp())) {
                    c.setSoTimeout(60_000);
                    OutputStream out = c.getOutputStream();
                    out.write(new byte[] {9, 9, 9});
                    out.write(Frame.encode("{\"action\":10000,\"msgid\":\"2\"}"));
                    out.flush();
                    String r = Frame.read(c.getInputStream());
                    yes("tcp connect answered", r != null && r.startsWith("{\"action\":10001,"));
                    yes("tcp answer is agreement 1", r != null && r.contains("\"agreementType\":1,"));
                    yes("tcp answer names the connection", r != null && r.contains("\"ipaddress\":\"/127.0.0.1:" + c.getLocalPort() + "\""));
                    out.write(Frame.encode("not json"));
                    out.write(Frame.encode("{\"action\":10002,\"msgid\":\"3\"}"));
                    out.flush();
                    String h = Frame.read(c.getInputStream());
                    yes("tcp survives a bad message", h != null && h.startsWith("{\"action\":10003,"));
                    out.write(Frame.encode("{\"action\":10002,\"x\":" + "[".repeat(300000) + "}"));
                    out.write(Frame.encode("{\"action\":10002,\"msgid\":\"5\"}"));
                    out.flush();
                    String deep = Frame.read(c.getInputStream());
                    yes("tcp survives a deep message", deep != null && deep.contains("\"msgid\":\"5\""));
                }
                send(phone, e.commands(), "{\"action\":10002,\"x\":" + "[".repeat(8000) + "}");
                send(phone, e.commands(), "{\"action\":10002,\"msgid\":\"6\"}");
                yes("udp survives a deep message", receive(phone).contains("\"msgid\":\"6\""));
            } finally {
                s.stop();
            }
            eq("tcp down after stop", null, s.tcpPort());
        }
    }

    /** At most MAX_CONNECTIONS phones on TCP at once; a closed one frees its place. */
    @Test void servesAFewPhonesAtOnce() throws Exception {
        Endpoints e = new Endpoints(freeUdp(), freeUdp(), freeUdp(), freeTcp());
        projector("G0111");
        VcontrolServer s = new VcontrolServer(remote, e, (what, t) -> { });
        s.start();
        Socket[] open = new Socket[VcontrolServer.MAX_CONNECTIONS];
        try {
            for (int k = 0; k < open.length; k++) {
                open[k] = new Socket(InetAddress.getLoopbackAddress(), e.tcp());
                open[k].setSoTimeout(60_000);
                yes("connection " + (k + 1) + " served", heartbeat(open[k], "c" + k) != null);
            }
            try (Socket more = new Socket(InetAddress.getLoopbackAddress(), e.tcp())) {
                more.setSoTimeout(60_000);
                eq("one over the cap is closed", null, heartbeat(more, "x"));
            }
            open[0].close();
            String again = null;
            for (int k = 0; k < 3_000 && again == null; k++) {
                Thread.sleep(20);
                try (Socket next = new Socket(InetAddress.getLoopbackAddress(), e.tcp())) {
                    next.setSoTimeout(60_000);
                    again = heartbeat(next, "n");
                }
            }
            yes("a closed connection frees its place", again != null && again.contains("\"msgid\":\"n\""));
        } finally {
            for (Socket c : open) if (c != null) c.close();
            s.stop();
        }
    }

    /** A sender outside the LAN gets nothing and runs nothing, on every input. */
    @Test void isSilentToTheInternet() throws Exception {
        projector("G0111");
        VcontrolServer stock = new VcontrolServer(remote, Endpoints.STOCK, (what, t) -> { });
        yes("the projector's server answers the LAN", stock.lan.test(InetAddress.getByName(String.join(".", "192", "168", "1", "20"))));
        yes("the projector's server ignores the internet", !stock.lan.test(InetAddress.getByName("8.8.8.8")));
        try (DatagramSocket phone = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            Endpoints e = new Endpoints(freeUdp(), freeUdp(), phone.getLocalPort(), freeTcp());
            projector("G0111");
            VcontrolServer s = new VcontrolServer(remote, e, (what, t) -> { }, a -> false);
            s.start();
            try {
                phone.setSoTimeout(400);
                send(phone, e.discovery(), "{\"action\":9998,\"msgid\":\"1\"}");
                send(phone, e.commands(), "{\"action\":20000,\"controlCmd\":{\"mode\":0,\"type\":5}}");
                send(phone, e.commands(), "{\"action\":10002,\"msgid\":\"2\"}");
                String got;
                try {
                    got = receive(phone);
                } catch (java.net.SocketTimeoutException timeout) {
                    got = null;
                }
                eq("udp outside the LAN: no answer", null, got);
                try (Socket c = new Socket(InetAddress.getLoopbackAddress(), e.tcp())) {
                    c.setSoTimeout(60_000);
                    eq("tcp outside the LAN: closed", null, heartbeat(c, "3"));
                }
                eq("outside the LAN ran nothing", "", sink.all());
            } finally {
                s.stop();
            }
        }
    }

    /** A throwable no handler catches ends only that input and is logged: it never reaches the process. */
    @Test void anErrorEndsOneInputAndNotTheProcess() throws Exception {
        StringBuffer logged = new StringBuffer();
        ControlSink broken = new ControlSink() {
            @Override public boolean run(org.lumen.control.Command c) {
                throw new AssertionError("sink broke");
            }

            @Override public int[] volume() {
                return new int[] {0, 0};
            }
        };
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        StringBuffer uncaught = new StringBuffer();
        Thread.setDefaultUncaughtExceptionHandler((t, x) -> uncaught.append(t.getName()));
        try (DatagramSocket phone = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            Endpoints e = new Endpoints(freeUdp(), freeUdp(), phone.getLocalPort(), freeTcp());
            VcontrolServer s = new VcontrolServer(new Vcontrol(VcontrolModels.of("G0111"), new FakeFacts(), broken), e,
                    (what, t) -> logged.append(what).append(t == null ? "" : ": " + t.getMessage()).append(';'));
            s.start();
            try {
                send(phone, e.commands(), "{\"action\":20000,\"controlCmd\":{\"mode\":0,\"type\":5}}");
                for (int k = 0; k < 3_000 && logged.indexOf("stopped") < 0; k++) Thread.sleep(20);
                yes("a thrown error is logged with its input", logged.toString().contains("vcontrol-udp stopped: sink broke"));
                eq("nothing reaches the process", "", uncaught.toString());
                phone.setSoTimeout(60_000);
                send(phone, e.discovery(), "{\"action\":9998,\"msgid\":\"7\"}");
                yes("the other inputs stay up", receive(phone).startsWith("{\"action\":9999,"));
            } finally {
                s.stop();
                Thread.setDefaultUncaughtExceptionHandler(before);
            }
        }
        logged.setLength(0);
        ControlSink failing = new ControlSink() {
            @Override public boolean run(org.lumen.control.Command c) {
                throw new IllegalStateException("sink failed");
            }

            @Override public int[] volume() {
                return new int[] {0, 0};
            }
        };
        try (DatagramSocket phone = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            Endpoints e = new Endpoints(freeUdp(), freeUdp(), phone.getLocalPort(), freeTcp());
            VcontrolServer s = new VcontrolServer(new Vcontrol(VcontrolModels.of("G0111"), new FakeFacts(), failing), e,
                    (what, t) -> logged.append(what).append(';'));
            s.start();
            try {
                phone.setSoTimeout(60_000);
                send(phone, e.commands(), "{\"action\":50012,\"msgid\":\"8\"}");
                send(phone, e.commands(), "{\"action\":10002,\"msgid\":\"9\"}");
                yes("a failing command leaves its input up", receive(phone).contains("\"msgid\":\"9\""));
                eq("a failing command is logged as the message", "message;", logged.toString());
            } finally {
                s.stop();
            }
        }
    }

    /** The heartbeat answer on the connection, null when the server closed it. */
    private static String heartbeat(Socket c, String msgid) {
        try {
            c.getOutputStream().write(Frame.encode("{\"action\":10002,\"msgid\":\"" + msgid + "\"}"));
            c.getOutputStream().flush();
            return Frame.read(c.getInputStream());
        } catch (IOException e) {
            return null;
        }
    }

    private static int freeUdp() throws IOException {
        try (DatagramSocket s = new DatagramSocket(0)) {
            return s.getLocalPort();
        }
    }

    private static int freeTcp() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    private static void send(DatagramSocket from, int port, String text) throws IOException {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        from.send(new DatagramPacket(b, b.length, InetAddress.getLoopbackAddress(), port));
    }

    private static String receive(DatagramSocket s) throws IOException {
        DatagramPacket p = new DatagramPacket(new byte[8192], 8192);
        s.receive(p);
        return new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
    }
}
