// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

/**
 * Picture values the vendor moves as a side effect of another write (TITAN testers 2026-11-19): the anti rainbow switch
 * puts the colour temperature back to standard, a picture mode or style filter change leaves the vendor's heavy
 * sharpening on while the row still reads the stored value, the game mode switch drops the HDR dynamic tone mapping.
 * Only calls the menu already sends for those rows, every write read back. Plain Java, HAL thread.
 */
public final class VendorSideEffects {
    private VendorSideEffects() {}

    public interface Read { int get() throws Exception; }

    public interface Write { void set(int v) throws Exception; }

    public interface Action { void run() throws Exception; }

    /**
     * Reads the value, runs {@code action}, reads it again and, when the vendor moved it, writes the old value back
     * and reads it once more. True when the value is the old one at the end. A first read that fails runs the action
     * alone (nothing to keep) and answers false.
     */
    public static boolean across(Read read, Write write, Action action) throws Exception {
        Integer before;
        try {
            before = read.get();
        } catch (Exception e) {
            before = null;
        }
        action.run();
        if (before == null) return false;
        int after = read.get();
        if (after == before) return true;
        write.set(before);
        return read.get() == before;
    }

    /**
     * The stored value sent again (the tester's own cure: move the slider and back): a neighbour first, then the value,
     * so a vendor that skips an equal value still applies it. {@code min} / {@code max}: the slider range. True when
     * the read-back equals the stored value; a stored value outside the range is left alone (false).
     */
    public static boolean resend(Read read, Write write, int min, int max) throws Exception {
        int v = read.get();
        if (v < min || v > max) return false;
        write.set(v < max ? v + 1 : v - 1);
        write.set(v);
        return read.get() == v;
    }
}
