// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

/**
 * The vendor's dynamic black switched off at runtime for the DBLE lease ({@link DbleLease}) with a RAM mark of what it
 * was before ("1" on, "0" off, "" not held: the stored DBLE choice never changes), and the DBLE check of Dynamic laser's
 * pause. One lock over the mark, its read and write and the pause's check (HAL thread and binder threads), so a take of
 * the lease in flight is never read half done. The family gives the vendor's switch and the mark; plain Java.
 *
 * <p>Who turned DBLE on decides the pause: only the user's own write of the DBLE row ({@link #user}: the menu, the
 * quick menu, a favourite key) against a module's hold pauses Dynamic laser (no fight). The vendor re-applies the
 * stored DBLE of the picture by itself at a signal or picture mode change (libxgimi "check and %s dynamicblack state",
 * PicturePageSequences.dynamicBlackSet); such a DBLE read on under a hold is {@link Check#RESTORED} and goes off again
 * ({@link #retake}): a pause for it would stop Dynamic laser for good with the first signal change of a user who has DBLE on in
 * his picture mode.
 */
public final class DbleSwitch {
    /** The family's one switch: Dynamic laser's hold and the user's own DBLE row writes meet here. */
    public static final DbleSwitch SHARED = new DbleSwitch();

    /** The vendor's dynamic black: on now, and its runtime switch. */
    public interface Vendor {
        boolean on() throws Exception;

        /** Throws when the vendor refuses. */
        void set(boolean on) throws Exception;
    }

    /** A RAM mark of the vendor's dynamic black before a module took it off: "1" on, "0" off, "" none. */
    public interface Mark {
        String get();

        void set(String v);
    }

    /** What the pause's DBLE check found. */
    public enum Check {
        /** DBLE off, or on because nobody holds it (the rule takes it off again when it acts): no pause. */
        FREE,
        /** The user turned DBLE on against a module's hold: the rule pauses while it stays on (no fight). */
        PAUSE,
        /** DBLE on again under a hold without the user (the vendor re-applied it): no pause, {@link #retake} it. */
        RESTORED
    }

    private final Object lock = new Object();
    private volatile Vendor vendor;
    private volatile Mark mark;
    /** The user turned DBLE on while a module held it off: the rule stays paused while DBLE stays on (no fight). */
    private boolean userOn;

    /** App start: the vendor's switch and the mark (null: no DBLE here); an earlier start's pause is forgotten. */
    public void install(Vendor v, Mark m) {
        synchronized (lock) {
            vendor = v;
            mark = m;
            userOn = false;
        }
    }

    /** The vendor's dynamic black off, its state marked first (never twice: the first mark is the user's). */
    public void off() {
        Vendor v = vendor;
        Mark m = mark;
        if (v == null || m == null) return;
        synchronized (lock) {
            try {
                boolean on = v.on();
                if (m.get().isEmpty()) m.set(on ? "1" : "0");
                if (on) v.set(false);
            } catch (Exception e) {
                // a model without the DBLE row: nothing to take off
            }
        }
    }

    /**
     * The vendor's dynamic black back as it was before the first off, then the mark cleared. When the vendor refuses the mark stays
     * ({@link #owed}), and the lease asks again. A call that it took is enough: whether the picture of now has a dynamic black is its own matter.
     */
    public void back() {
        Vendor v = vendor;
        Mark m = mark;
        if (v == null || m == null) return;
        synchronized (lock) {
            if (m.get().isEmpty()) return;
            try {
                if ("1".equals(m.get())) v.set(true);
                m.set("");
            } catch (Exception e) {
                // stays marked
            }
        }
    }

    /** The mark is still there: a module holds the dynamic black off, or the vendor did not take it back. Never waits for the vendor. */
    public boolean owed() {
        Mark m = mark;
        return m != null && !m.get().isEmpty();
    }

    /**
     * The user wrote the DBLE row and it reads {@code on} now. Under a module's hold his choice becomes the state given
     * back (the mark) and an on pauses Dynamic laser while DBLE stays on (no fight); his off ends that pause. With
     * nobody holding DBLE it is no pause: the rule takes it off again when it acts.
     */
    public void user(boolean on) {
        synchronized (lock) {
            Mark m = mark;
            boolean held = m != null && !m.get().isEmpty();
            if (held) m.set(on ? "1" : "0");
            userOn = held && on;
        }
    }

    /** The pause's DBLE check with the vendor's dynamic black reading {@code on} ({@link Check}). */
    public Check check(boolean on) {
        synchronized (lock) {
            Mark m = mark;
            boolean held = m != null && !m.get().isEmpty();
            if (!on) {
                if (!held) userOn = false;                         // off with nobody holding it: his pause is over
                return Check.FREE;
            }
            if (userOn) return Check.PAUSE;
            return held ? Check.RESTORED : Check.FREE;
        }
    }

    /** The pause's DBLE check on {@code v} now ({@link #check(boolean)}), its read under the lock. */
    public Check check(Vendor v) throws Exception {
        synchronized (lock) {
            return check(v.on());
        }
    }

    /**
     * A DBLE the vendor turned on again by itself while a module holds it off (a signal or picture mode change): off
     * again, and the mark says on (the vendor's own state of the picture on screen, given back at the end). Nothing
     * when the hold ended, the user turned it on, or it is off by now.
     */
    public void retake() {
        Vendor v = vendor;
        Mark m = mark;
        if (v == null || m == null) return;
        synchronized (lock) {
            try {
                if (m.get().isEmpty() || userOn || !v.on()) return;
                m.set("1");
                v.set(false);
            } catch (Exception e) {
                // the next check finds it on again and asks once more
            }
        }
    }
}
