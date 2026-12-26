// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Little helpers for the binary formats (pure Java, no Android classes: the host tests run this file as is). */
public final class Bin {
    private Bin() {}

    public static int u16le(byte[] b, int o) { return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8; }

    public static long u32le(byte[] b, int o) {
        return (b[o] & 0xffL) | (b[o + 1] & 0xffL) << 8 | (b[o + 2] & 0xffL) << 16 | (b[o + 3] & 0xffL) << 24;
    }

    public static long u64le(byte[] b, int o) { return u32le(b, o) | u32le(b, o + 4) << 32; }

    public static long u32be(byte[] b, int o) {
        return (b[o] & 0xffL) << 24 | (b[o + 1] & 0xffL) << 16 | (b[o + 2] & 0xffL) << 8 | (b[o + 3] & 0xffL);
    }

    public static long u64be(byte[] b, int o) { return u32be(b, o) << 32 | u32be(b, o + 4); }

    public static void put16le(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >>> 8); }

    public static void put32le(byte[] b, int o, long v) {
        for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >>> (8 * i));
    }

    public static void put64le(byte[] b, int o, long v) {
        for (int i = 0; i < 8; i++) b[o + i] = (byte) (v >>> (8 * i));
    }

    public static void put32be(byte[] b, int o, long v) {
        for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >>> (8 * (3 - i)));
    }

    /** NUL-terminated ASCII string of at most n bytes at o. */
    public static String cstr(byte[] b, int o, int n) {
        int e = o;
        while (e < o + n && e < b.length && b[e] != 0) e++;
        return new String(b, o, e - o, java.nio.charset.StandardCharsets.US_ASCII);
    }

    public static byte[] slice(byte[] b, int o, int n) {
        byte[] r = new byte[n];
        System.arraycopy(b, o, r, 0, n);
        return r;
    }

    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] sha256(byte[] b, int o, int n) {
        MessageDigest d = sha256();
        d.update(b, o, n);
        return d.digest();
    }

    public static byte[] sha256(byte[] b) { return sha256(b, 0, b.length); }

    public static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    public static byte[] unhex(String s) {
        if (s.length() % 2 != 0) throw new IllegalArgumentException("odd hex length");
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) {
            int hi = Character.digit(s.charAt(2 * i), 16), lo = Character.digit(s.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) throw new IllegalArgumentException("not hex: " + s);
            r[i] = (byte) (hi << 4 | lo);
        }
        return r;
    }

    /** CRC-32 (zlib), as libboot_control computes it over bootloader_control. */
    public static long crc32(byte[] b, int o, int n) {
        java.util.zip.CRC32 c = new java.util.zip.CRC32();
        c.update(b, o, n);
        return c.getValue();
    }

    /** sha256 of the first n bytes of a block device or file, read in 1 MiB pieces. */
    public static String sha256Of(Blk f, long n) throws IOException {
        MessageDigest d = sha256();
        byte[] buf = new byte[1 << 20];
        long off = 0;
        while (off < n) {
            int k = (int) Math.min(buf.length, n - off);
            f.readFully(off, buf, 0, k);
            d.update(buf, 0, k);
            off += k;
        }
        return hex(d.digest());
    }

    /** bytes in MiB, rounded up */
    static long mib(long b) { return (b + (1 << 20) - 1) >> 20; }
}
