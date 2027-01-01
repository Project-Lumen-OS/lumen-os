// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

/**
 * The message that tells every pair of glasses when to open which eye: the 3D Broadcast Message of the Bluetooth 3D Synchronization
 * Profile 1.0.3 (table 8.1), which the older "Full HD 3D Glasses" of Panasonic, Samsung, Sony and Epson read too (table 12.11).
 * Plain Java. All times are microseconds of the Bluetooth clock of this projector.
 */
final class Beacon {
    static final int BYTES = 17;
    /** The clock counts halves of 625 us in 28 bits; the message has its bits 27 to 1. */
    static final int SLOT_US = 625;
    private static final long SLOTS = 1L << 27;

    private Beacon() {}

    /**
     * @param syncUs   a moment at which the left picture begins, on the Bluetooth clock
     * @param periodUs from one left picture to the next one, both eyes in it
     * @param guardUs  an eye opens so much after its picture has begun, and closes so much before the next one begins
     */
    static byte[] of(double syncUs, double periodUs, int guardUs) {
        double half = periodUs / 2;
        int guard = (int) Math.max(0, Math.min(guardUs, half / 2 - 1));
        byte[] m = head(syncUs);
        put16(m, 6, guard);
        put16(m, 8, (int) Math.round(half) - guard);
        put16(m, 10, (int) Math.round(half) + guard);
        put16(m, 12, (int) Math.round(periodUs) - guard);
        long fine = Math.round(periodUs * 256);
        put16(m, 14, (int) (fine >> 8));
        m[16] = (byte) fine;
        return m;
    }

    /** Both eyes stay open: no 3D on the screen, the glasses remain in touch. */
    static byte[] open(double syncUs) {
        byte[] m = head(syncUs);
        put16(m, 6, 0xffff);
        return m;
    }

    private static byte[] head(double syncUs) {
        byte[] m = new byte[BYTES];
        long us = Math.floorMod((long) Math.floor(syncUs), SLOTS * SLOT_US), slot = us / SLOT_US;
        for (int i = 0; i < 4; i++) m[i] = (byte) (slot >> (8 * i));
        put16(m, 4, (int) (us % SLOT_US));
        return m;
    }

    private static void put16(byte[] m, int at, int v) {
        m[at] = (byte) v;
        m[at + 1] = (byte) (v >> 8);
    }
}
