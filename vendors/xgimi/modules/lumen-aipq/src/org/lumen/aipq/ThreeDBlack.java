// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The user's options "Turn off DBLE in 3D" and "Turn off rainbow reduction in 3D": one engine for every projector
 * family, one instance per option ({@link #ThreeDBlack(PictureHold, PictureHold.Store)} for DBLE, {@link #antiRbe} for
 * the rainbow reduction); the setting it turns off is the family's data ({@link Setting}). Off (the default) = stock:
 * XGIMI never touches DBLE or the rainbow reduction when 3D starts (stock 1.3.38: the 3D switch, its mutex rules and the
 * vendor's Enable3D leave both alone; the 3D sync calls are empty stubs; the rainbow reduction switch has no 3D guard in
 * newsettings PictureRepository.setAntiRbe nor in libxgimi DispDispatchV4::_setRainbowReductionStatus, and its look swap
 * applies in 3D too). DLP-Link glasses lock to a light pulse the projector fires between the two eyes' pictures with the
 * same lasers DBLE dims, so on dark scenes the glasses can drop out; the rainbow reduction changes the colour sequence of
 * 3D, which some owners want off in 3D.
 *
 * <p>On: when 3D for glasses starts (side by side, top and bottom, frame packing; the family reads it back), Lumen
 * stores the setting as it is, its switch and its level or mode, with the key the vendor keeps it under (input, picture
 * mode, video type: xgimipq.db settings_field_info; no key for the rainbow reduction, one value for every key), then
 * switches it off with the stock row's own setter and reads it back. When 3D ends it writes the stored values back on
 * that key, as soon as that key is on screen again (the vendor also ends 3D on an input change, a signal loss or HDR).
 * The setting switched on meanwhile (the user's own row) stays and nothing is owed any more. What is owed survives the
 * app's restart, a boot after the projector went off in 3D and the option going off (it is the user's value, Lumen only
 * borrowed it). The option Same contrast and DBLE everywhere ({@link PictureHold}) leaves DBLE alone while 3D is on and
 * while Lumen owes it back ({@link #held}), so the 3D off is never taken as the user's value; when 3D ends its held value
 * comes back at once. Plain Java; every call on the family's HAL thread except {@link #option} and {@link #on}.
 */
public final class ThreeDBlack {
    /** The key of the option Turn off DBLE in 3D in the store: 1 on, anything else off. */
    public static final String OPTION = "dble_off_3d";
    /** The key of the option Turn off rainbow reduction in 3D in the store: 1 on, anything else off. */
    public static final String RBE_OPTION = "anti_rbe_off_3d";
    /** The keys Lumen can owe a setting on at once (an input change can end 3D before its key is on screen again). */
    static final int SLOTS = 4;
    private static final String DBLE_SLOT = "dble_3d.", RBE_SLOT = "anti_rbe_3d.";
    private static final int OFF = 0, ON = 1;

    /**
     * A family's setting: its field as the stock row writes it, the 3D read, the reads of the key the vendor keeps it
     * under (none: one value for every key).
     */
    public static final class Setting {
        final PictureHold.Field field;
        final PictureHold.Gate in3d;
        final PictureHold.Read[] where;

        /**
         * {@code field}: the switch, then the level or mode where the model has one (each with the stock row's getter,
         * setter and values), its gate where stock lets the row write; {@code in3d}: the vendor's 3D format is not off
         * (any 3D, also "as 2D"); {@code where}: input, picture mode, video type (DBLE), none (the rainbow reduction).
         */
        public Setting(PictureHold.Field field, PictureHold.Gate in3d, PictureHold.Read... where) {
            this.field = field;
            this.in3d = in3d;
            this.where = where.clone();
        }
    }

    private final PictureHold hold;
    private final PictureHold.Store store;
    /** The option's key in the store and the prefix of what it owes. */
    private final String option, prefix;
    /** The glasses 3D of the last look (HAL thread), null before the first one and after the option came on. */
    private volatile Boolean glasses;

    /** Turn off DBLE in 3D over the family's store, next to its hold (whose triggers then run while this one has work). */
    public ThreeDBlack(PictureHold hold, PictureHold.Store store) {
        this(hold, store, OPTION, DBLE_SLOT);
    }

    private ThreeDBlack(PictureHold hold, PictureHold.Store store, String option, String prefix) {
        this.hold = hold;
        this.store = store;
        this.option = option;
        this.prefix = prefix;
        if (hold != null) hold.also = this::active;
    }

    /**
     * Turn off rainbow reduction in 3D over the family's store (the one of Turn off DBLE in 3D, with keys of its own). No
     * hold: Same contrast and DBLE everywhere holds no rainbow reduction; the family's own triggers run its looks.
     */
    public static ThreeDBlack antiRbe(PictureHold.Store store) {
        return new ThreeDBlack(null, store, RBE_OPTION, RBE_SLOT);
    }

    private int get(String key) { return PictureHold.get(store, key); }

    private boolean put(String key, int v) { return PictureHold.put(store, key, v); }

    /** Whether the option is on (off when nothing is stored). */
    public boolean on() { return get(option) == ON; }

    /**
     * The option's row: stored and read back (false when the store did not take it). On: the next look acts on a 3D
     * that is on already. Off: nothing new is switched off; what is owed still comes back when 3D ends.
     */
    public boolean option(boolean on) {
        if (!put(option, on ? ON : OFF)) return false;
        if (on) glasses = null;
        return true;
    }

    /** Whether a trigger has work here: the option on, or the setting owed back. No vendor call. */
    public boolean active() { return on() || owesAny(); }

    private String slot(int s) { return prefix + s; }

    private String where(int s, int i) { return prefix + s + ".w" + i; }

    private String part(int s, int i) { return prefix + s + ".p" + i; }

    /** Whether the setting is owed on any key (no vendor call). */
    boolean owesAny() {
        for (int s = 0; s < SLOTS; s++) if (get(slot(s)) == ON) return true;
        return false;
    }

    private static int[] read(PictureHold.Read[] where) throws Exception {
        int[] w = new int[where.length];
        for (int i = 0; i < w.length; i++) w[i] = where[i].get();
        return w;
    }

    /** The slot owed on the key {@code w}, or -1. */
    private int owedOn(int[] w) {
        for (int s = 0; s < SLOTS; s++) {
            if (get(slot(s)) != ON) continue;
            boolean same = true;
            for (int i = 0; i < w.length && same; i++) same = get(where(s, i)) == w[i];
            if (same) return s;
        }
        return -1;
    }

    /** Whether the setting is owed on the key on screen; reads the key only while something is owed. */
    boolean owes(PictureHold.Read[] where) throws Exception {
        return owesAny() && owedOn(read(where)) >= 0;
    }

    /**
     * The DBLE field of the option Same contrast and DBLE everywhere: the stock row's, written only while no 3D is on and
     * nothing is owed on the key on screen.
     */
    public PictureHold.Field held(Setting d) {
        return d.field.and(() -> !d.in3d.open() && !owes(d.where));
    }

    /**
     * HAL thread: the 3D the family read now, {@code glasses} = side by side, top and bottom or frame packing (not off,
     * not "as 2D"). At the start of glasses 3D with the option on, the setting off (WRITTEN; SAME when it was off,
     * SKIPPED when stock refuses the row or it is owed already); outside it, the setting given back on the key on screen
     * (WRITTEN; SAME when it is on again; SKIPPED when nothing is owed there). FAILED: the vendor or the store did not
     * take it. At the end of glasses 3D the hold's check of DBLE follows, after the way back.
     */
    public int look(boolean glasses, Setting d) {
        Boolean was = this.glasses;
        this.glasses = glasses;
        if (glasses) {
            if (Boolean.TRUE.equals(was) || !on()) return PictureHold.SKIPPED;
            return safely(() -> enter(d));
        }
        int r = owesAny() ? safely(() -> leave(d)) : PictureHold.SKIPPED;
        if (Boolean.TRUE.equals(was) && hold != null) safely(() -> hold.check(held(d)));
        return r;
    }

    private interface Step { int run() throws Exception; }

    private static int safely(Step s) {
        try {
            return s.run();
        } catch (Exception e) {
            return PictureHold.FAILED;
        }
    }

    private int enter(Setting d) throws Exception {
        int[] w = read(d.where);
        if (owedOn(w) >= 0) return PictureHold.SKIPPED;               // taken already (the app restarted in 3D)
        PictureHold.Field f = d.field;
        if (!f.gate.open()) return PictureHold.SKIPPED;
        PictureHold.Part sw = f.parts[0];
        if (sw.read.get() != ON) return PictureHold.SAME;
        int s = 0;
        while (s < SLOTS && get(slot(s)) == ON) s++;
        if (s == SLOTS) return PictureHold.FAILED;                     // it could not come back
        boolean kept = put(part(s, 0), ON);
        for (int i = 0; i < w.length; i++) kept &= put(where(s, i), w[i]);
        for (int i = 1; i < f.parts.length; i++) {
            int v = f.parts[i].read.get();
            kept &= put(part(s, i), f.parts[i].stock(v) ? v : PictureHold.NONE);
        }
        if (!kept || !put(slot(s), ON)) return PictureHold.FAILED;     // stored before the write: it comes back after a crash too
        sw.write.set(OFF);
        if (sw.read.get() == OFF) return PictureHold.WRITTEN;
        put(slot(s), PictureHold.NONE);
        return PictureHold.FAILED;
    }

    private int leave(Setting d) throws Exception {
        int s = owedOn(read(d.where));
        if (s < 0) return PictureHold.SKIPPED;                         // owed on another key: when it is on screen again
        PictureHold.Field f = d.field;
        if (!f.gate.open()) return PictureHold.SKIPPED;
        if (f.parts[0].read.get() != OFF) {                            // on again: the user's own choice stays
            put(slot(s), PictureHold.NONE);
            return PictureHold.SAME;
        }
        for (int i = 0; i < f.parts.length; i++) {
            int want = get(part(s, i));
            PictureHold.Part p = f.parts[i];
            if (want == PictureHold.NONE || i > 0 && p.read.get() == want) continue;
            p.write.set(want);
            if (p.read.get() != want) return PictureHold.FAILED;       // still owed: the next look tries again
        }
        put(slot(s), PictureHold.NONE);
        return PictureHold.WRITTEN;
    }
}
