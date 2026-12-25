// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.ShiftRange;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.geometry.Way;

/**
 * The lens shift page of the stock X50 zoom and lens shift screen (plain Java, host-tested, one thread: the screen's
 * worker). Stock: ZoomMoveView's DisplacementView with isOnlyTiltShiftLens true -> TiltShiftLensViewModel.setShiftAdjust
 * (newsettings com/xgimi/keystone/view/zoommove/displacement/TiltShiftLensViewModel.java 152-243): a key DOWN with
 * repeat 0 reads getProjectorPutMode() (DisplayManager 3) and sends setTiltShiftMove(direction, 0f), the key UP
 * setTiltShiftMove(5, 0f) (the stop) followed by setTiltShiftCompensation() (MiddleWareApi.setTiltShiftMove, type 5);
 * repeats send nothing. Directions, put mode 0 / 2 (front, rear desk): UP 1, DOWN 2, LEFT 3, RIGHT 4; else (ceiling):
 * UP 2, DOWN 1, LEFT 4, RIGHT 3. support_tiltshift_type 2 on the X50 = left / right supported. The first key of the
 * page (not OK / BACK) sends setKstPrepare(true, 1), the page hiding or closing setKstPrepare(false, 1) after a key.
 *
 * Lumen additions, all of them stops (as the core HeldMotor): a repeat only feeds the watchdog, which stops the lens when
 * neither a repeat nor the UP comes within WATCHDOG_MS; a failed stop stays pending (moving() true) and is retried;
 * focus loss and closing stop a moving lens; a different direction while moving stops first. The vendor stops the
 * motor at the end of travel by itself (stock shows its callback as a toast; Lumen has no callback and shows none).
 * Fine steps (off on every page open, the short gear switches them on the shift page): {@link #nudge}.
 */
final class LensHold {
    /** No key repeat and no UP for this long while moving: stop (the first repeat comes after ~400-500 ms). */
    static final long WATCHDOG_MS = 700;
    static final long STOP_RETRY_MS = 200;
    static final int STOP_RETRIES = 10;
    /**
     * Fine steps (the community's ask for finer shift): at most one fine press every FINE_GAP_MS (held keys
     * repeat; a counted move of 20 steps takes ~25 ms at 800 steps a second, the vendor refuses one while another
     * runs), and the stock setTiltShiftCompensation once the presses stopped for FINE_SETTLE_MS.
     */
    static final long FINE_GAP_MS = 150;
    static final long FINE_SETTLE_MS = 300;

    private final Hal h;
    /** The setTiltShiftMove type while the lens may move (also while a failed stop is pending), else -1. */
    private int moving = -1;
    private boolean prepared;
    /** A fine press went out since the last setTiltShiftCompensation. */
    private boolean nudged;

    LensHold(Hal h) {
        this.h = h;
    }

    boolean moving() {
        return moving >= 0;
    }

    boolean prepared() {
        return prepared;
    }

    /** The stock direction of a key for a put mode (DisplayManager 3). */
    static int direction(Way k, int putMode) {
        boolean front = Placement.isDesk(putMode);
        switch (k) {
            case UP: return front ? Hal.SHIFT_UP : Hal.SHIFT_DOWN;
            case DOWN: return front ? Hal.SHIFT_DOWN : Hal.SHIFT_UP;
            case LEFT: return front ? Hal.SHIFT_LEFT : Hal.SHIFT_RIGHT;
            case RIGHT: return front ? Hal.SHIFT_RIGHT : Hal.SHIFT_LEFT;
            default: throw new IllegalArgumentException("shift key " + k);
        }
    }

    /** Any key DOWN of the page but OK / BACK (stock DisplacementView isFirst): setKstPrepare(true, 1) once. */
    void firstKey() throws Exception {
        if (prepared) return;
        prepared = true;
        GeometryOwed.owe(GeometryOwed.prepare(Hal.PREPARE_SHIFT));
        h.kstPrepare(true, Hal.PREPARE_SHIFT);
    }

    /**
     * An arrow key DOWN (repeat 0): the put mode read, then the move. The same direction while moving sends nothing; a
     * different one stops first. Marked moving before the call, so a call that fails half way still gets its stop.
     */
    void press(Way k) throws Exception {
        firstKey();
        int d = direction(k, h.putMode());
        if (moving == d) return;
        if (moving >= 0) stop();
        moving = d;
        h.shiftMove(d);
    }

    /**
     * The key UP, the watchdog, focus loss or closing: setTiltShiftMove(5, 0f) then setTiltShiftCompensation() when a
     * move may run; the state clears only after the stop went through; false = nothing was moving.
     */
    boolean stop() throws Exception {
        if (moving < 0) return false;
        h.shiftMove(Hal.SHIFT_STOP);
        moving = -1;
        nudged = false;                                              // the compensation below covers the fine presses too
        h.shiftCompensation();
        return true;
    }

    /**
     * One fine press (the shift page with fine steps on): the put mode and the two position reads, then the
     * counted twin of the held move, setTiltShiftMove(type + 17, SHIFT_FINE_STEPS): the motor runs exactly that many
     * steps and stops by itself. The counted move has no end check of its own (the vendor library runs the steps), so nothing goes
     * toward an end the range read shows spent (ShiftRange, the stock arrows' rule); a held move still running stops
     * first. False when nothing was sent.
     */
    boolean nudge(Way k) throws Exception {
        firstKey();
        int put = h.putMode();
        if (spent(k, ShiftRange.of(h.shiftPosition(0), h.shiftPosition(1), put))) return false;
        if (moving >= 0) stop();
        nudged = true;                                               // before the call: one failing half way still settles
        h.shiftSteps(direction(k, put) + Hal.SHIFT_STEPS_OFFSET, Hal.SHIFT_FINE_STEPS);
        return true;
    }

    /** The end the picture would leave toward on a press of {@code k} is reached (ShiftRange is put-mode oriented). */
    static boolean spent(Way k, ShiftRange at) {
        switch (k) {
            case UP: return at.atTop();
            case DOWN: return at.atBottom();
            case LEFT: return at.atLeft();
            case RIGHT: return at.atRight();
            default: throw new IllegalArgumentException("shift key " + k);
        }
    }

    /** The fine presses stopped (FINE_SETTLE_MS) or the page goes: setTiltShiftCompensation() once, as after a stop. */
    boolean settle() throws Exception {
        if (!nudged) return false;
        nudged = false;
        h.shiftCompensation();
        return true;
    }

    /** The page hides: stock onDisplacePageHide, setKstPrepare(false, 1) after a key (a moving lens stops first). */
    void hide() throws Exception {
        Exception first = null;
        try {
            stop();
        } catch (Exception e) {
            first = e;
        }
        try {
            settle();
        } catch (Exception e) {
            if (first == null) first = e;
        }
        if (prepared) {
            prepared = false;
            h.kstPrepare(false, Hal.PREPARE_SHIFT);
            GeometryOwed.paid(GeometryOwed.prepare(Hal.PREPARE_SHIFT));
        }
        if (first != null) throw first;
    }
}
