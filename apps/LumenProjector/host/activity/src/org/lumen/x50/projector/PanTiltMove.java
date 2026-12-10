// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The stock screen displacement page with its pan-tilt head, plain Java over {@link PanTiltHal} (host-tested): newsettings
 * v1.1.42 keystone/view/zoommove/displacement/PtzViewModel (init, onKey, setArrowTint, close) as the RS30 runs it
 * (support_zoom_and_displacement_type 2 = supportPtzDisplace, support_pantilt_type 1). A DPAD key DOWN (and each repeat)
 * first asks translationKst(d, true); when the picture can move it moves one step (translationKst(d, false)); at its
 * edge the head turns that way, once per hold. Every DPAD key UP stops the head (8 after up / down, 5 after left /
 * right), as stock. Lumen on top: the axis that still turns gets its stop too when another arrow is released, the move
 * flag drops only after the stops went out (a failed stop is tried again), and the watchdog, the focus loss and the
 * close send both stops. Not sent: the reads stock makes only for its data reporter (getCorrectKeystone 12 at open and
 * close, setImageShift) and the tint reads of the three other arrows.
 * 2026-12-09 (RS30 Ultra Max tester: the shift page moves nothing): stock OnlyDisplacementView.dealDispatchKeyEvent sends
 * setKstPrepare(true, 1) at the page's first key DOWN that is not OK / BACK, before that key's translationKst, and
 * close() setKstPrepare(false, 1) after PtzViewModel.close when it was sent (newsettings v1.2.27, jadx); the lens shift
 * page (LensHold) already did, this page did not.
 */
final class PanTiltMove {
    /** Stock numpad aliases of left / right on this page (PtzViewModel.onKey 149 / 153). */
    static final int KEY_NUMPAD_4 = 149;
    static final int KEY_NUMPAD_6 = 153;
    static final int KEY_UP = 19, KEY_DOWN = 20, KEY_LEFT = 21, KEY_RIGHT = 22;

    private final PanTiltHal h;
    /** The head may pan left / right too (stock: not when support_pantilt_type is 3). */
    private final boolean pan;
    /** Stock mAkStatus: auto keystone after a move was on when the page opened. */
    private boolean ak;
    /** Stock ptzMoving: a head command is out and no key UP came yet. */
    private boolean headMoving;
    private int headDirection;
    /** Stock !isFirst: setKstPrepare(true, 1) went out at the first key of this page. */
    private boolean prepared;
    /** How often in a row a failed stop is tried again (MoveActivity's watchdog) before only close and focus loss are left. */
    static final int STOP_RETRIES = 5;
    private int retries;

    PanTiltMove(PanTiltHal h, boolean pan) {
        this.h = h;
        this.pan = pan;
    }

    /** The translationKst direction of a key (PtzViewModel.onKey), 0 for any other key. */
    static int direction(int keyCode) {
        switch (keyCode) {
            case KEY_UP: return PanTiltHal.UP;
            case KEY_DOWN: return PanTiltHal.DOWN;
            case KEY_LEFT: case KEY_NUMPAD_4: return PanTiltHal.LEFT;
            case KEY_RIGHT: case KEY_NUMPAD_6: return PanTiltHal.RIGHT;
            default: return 0;
        }
    }

    /** The head command of a direction (setArrowTint), 0 when the head does not turn that way. */
    int headCommand(int direction) {
        switch (direction) {
            case PanTiltHal.UP: return PanTiltHal.HEAD_UP;
            case PanTiltHal.DOWN: return PanTiltHal.HEAD_DOWN;
            case PanTiltHal.LEFT: return pan ? PanTiltHal.HEAD_LEFT : 0;
            case PanTiltHal.RIGHT: return pan ? PanTiltHal.HEAD_RIGHT : 0;
            default: return 0;
        }
    }

    /** The stop after a direction (onKey ACTION_UP): 8 after up / down, 5 after left / right. */
    static int stopCommand(int direction) {
        return direction == PanTiltHal.UP || direction == PanTiltHal.DOWN ? PanTiltHal.HEAD_STOP_TILT : PanTiltHal.HEAD_STOP_PAN;
    }

    /** PtzViewModel.init: getAccTriggerAK(); when on, temporarySwitchTrigger(2, false) while the page is open. */
    void open() throws Exception {
        ak = h.moveAk();
        if (ak) h.moveAkTriggerSet(false);
    }

    /** One key DOWN or repeat (PtzViewModel.onKey ACTION_DOWN, then displacementCheckPoint at the edge). */
    PanTiltStep down(int keyCode) throws Exception {
        int d = direction(keyCode);
        if (d == 0) return PanTiltStep.NONE;
        if (!prepared) {
            prepared = true;
            GeometryOwed.owe(GeometryOwed.prepare(Hal.PREPARE_SHIFT));
            h.kstPrepare(true, Hal.PREPARE_SHIFT);
        }
        int r = h.translate(d, true);
        boolean can = r == PanTiltHal.CAN_MOVE;
        if (can) r = h.translate(d, false);
        if (can && r != PanTiltHal.AT_EDGE) {
            if (ak) h.moveAkTriggerSet(false);
            return PanTiltStep.SHIFTED;
        }
        if (headMoving || h.translate(d, true) != PanTiltHal.AT_EDGE) return PanTiltStep.EDGE;
        int cmd = headCommand(d);
        if (cmd == 0) return PanTiltStep.EDGE;
        headMoving = true;
        headDirection = d;
        retries = 0;
        if (ak) h.moveAkTriggerSet(true);
        h.headMove(cmd);
        return PanTiltStep.HEAD;
    }

    /**
     * A DPAD key UP (onKey ACTION_UP): the stop of that arrow for every DPAD key, as stock, then the stop of the axis that
     * still turns when another arrow started it. False for any other key.
     */
    boolean up(int keyCode) throws Exception {
        int d = direction(keyCode);
        if (d == 0) return false;
        int stop = stopCommand(d);
        stops(stop, headMoving ? stopCommand(headDirection) : stop);
        headMoving = false;
        return true;
    }

    /** No key repeat came in time, a stop failed, the window lost the focus or closes: both stops, also when idle. */
    void stopHead() throws Exception {
        stops(PanTiltHal.HEAD_STOP_PAN, PanTiltHal.HEAD_STOP_TILT);
        headMoving = false;
    }

    /** After a stop: true when it failed (the head may still turn) and the watchdog may try again, STOP_RETRIES in a row. */
    boolean retryStop() {
        return headMoving && retries++ < STOP_RETRIES;
    }

    boolean headMoving() { return headMoving; }

    /**
     * PtzViewModel.close: the head stops first (Lumen), then temporarySwitchTrigger(2, true) when it was paused, then
     * OnlyDisplacementView.close's setKstPrepare(false, 1) when the first key sent true.
     */
    void close() throws Exception {
        try {
            stopHead();
        } finally {
            try {
                if (ak) h.moveAkTriggerSet(true);
                ak = false;
            } finally {
                if (prepared) {
                    prepared = false;
                    h.kstPrepare(false, Hal.PREPARE_SHIFT);
                    GeometryOwed.paid(GeometryOwed.prepare(Hal.PREPARE_SHIFT));
                }
            }
        }
    }

    /** Each stop once (an equal second one is skipped), all of them even when one fails, then the first failure. */
    private void stops(int first, int second) throws Exception {
        Exception failed = null;
        for (int cmd : first == second ? new int[]{first} : new int[]{first, second}) {
            try {
                h.headMove(cmd);
            } catch (Exception e) {
                if (failed == null) failed = e;
            }
        }
        if (failed != null) throw failed;
    }
}
