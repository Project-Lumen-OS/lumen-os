// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dble;

/**
 * The vendor's dynamic black switched off at runtime for the DBLE lease ({@link DbleLease}) with a RAM mark of what it
 * was before ("1" on, "0" off, "" not held: the stored DBLE choice never changes), and the DBLE check of Dynamic laser's
 * pause. One lock over the mark, its read and write and the pause's check (HAL thread and binder threads), so a take of
 * the lease in flight is never read half done. The family gives the vendor's switch and the mark; plain Java.
 */
public final class DbleSwitch {
    /** The vendor's dynamic black: on now, and its runtime switch. */
    public interface Vendor {
        boolean on() throws Exception;

        void set(boolean on) throws Exception;
    }

    /** A RAM mark of the vendor's dynamic black before a module took it off: "1" on, "0" off, "" none. */
    public interface Mark {
        String get();

        void set(String v);
    }

    private final Object lock = new Object();
    private volatile Vendor vendor;
    private volatile Mark mark;
    /** Someone turned DBLE on while a module held it off: the rule stays paused while DBLE stays on (no fight). */
    private boolean turnedOn;

    /** App start: the vendor's switch and the mark (null: no DBLE here); an earlier start's pause is forgotten. */
    public void install(Vendor v, Mark m) {
        synchronized (lock) {
            vendor = v;
            mark = m;
            turnedOn = false;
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

    /** The vendor's dynamic black back as it was before the first off, then the mark cleared. */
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
                // stays marked: the next app start tries again
            }
        }
    }

    /**
     * The pause's DBLE check with the vendor's dynamic black reading {@code on}: DBLE on is a pause only when someone
     * turned it on against a module's hold (the mark is set), and then it stays a pause while DBLE stays on, also after
     * the hold ended (no fight); DBLE off while nobody holds it ends that. A DBLE that is on because no module holds it
     * (the rule paused for HDR gave it back) is the user's own and no pause: the rule takes it off again when it acts.
     */
    public boolean turnedOn(boolean on) {
        synchronized (lock) {
            Mark m = mark;
            boolean held = m != null && !m.get().isEmpty();
            if (on && held) turnedOn = true;
            else if (!on && !held) turnedOn = false;
            return on && turnedOn;
        }
    }

    /** The pause's DBLE check on {@code v} now ({@link #turnedOn}), its read under the lock. */
    public boolean turnedOn(Vendor v) throws Exception {
        synchronized (lock) {
            return turnedOn(v.on());
        }
    }
}
