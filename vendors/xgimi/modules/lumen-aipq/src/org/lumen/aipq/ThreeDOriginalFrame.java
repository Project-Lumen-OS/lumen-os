// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The user's option "Turn off Original frame rate in 3D", one engine for every projector family with an Original frame
 * rate row and 3D. Off (the default) = stock: 3D is refused while the Original frame rate is on (the stock settings
 * refuse it on the Z9X line, the vendor's own 3D start refuses it on the X50 line: the Original frame rate runs a timing
 * of its own and 3D needs the default one), and nothing is read or written here.
 *
 * <p>On: when the user picks a 3D mode and every other stock refusal passed, the Original frame rate goes off with its
 * row's own setter and is read back, before the 3D mode is sent ({@link #before3d}); Lumen then owes it back. When 3D
 * is off again (the user's Off, the end-of-video watch, a 3D that did not start, the vendor ending it on an input change
 * or a signal loss, an app restart or a reboot in 3D), the next look writes it back with the row's own setter
 * ({@link #look}). The user's own choice wins: a row changed meanwhile (another motion setting picked, the Original
 * frame rate on again) is left as it is, and so is a stock refusal of switching it on (Ultra 120 Hz on). What is owed
 * survives the app's restart and the option going off (it is the user's value, Lumen only borrowed it). Plain Java;
 * every call on the family's HAL thread except {@link #option}, {@link #on} and {@link #owes}.
 */
public final class ThreeDOriginalFrame {
    /** The option's key in the store: 1 on, anything else off. */
    public static final String OPTION = "original_frame_off_3d";
    /** 1 while Lumen owes the Original frame rate back; the row value Lumen left it at. */
    static final String OWED = "original_frame_3d.owed", LEFT = "original_frame_3d.left";
    private static final int ON = 1, NONE = Integer.MIN_VALUE;

    /**
     * A family's Original frame rate row as its stock row reads and writes it: {@code read} the row's value now,
     * {@code write} the row's own setter of a value, {@code off} the value it is switched off to, {@code original} the
     * value of the Original frame rate, {@code refused} the stock refusal of switching it on besides 3D (Ultra 120 Hz).
     */
    public static final class Frame {
        final PictureHold.Read read;
        final PictureHold.Write write;
        final int off, original;
        final PictureHold.Gate refused;

        public Frame(PictureHold.Read read, PictureHold.Write write, int off, int original, PictureHold.Gate refused) {
            this.read = read;
            this.write = write;
            this.off = off;
            this.original = original;
            this.refused = refused;
        }
    }

    private final PictureHold.Store store;

    /** The engine over the family's store (null: the option reads off and takes nothing). */
    public ThreeDOriginalFrame(PictureHold.Store store) { this.store = store; }

    private int get(String key) {
        try {
            return store == null ? NONE : store.get(key, NONE);
        } catch (RuntimeException e) {
            return NONE;
        }
    }

    private boolean put(String key, int v) {
        try {
            return store != null && store.put(key, v) && store.get(key, NONE) == v;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Whether the option is on (off when nothing is stored). */
    public boolean on() { return get(OPTION) == ON; }

    /** The option's row: stored and read back (false when the store did not take it). Off keeps what is owed. */
    public boolean option(boolean on) { return put(OPTION, on ? ON : 0); }

    /** Whether Lumen owes the Original frame rate back (no vendor call). */
    public boolean owes() { return get(OWED) == ON; }

    private void forget() { put(OWED, NONE); }

    private interface Step { int run() throws Exception; }

    private static int safely(Step s) {
        try {
            return s.run();
        } catch (Exception e) {
            return PictureHold.FAILED;
        }
    }

    /**
     * HAL thread, a 3D mode other than Off about to be sent, every other stock refusal passed: with the option on and the
     * Original frame rate on, it goes off (WRITTEN, owed back); SAME when it is off, SKIPPED with the option off or no row,
     * FAILED when the store or the vendor did not take it (it stays on, nothing owed: the stock refusal follows).
     */
    public int before3d(Frame f) {
        if (f == null || !on()) return PictureHold.SKIPPED;
        return safely(() -> {
            if (f.read.get() != f.original) return PictureHold.SAME;
            if (!put(OWED, ON) || !put(LEFT, NONE)) return PictureHold.FAILED;   // stored before the write
            f.write.set(f.off);
            int now = f.read.get();
            if (now == f.original) {
                forget();
                return PictureHold.FAILED;
            }
            put(LEFT, now);
            return PictureHold.WRITTEN;
        });
    }

    /**
     * HAL thread, the 3D read now ({@code in3d}: any 3D mode on, null when unread): with 3D off and the Original frame
     * rate owed, it is written back (WRITTEN); SAME when the user's own change stands (the row is no longer what Lumen
     * left), SKIPPED when nothing is owed, 3D is on or unread, or stock refuses it now (Ultra 120 Hz on: nothing owed any
     * more); FAILED when the vendor did not take it (still owed: the next look tries again).
     */
    public int look(Boolean in3d, Frame f) {
        if (f == null || !owes() || in3d == null || in3d) return PictureHold.SKIPPED;
        return safely(() -> {
            int now = f.read.get(), left = get(LEFT);
            if (now == f.original || left != NONE && now != left) {
                forget();
                return PictureHold.SAME;
            }
            if (f.refused.open()) {
                forget();
                return PictureHold.SKIPPED;
            }
            f.write.set(f.original);
            if (f.read.get() != f.original) return PictureHold.FAILED;
            forget();
            return PictureHold.WRITTEN;
        });
    }
}
