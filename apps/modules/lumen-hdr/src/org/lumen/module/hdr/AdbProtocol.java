// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The adb wire format (AOSP packages/modules/adb/protocol.txt): a 24-byte little-endian header (command, arg0, arg1,
 * payload length, payload byte sum, command xor 0xffffffff) and the payload. Only what a client of the unit's own
 * adbd needs: CNXN, AUTH, OPEN, OKAY, WRTE, CLSE (STLS is recognised to refuse it).
 */
final class AdbProtocol {
    static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f, CLSE = 0x45534c43,
            WRTE = 0x45545257, STLS = 0x534c5453;
    /** 1.0.0.1: the version that lets either side skip the payload sum (we still send it). */
    static final int VERSION = 0x01000001;
    /** What we accept per message; adbd sends at most its own maximum (256 KiB on Android 14). */
    static final int MAX_PAYLOAD = 256 * 1024;
    static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_RSAPUBLICKEY = 3;
    static final int HEADER = 24;

    private AdbProtocol() { }

    static final class Message {
        final int command, arg0, arg1;
        final byte[] data;

        Message(int command, int arg0, int arg1, byte[] data) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data == null ? new byte[0] : data;
        }
    }

    static byte[] encode(int command, int arg0, int arg1, byte[] data) {
        int len = data == null ? 0 : data.length;
        ByteBuffer b = ByteBuffer.allocate(HEADER + len).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(command).putInt(arg0).putInt(arg1).putInt(len).putInt(sum(data)).putInt(~command);
        if (len > 0) b.put(data);
        return b.array();
    }

    static int sum(byte[] data) {
        int s = 0;
        if (data != null) for (byte x : data) s += x & 0xff;
        return s;
    }

    static Message read(InputStream in) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(readFully(in, HEADER)).order(ByteOrder.LITTLE_ENDIAN);
        int command = b.getInt(), arg0 = b.getInt(), arg1 = b.getInt(), len = b.getInt();
        b.getInt();                                  // payload sum: optional since 1.0.0.1, adbd 14 sends 0
        int magic = b.getInt();
        if (magic != ~command) throw new IOException("not an adb message");
        if (len < 0 || len > MAX_PAYLOAD) throw new IOException("adb payload of " + len + " bytes");
        return new Message(command, arg0, arg1, len == 0 ? null : readFully(in, len));
    }

    static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] d = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(d, off, n - off);
            if (r < 0) throw new EOFException("adb connection closed");
            off += r;
        }
        return d;
    }

    static String name(int command) {
        byte[] c = {(byte) command, (byte) (command >> 8), (byte) (command >> 16), (byte) (command >> 24)};
        return new String(c, java.nio.charset.StandardCharsets.US_ASCII);
    }
}
