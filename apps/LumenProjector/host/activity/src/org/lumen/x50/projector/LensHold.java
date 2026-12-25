// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.LensSpot;
import org.lumen.projector.geometry.HeldMotor;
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
 * Lumen additions, all of them stops: the lens is a {@link HeldMotor} (watchdog, a lost stop sent again, a mark for the
 * next process), focus loss and closing stop a moving lens, a different direction while moving stops first. The vendor
 * stops the motor at the end of travel by itself (stock shows its callback as a toast; Lumen has no callback and shows none).
 * Fine steps (off on every page open, the short gear switches them on the shift page): {@link #nudge}.
 */
final class LensHold {
    /**
     * Fine steps (the community's ask for finer shift): at most one fine press every FINE_GAP_MS (held keys
     * repeat; a counted move of 20 steps takes ~25 ms at 800 steps a second, the vendor refuses one while another
     * runs), and the stock setTiltShiftCompensation once the presses stopped for FINE_SETTLE_MS.
     */
    static final long FINE_GAP_MS = 150;
    static final long FINE_SETTLE_MS = 300;

    private final ZoomHal h;
    /** Its ways are the setTiltShiftMove types. */
    private final HeldMotor motor;
    private boolean prepared;
    /** The last arrow, null = none since the page opened or the reset; the vendor answered no to its move. */
    private Way pressed;
    private boolean refused;
    /** A fine press went out since the last setTiltShiftCompensation. */
    private boolean nudged;

    LensHold(ZoomHal h) {
        this.h = h;
        this.motor = new HeldMotor(new HeldMotor.Drive() {
            @Override public void start(int type) throws Exception { refused = !h.shiftMove(type); }

            @Override public void stop() throws Exception { h.shiftMove(Hal.SHIFT_STOP); }
        }, GeometryOwed.mark(GeometryOwed.SHIFT), HeldMotor.Written.AFTER_THE_START);
    }

    HeldMotor motor() {
        return motor;
    }

    /** The lens may move: a key is held, or its stop did not go through yet. */
    boolean moving() {
        return motor.moving();
    }

    Way pressed() {
        return pressed;
    }

    /** The vendor answered no to the last arrow. Whether the lens stood still all the same only a read can say. */
    boolean refused() {
        return refused;
    }

    /** The keystone reset, the end of the page: the last arrow is of no interest any more. */
    void forget() {
        pressed = null;
        refused = false;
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
     * different one stops first.
     */
    void press(Way k) throws Exception {
        firstKey();
        forget();
        pressed = k;
        int d = direction(k, h.putMode());
        if (motor.running() && motor.way() != d) stop();
        motor.press(d);
    }

    /**
     * The key UP, focus loss or closing: setTiltShiftMove(5, 0f) then setTiltShiftCompensation() when a move may run; the
     * compensation waits for a stop that went through; false = nothing was moving.
     */
    boolean stop() throws Exception {
        return stopped(motor.stop());
    }

    /** The motor's timer: no key repeat and no UP, or a lost stop once more. */
    boolean timeUp() throws Exception {
        return stopped(motor.timeUp());
    }

    private boolean stopped(boolean stopped) throws Exception {
        if (!stopped) return false;
        nudged = false;                                              // the compensation below covers the fine presses too
        h.shiftCompensation();
        return true;
    }

    /**
     * One fine press (the shift page with fine steps on): the put mode and the two position reads, then the
     * counted twin of the held move, setTiltShiftMove(type + 17, SHIFT_FINE_STEPS): the motor runs exactly that many
     * steps and stops by itself. The counted move has no end check of its own (the vendor library runs the steps), so nothing goes
     * toward an end the range read shows spent (LensSpot, the stock arrows' rule), nor from a position that is unknown; a
     * held move still running stops first. False when nothing was sent.
     */
    boolean nudge(Way k) throws Exception {
        firstKey();
        forget();
        pressed = k;
        int put = h.putMode();
        LensSpot at = LensSpot.of(h.shiftPosition(0), h.shiftPosition(1), put, LensSpot.Motion.UNKNOWN);
        if (!at.known() || spent(k, at)) return false;
        if (motor.running()) stop();
        nudged = true;                                               // before the call: one failing half way still settles
        refused = !h.shiftSteps(direction(k, put) + Hal.SHIFT_STEPS_OFFSET, Hal.SHIFT_FINE_STEPS);
        return true;
    }

    /** The end the picture would leave toward on a press of {@code k} is reached (LensSpot is put-mode oriented). */
    static boolean spent(Way k, LensSpot at) {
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
        forget();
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
