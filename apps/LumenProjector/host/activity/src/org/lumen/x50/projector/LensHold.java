// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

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
 * Lumen additions, all of them stops (as FocusHold): a repeat only feeds the watchdog, which stops the lens when
 * neither a repeat nor the UP comes within WATCHDOG_MS; a failed stop stays pending (moving() true) and is retried;
 * focus loss and closing stop a moving lens; a different direction while moving stops first. The vendor stops the
 * motor at the end of travel by itself (stock shows its callback as a toast; Lumen has no callback and shows none).
 */
final class LensHold {
    /** No key repeat and no UP for this long while moving: stop (the first repeat comes after ~400-500 ms). */
    static final long WATCHDOG_MS = 700;
    static final long STOP_RETRY_MS = 200;
    static final int STOP_RETRIES = 10;

    private final Hal h;
    /** The setTiltShiftMove type while the lens may move (also while a failed stop is pending), else -1. */
    private int moving = -1;
    private boolean prepared;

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
    static int direction(LensKey k, int putMode) {
        boolean front = putMode == Hal.PUT_FRONT_DESK || putMode == Hal.PUT_REAR_DESK;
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
    void press(LensKey k) throws Exception {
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
        if (prepared) {
            prepared = false;
            h.kstPrepare(false, Hal.PREPARE_SHIFT);
            GeometryOwed.paid(GeometryOwed.prepare(Hal.PREPARE_SHIFT));
        }
        if (first != null) throw first;
    }
}
