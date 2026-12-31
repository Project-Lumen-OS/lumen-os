// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The user's "Same contrast and DBLE everywhere" option, one engine for every projector family. The vendor keeps a picture
 * setting per key (MT9681 xgimipq.db settings_field_info: window, input, picture mode and video type) with its own
 * defaults per key (settings_default) and moves some of them through its links (settings_t_chain: rainbow reduction
 * -> dynamic black, HDR tone mapping -> AI contrast), so a picture mode change, a new signal (SDR / HDR10, another
 * input), the wake and the boot can load another value than the one the user chose. With the option on, every setting
 * of the family's table keeps the user's value, its switch and its level, as chosen on the setting's own row (or the
 * one on screen when the option was switched on), in every picture mode, on every input, in SDR and HDR10 and where the gate
 * of the setting is open in other formats. Off (the default) = stock: nothing is read or written.
 *
 * <p>Each family gives one data table of {@link Field}s over its own stock calls (getter, setter, the values its stock
 * row writes, a gate for where stock lets the setting be written) and feeds the triggers it sees: the vendor event 5
 * "picturemode:N", event 0 "status:3" (a stable new signal), the screen on and the boot. Each trigger schedules two
 * checks ({@link #CHECKS_MS}); a check reads every part and writes only a part that differs from the held value, then
 * reads it back. A value the stock row never writes, or a closed gate (another video type, a picture mode the vendor
 * refuses the setting in), is left to the vendor. Plain Java; the calls run on the caller's HAL thread.
 */
public final class PictureHold {
    /** A getter of the vendor, as the stock row reads it. */
    public interface Read { int get() throws Exception; }

    /** A setter of the vendor (the stock row's own call); the caller's {@link Read} reads it back. */
    public interface Write { void set(int v) throws Exception; }

    /** Whether stock lets the setting be written now (the picture on screen, the picture mode). */
    public interface Gate { boolean open() throws Exception; }

    /** Where the option and the held values are kept (the app's preferences, a map in the tests). */
    public interface Store {
        /** The stored value, or {@code none} when there is none. */
        int get(String key, int none);

        /** Stores a value; false when it did not take it. */
        boolean put(String key, int value);
    }

    /** Runs one {@link #checkAll} on the family's HAL thread {@code ms} after now. */
    public interface Later { void after(long ms); }

    /** Whether another option on the same triggers has work now (no vendor call). */
    interface Busy { boolean active(); }

    /** One part of a setting (its switch or its level) and the values its stock row writes; others are left alone. */
    public static final class Part {
        final Read read;
        final Write write;
        final int[] values;

        public Part(Read read, Write write, int... values) {
            this.read = read;
            this.write = write;
            this.values = values.clone();
        }

        boolean stock(int v) {
            for (int x : values) if (x == v) return true;
            return false;
        }
    }

    /** One row of a family's table: the setting's name, its gate, its parts in write order (switch, then level). */
    public static final class Field {
        public final String name;
        final Gate gate;
        final Part[] parts;

        public Field(String name, Gate gate, Part... parts) {
            this.name = name;
            this.gate = gate;
            this.parts = parts.clone();
        }

        /** This setting, written only while {@code also} is open too (its gate first). */
        public Field and(Gate also) {
            Gate g = gate;
            return new Field(name, () -> g.open() && also.open(), parts);
        }
    }

    /** The GmTvManager events of a trigger: 0 the signal report ("status:3" stable), 5 "picturemode:N". */
    public static final int EVENT_SIGNAL = 0, EVENT_PICTURE_MODE = 5;
    static final String SIGNAL_STABLE = "status:3", PICTURE_MODE = "picturemode:";
    /** The checks after a trigger: the vendor's picture mode callback runs its setters after the event, some late. */
    public static final long[] CHECKS_MS = {300L, 1500L};
    /** What a check did, in the order {@link #checkAll} reports the worst. */
    public static final int SKIPPED = 0, SAME = 1, WRITTEN = 2, FAILED = 3;
    /** The option's key in the store; a held part is {@code <setting>#<part>}. */
    public static final String OPTION = "keep_contrast";
    /** No held value. */
    static final int NONE = Integer.MIN_VALUE;
    private static final int ON = 1;

    private final Store store;
    /** Another option on the same triggers (ThreeDBlack: Turn off DBLE in 3D): they run while it has work too. */
    volatile Busy also;

    /** The engine over a store (null: the option reads off and takes no value). */
    public PictureHold(Store store) { this.store = store; }

    private int get(String key) { return get(store, key); }

    private boolean put(String key, int v) { return put(store, key, v); }

    /** A stored value, NONE when there is none (no store, an unreadable one). */
    static int get(Store store, String key) {
        try {
            return store == null ? NONE : store.get(key, NONE);
        } catch (RuntimeException e) {
            return NONE;
        }
    }

    /** Stores a value and reads it back; false when the store did not keep it. */
    static boolean put(Store store, String key, int v) {
        try {
            return store != null && store.put(key, v) && store.get(key, NONE) == v;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static String held(String setting, int part) { return setting + "#" + part; }

    /** Whether the option is on (off when nothing is stored). */
    public boolean on() { return get(OPTION) == ON; }

    /** Whether a value of every part of {@code f} is held. */
    boolean holds(Field f) {
        for (int i = 0; i < f.parts.length; i++) if (get(held(f.name, i)) == NONE) return false;
        return true;
    }

    /**
     * The option's row: on stores it and holds every setting of the table as it is on screen (where its gate is open,
     * each part whose value is one its stock row writes; a setting that cannot be read is not held yet), off stores it
     * and forgets the held values. False when the store did not take the option.
     */
    public boolean option(boolean on, Field... table) {
        if (!put(OPTION, on ? ON : 0)) return false;
        for (Field f : table) {
            try {
                if (on) capture(f);
                else forget(f);
            } catch (Exception e) {
                forget(f);
            }
        }
        return true;
    }

    /** The user changed the setting's own row: with the option on, its new value (read back) is the held one. */
    public void chose(Field f) throws Exception {
        if (on()) capture(f);
    }

    /** The user changed only the level or the mode beside the switch: with the option on it is the held one, and the switch stays as it is held. */
    void choseLevel(Field f) throws Exception {
        if (on()) capture(f, 1);
    }

    private void capture(Field f) throws Exception { capture(f, 0); }

    private void capture(Field f, int from) throws Exception {
        if (!f.gate.open()) return;
        for (int i = from; i < f.parts.length; i++) {
            int v = f.parts[i].read.get();
            put(held(f.name, i), f.parts[i].stock(v) ? v : NONE);
        }
    }

    private void forget(Field f) {
        for (int i = 0; i < f.parts.length; i++) put(held(f.name, i), NONE);
    }

    /** Whether a GmTvManager event is a trigger: a picture mode event, a stable signal report. */
    public static boolean trigger(int type, String msg) {
        if (msg == null) return false;
        String m = msg.trim();
        return type == EVENT_PICTURE_MODE && m.startsWith(PICTURE_MODE) || type == EVENT_SIGNAL && m.equals(SIGNAL_STABLE);
    }

    /** Whether a trigger schedules checks: this option on, or the one next to it has work. */
    private boolean due() {
        Busy b = also;
        return on() || b != null && b.active();
    }

    /** A GmTvManager event (any thread): the checks of a trigger while there is work; else nothing. */
    public void onTvEvent(int type, String msg, Later later) {
        if (due() && trigger(type, msg)) schedule(later);
    }

    /** The screen on (wake from standby) and the boot (once the vendor answers): the checks while there is work. */
    public void screenOn(Later later) {
        if (due()) schedule(later);
    }

    private static void schedule(Later later) {
        for (long ms : CHECKS_MS) later.after(ms);
    }

    /**
     * One check of a setting: nothing without the option or with the gate closed; a setting with nothing held yet (the
     * option came on by the one-time move from the older options, or while the gate was closed) is held as it is now;
     * else every part in order: read, written only when it differs from the held value and reads a value the stock row
     * writes, read back. WRITTEN when a write took, FAILED when a read back differs, SAME when nothing moved.
     */
    public int check(Field f) throws Exception {
        if (!on() || !f.gate.open()) return SKIPPED;
        if (!holds(f)) {
            capture(f);
            return SAME;
        }
        int r = SAME;
        for (int i = 0; i < f.parts.length; i++) {
            Part p = f.parts[i];
            int want = get(held(f.name, i));
            int now = p.read.get();
            if (now == want) continue;
            if (!p.stock(now)) return r == SAME ? SKIPPED : r;
            p.write.set(want);
            if (p.read.get() != want) return FAILED;
            r = WRITTEN;
        }
        return r;
    }

    /** One check of every setting of the table (a failure of one leaves the others checked); the worst result. */
    public int checkAll(Field... table) {
        int r = SKIPPED;
        for (Field f : table) {
            int x;
            try {
                x = check(f);
            } catch (Exception e) {
                x = FAILED;
            }
            r = Math.max(r, x);
        }
        return r;
    }
}
