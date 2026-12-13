// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

import static org.lumen.module.hdr.AdbProtocol.*;

/**
 * A minimal adb client for the unit's own adbd (network debugging, 127.0.0.1): connect + key authentication, then
 * services one at a time ("shell:cmd", "root:", "unroot:"), output collected until the device closes the stream.
 * No shell protocol v2 is announced, so a shell service returns stdout and stderr merged and no exit code: callers
 * print their own markers.
 */
final class AdbClient implements Closeable, LegacyRootLoader.Conn {
    /** Told when adbd did not know the key and now shows its "Allow debugging?" prompt on the screen. */
    interface Prompt {
        void waiting();
    }

    static final class AuthRefused extends IOException {
        AuthRefused(String m) { super(m); }
    }

    private final InputStream in;
    private final OutputStream out;
    private final Closeable link;
    private final Socket socket;     // null in tests (no timeouts there)
    private int nextLocal = 1;
    String banner = "";

    AdbClient(InputStream in, OutputStream out, Closeable link, Socket socket) {
        this.in = in;
        this.out = out;
        this.link = link;
        this.socket = socket;
    }

    static AdbClient connect(String host, int port, AdbKey key, String keyName, Prompt prompt, int promptMs)
            throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), 3000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(15000);
            AdbClient c = new AdbClient(s.getInputStream(), s.getOutputStream(), s, s);
            c.handshake(key, keyName, prompt, promptMs);
            return c;
        } catch (IOException | RuntimeException e) {
            try { s.close(); } catch (IOException ignored) { }
            throw e;
        }
    }

    /** CNXN, then answer AUTH: first a signature, then (unknown key) the public key and wait for the user. */
    void handshake(AdbKey key, String keyName, Prompt prompt, int promptMs) throws IOException {
        send(CNXN, VERSION, MAX_PAYLOAD, "host::\0".getBytes(StandardCharsets.US_ASCII));
        boolean signed = false, offered = false;
        while (true) {
            Message m;
            try {
                m = AdbProtocol.read(in);
            } catch (SocketTimeoutException e) {
                throw offered ? new AuthRefused("the debugging prompt was not accepted") : e;
            }
            if (m.command == CNXN) {
                banner = new String(m.data, StandardCharsets.UTF_8);
                timeout(15000);
                return;
            }
            if (m.command == STLS) throw new IOException("adbd asks for TLS (wireless debugging pairing)");
            if (m.command != AUTH || m.arg0 != AUTH_TOKEN) continue;
            if (!signed) {
                signed = true;
                send(AUTH, AUTH_SIGNATURE, 0, key.sign(m.data));
            } else if (!offered) {
                offered = true;
                send(AUTH, AUTH_RSAPUBLICKEY, 0, key.publicPayload(keyName));
                timeout(promptMs);
                if (prompt != null) prompt.waiting();
            } else {
                throw new AuthRefused("the key was refused");
            }
        }
    }

    private void timeout(int ms) throws IOException {
        if (socket != null) socket.setSoTimeout(ms);
    }

    private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
        out.write(AdbProtocol.encode(command, arg0, arg1, data));
        out.flush();
    }

    @Override
    public String shell(String cmd) throws IOException {
        return service("shell:" + cmd, false);
    }

    /**
     * Opens a service and returns all it wrote. root: and unroot: end with adbd restarting, so for those a closed
     * connection after the open counts as the end of the output.
     */
    @Override
    public String service(String name) throws IOException {
        return service(name, true);
    }

    private String service(String name, boolean endsWithRestart) throws IOException {
        int local = nextLocal++;
        send(OPEN, local, 0, (name + "\0").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int remote = 0;
        while (true) {
            Message m;
            try {
                m = AdbProtocol.read(in);
            } catch (EOFException e) {
                if (endsWithRestart && remote != 0) return o.toString(StandardCharsets.UTF_8.name());
                throw e;
            }
            if (m.arg1 != local) continue;                     // another stream (none expected)
            if (m.command == OKAY) {
                remote = m.arg0;
            } else if (m.command == WRTE) {
                remote = m.arg0;
                o.write(m.data);
                send(OKAY, local, remote, null);
            } else if (m.command == CLSE) {
                if (remote == 0) throw new IOException("adbd refused " + name.replaceAll(":.*", ":"));
                try {
                    send(CLSE, local, remote, null);
                } catch (IOException e) {
                    if (!endsWithRestart) throw e;
                }
                return o.toString(StandardCharsets.UTF_8.name());
            }
        }
    }

    @Override
    public void close() {
        try { link.close(); } catch (IOException ignored) { }
    }
}
