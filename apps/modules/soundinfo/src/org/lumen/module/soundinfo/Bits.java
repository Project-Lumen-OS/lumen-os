// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

/**
 * Most-significant-bit-first reading over a byte range: the one bit reader of every parser in this module (TrueHD,
 * EMDF, OAMD, E-AC-3, DTS). A read past the end throws {@link Short}, which each parser's entry point catches and
 * turns into "nothing read": a damaged or cut stream never escapes as an exception (SoundInfoTest fuzzes this).
 */
final class Bits {
    /** The read ran past the end of the data. */
    static final class Short extends RuntimeException {
        Short() { super(null, null, false, false); }
    }

    private static final Short SHORT = new Short();

    private final byte[] data;
    private final int end;
    private long pos;

    /** Bits of {@code data[from .. from + len)}. */
    Bits(byte[] data, int from, int len) {
        if (from < 0 || len < 0 || from + len > data.length) throw SHORT;
        this.data = data;
        this.pos = (long) from * 8;
        this.end = from + len;
    }

    Bits(byte[] data) { this(data, 0, data.length); }

    /** The position in bits from the start of the array (not of the range). */
    long pos() { return pos; }

    /** Bits left in the range. */
    long left() { return (long) end * 8 - pos; }

    /** Up to 32 bits as an unsigned value (in a long, so 32 bits stay positive). */
    long readLong(int n) {
        if (n < 0 || n > 32) throw new IllegalArgumentException("bits " + n);
        if (n > left()) throw SHORT;
        long v = 0;
        for (int i = 0; i < n; i++) {
            int b = data[(int) (pos >>> 3)] >> (7 - (int) (pos & 7)) & 1;
            v = v << 1 | b;
            pos++;
        }
        return v;
    }

    /** Up to 31 bits. */
    int read(int n) {
        if (n > 31) throw new IllegalArgumentException("bits " + n);
        return (int) readLong(n);
    }

    boolean flag() { return read(1) == 1; }

    /** A two's complement value of {@code n} bits. */
    int readSigned(int n) {
        int v = read(n);
        return v >= 1 << (n - 1) ? v - (1 << n) : v;
    }

    void skip(long n) {
        if (n < 0 || n > left()) throw SHORT;
        pos += n;
    }

    /** Moves to an absolute bit position of the array, inside the range. */
    void seek(long bit) {
        if (bit < 0 || bit > (long) end * 8) throw SHORT;
        pos = bit;
    }

    /**
     * EMDF's variable_bits(n) (ETSI TS 102 366 Annex H), at most {@code maxGroups} continuation groups: each group adds
     * n bits and, when its "more" bit is set, the value becomes (value + 1) shifted by n.
     */
    long variableBits(int n, int maxGroups) {
        long value = 0;
        int groups = 0;
        boolean more = true;
        while (more && groups < maxGroups) {
            value += readLong(n);
            more = flag();
            if (more) {
                value = (value + 1) << n;
                groups++;
            }
        }
        return value;
    }
}
