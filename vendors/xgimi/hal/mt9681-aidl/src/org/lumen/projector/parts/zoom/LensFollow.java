// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import org.lumen.projector.geometry.LensSpot;
import org.lumen.projector.geometry.ShiftIo;

/**
 * Follows the lens shift with the vendor's own reads until it rests, whoever moved it: a held key, a stop after which it
 * coasts, the keystone reset that sends it home (plain Java, the thread of the cards). One {@link #read} is where the lens
 * stands (98, both axes, by the put mode) and whether it moves (97, both axes); a lens whose position changed between two
 * reads moved, also when 97 says nothing. A read that fails is unknown, not the last or the middle position.
 */
final class LensFollow {
    /** The next read of a lens that may still move. */
    static final long EVERY_MS = 300;
    /** After a stop: the first read, and one more that shows whether the lens coasts. */
    static final int AFTER_A_STOP = 2;
    /** After the reset: the vendor puts back other values before the lens starts its way home. */
    static final int AFTER_A_RESET = 10;
    /** A lens that the vendor calls moving but that stands still for so many reads: its word is worth nothing here. */
    static final int STILL = 10;

    /** What the screen says of the lens. */
    enum State { MOVES, AT_END, REFUSED, UNKNOWN, RESTS }

    interface Read<T> { T get() throws Exception; }

    private final ZoomHal h;
    private LensSpot last = LensSpot.UNKNOWN;
    private boolean first = true, moved;
    private int left, still;

    LensFollow(ZoomHal h) { this.h = h; }

    /** The screen or the page of the lens comes up: where it stood before is of no interest. */
    void open() {
        first = true;
        last = LensSpot.UNKNOWN;
        begin(1);
    }

    /** Something may move the lens from now on: at least {@code reads} reads. */
    void begin(int reads) {
        left = reads;
        still = 0;
        moved = false;
    }

    /** What the vendor answers now. */
    LensSpot read() {
        Integer put = answer(h::putMode);
        String horizontal = answer(() -> h.shiftPosition(0)), vertical = answer(() -> h.shiftPosition(1));
        LensSpot.Motion motion = LensSpot.motion(answer(() -> h.shiftMoving(0)), answer(() -> h.shiftMoving(1)));
        LensSpot now = put == null ? LensSpot.UNKNOWN.with(motion) : LensSpot.of(horizontal, vertical, put, motion);
        boolean changed = !now.samePlace(last);
        if (changed && !first && now.known() && last.known()) now = now.with(LensSpot.Motion.MOVES);
        still = changed ? 0 : still + 1;
        if (now.moves() && still >= STILL) now = now.with(LensSpot.Motion.UNKNOWN);
        moved |= now.moves();
        first = false;
        left--;
        last = now;
        return now;
    }

    /** The lens may still move ({@code held}: our key moves it): read again after {@link #EVERY_MS}. */
    boolean again(boolean held) { return held || left > 0 || last.moves(); }

    /** After a read: the lens as the vendor's answers show it, and what became of the last arrow of {@code lens}. */
    State state(LensHold lens) {
        if (last.moves()) return State.MOVES;
        if (lens.pressed() != null && ShiftIo.atEnd(last, lens.pressed())) return State.AT_END;
        if (lens.refused() && !moved) return State.REFUSED;
        if (!last.known()) return State.UNKNOWN;
        return last.atEnd() ? State.AT_END : State.RESTS;
    }

    private static <T> T answer(Read<T> r) {
        try {
            return r.get();
        } catch (Exception e) {
            return null;
        }
    }
}
