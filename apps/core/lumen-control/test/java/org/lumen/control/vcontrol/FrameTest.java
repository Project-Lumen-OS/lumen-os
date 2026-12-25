// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.vcontrol;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.control.vcontrol.Say.eq;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import org.junit.jupiter.api.Test;

/** The frame around a message on TCP. */
final class FrameTest {
    @Test void framesOverTcp() throws IOException {
        byte[] f = Frame.encode("{}");
        eq("frame bytes", "ffffe04a000000027b7d", hex(f));
        byte[] junk = {1, (byte) 0xE0, 2, (byte) 0xE0, 0x4A, 0, 0, 0, 0};
        InputStream in = new ByteArrayInputStream(concat(junk, f, Frame.encode("ä")));
        eq("frame after junk and an empty frame", "{}", Frame.read(in));
        eq("utf-8 frame", "ä", Frame.read(in));
        eq("end of stream", null, Frame.read(in));
        eq("cut body", "", Frame.read(new ByteArrayInputStream(new byte[] {(byte) 0xE0, 0x4A, 0, 0, 0, 5, 'a'})));
        eq("cut length", "", Frame.read(new ByteArrayInputStream(new byte[] {(byte) 0xE0, 0x4A, 0, 0})));
        assertThrows(IOException.class, () -> Frame.read(new ByteArrayInputStream(new byte[] {(byte) 0xE0, 0x4A, 0x7F, 0, 0, 0})), "huge frame");
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }
}
