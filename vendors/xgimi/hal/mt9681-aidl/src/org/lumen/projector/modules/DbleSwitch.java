// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import java.util.function.Supplier;

import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.projector.picture.PictureHolds;

/**
 * The vendor's dynamic black switched off for the DBLE lease ({@link DbleLease}), and the DBLE check of Dynamic laser's pause. The vendor stores
 * each off for the input, the picture mode and the video type on screen, as if the user had chosen it, so what he had there is owed on the disk
 * under that key and goes back when that picture is on screen again: the one debt that Turn off DBLE in 3D has too ({@link ThreeDBlack#lend}).
 * One lock over the calls and the pause's check (HAL thread and binder threads), so a take of the lease in flight is never read half done. The
 * family gives the vendor's switch with its key; plain Java.
 *
 * <p>Who turned DBLE on decides the pause: only the user's own write of the DBLE row ({@link #user}: the menu, the
 * quick menu, a favourite key) against a module's hold pauses Dynamic laser (no fight). The vendor re-applies the
 * stored DBLE of the picture by itself at a signal or picture mode change (libxgimi "check and %s dynamicblack state",
 * PicturePageSequences.dynamicBlackSet); such a DBLE read on under a hold is {@link Check#RESTORED} and goes off again
 * ({@link #retake}): a pause for it would stop Dynamic laser for good with the first signal change of a user who has DBLE on in
 * his picture mode.
 */
public final class DbleSwitch implements DbleLease.Dble {
    /** The family's one switch: Dynamic laser's hold and the user's own DBLE row writes meet here. */
    public static final DbleSwitch SHARED = new DbleSwitch();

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
    private volatile Supplier<ThreeDBlack.Setting> dble = () -> null;
    /** The user turned DBLE on while a module held it off: the rule stays paused while DBLE stays on (no fight). */
    private boolean userOn;

    /** App start: the vendor's switch with its key (null from it: no DBLE here); an earlier start's pause is forgotten. */
    public void install(Supplier<ThreeDBlack.Setting> dble) {
        synchronized (lock) {
            this.dble = dble;
            userOn = false;
        }
    }

    /** Who keeps what is owed: the store and the debts of Turn off DBLE in 3D. */
    private static ThreeDBlack debts() { return PictureHolds.threeD(); }

    /** The vendor's dynamic black off. What the user had is on the disk before that. */
    @Override public void off() {
        synchronized (lock) {
            debts().lend(dble.get());
        }
    }

    /**
     * No module wants it off any more: what the user had in the picture on screen comes back, that of another picture when it is on screen again.
     * What the vendor does not take stays owed ({@link #owed}), and the lease asks again.
     */
    @Override public void back() {
        synchronized (lock) {
            debts().giveBack(dble.get());
        }
    }

    /** The dynamic black of the user is still off in one of his pictures. Never waits for the vendor. */
    @Override public boolean owed() { return debts().owesAny(); }

    /**
     * The user wrote the DBLE row and it reads {@code on} now. His choice is his value of this picture from now on, so nothing is owed there. Under
     * a module's hold an on pauses Dynamic laser while DBLE stays on (no fight); his off ends that pause. With
     * nobody holding DBLE it is no pause: the rule takes it off again when it acts.
     */
    public void user(boolean on) {
        synchronized (lock) {
            userOn = on && debts().lent();
            ThreeDBlack.Setting d = dble.get();
            if (d != null) debts().chose(d);
        }
    }

    /** The pause's DBLE check, with the vendor's dynamic black as it reads now ({@link Check}). */
    public Check check() throws Exception {
        synchronized (lock) {
            ThreeDBlack.Setting d = dble.get();
            boolean held = debts().lent();
            if (d == null || !d.on()) {
                if (!held) userOn = false;                         // off with nobody holding it: his pause is over
                return Check.FREE;
            }
            if (userOn) return Check.PAUSE;
            return held ? Check.RESTORED : Check.FREE;
        }
    }

    /**
     * A DBLE the vendor turned on again by itself while a module holds it off (a signal or picture mode change): off
     * again, and what the user has in the picture on screen is owed too. True when it had to be switched. Nothing
     * when the hold ended, the user turned it on, or it is off, which is one read of the vendor.
     */
    @Override public boolean retake() {
        synchronized (lock) {
            return debts().lent() && !userOn && debts().lend(dble.get()) == PictureHold.WRITTEN;
        }
    }
}
