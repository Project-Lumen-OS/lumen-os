// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.OwedCalls;

import java.util.Collections;
import java.util.List;

/**
 * The stock screen displacement page with its pan-tilt head, plain Java over {@link PanTiltHal} (host-tested): newsettings
 * v1.1.42 keystone/view/zoommove/displacement/PtzViewModel (init, onKey, setArrowTint, close) as the RS30 runs it
 * (support_zoom_and_displacement_type 2 = supportPtzDisplace, support_pantilt_type 1). A DPAD key DOWN (and each repeat)
 * first asks translationKst(d, true); when the picture can move it moves one step (translationKst(d, false)); at its
 * edge the head turns that way, once per hold. Every DPAD key UP stops the head (8 after up / down, 5 after left /
 * right), as stock. Lumen on top: the axis that still turns gets its stop too when another arrow is released, and the head
 * is a {@link HeldMotor} (watchdog, a lost stop sent again, a mark for the next process); the watchdog, the focus loss and
 * the close send both stops. Not sent: the reads stock makes only for its data reporter (getCorrectKeystone 12 at open and
 * close, setImageShift). The tint reads of the arrows are the ways of {@link #spot}.
 * 2026-12-09 (RS30 Ultra Max tester: the shift page moves nothing): stock OnlyDisplacementView.dealDispatchKeyEvent sends
 * setKstPrepare(true, 1) at the page's first key DOWN that is not OK / BACK, before that key's translationKst, and
 * close() setKstPrepare(false, 1) after PtzViewModel.close when it was sent (newsettings v1.2.27); the lens shift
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
    /** Its ways are the head commands; it moves while no key UP came yet (stock ptzMoving). */
    private final HeldMotor head;
    /** What a stop sends: both axes, at a key UP the axis of that key and the one that turns. */
    private int[] stops = BOTH;
    private static final int[] BOTH = {PanTiltHal.HEAD_STOP_PAN, PanTiltHal.HEAD_STOP_TILT};
    /** The vendor took the head command. */
    private boolean turns;
    /** Stock !isFirst: setKstPrepare(true, 1) went out at the first key of this page. */
    private boolean prepared;

    /** What a dead process can still owe of this page: the stops of the head. */
    static List<OwedCalls.Close> owed(PanTiltHal head) {
        return Collections.singletonList(new OwedCalls.Close(GeometryOwed.HEAD, () -> {
            head.headMove(PanTiltHal.HEAD_STOP_PAN);
            head.headMove(PanTiltHal.HEAD_STOP_TILT);
        }));
    }

    PanTiltMove(PanTiltHal h, boolean pan) {
        this.h = h;
        this.pan = pan;
        this.head = new HeldMotor(new HeldMotor.Drive() {
            @Override public void start(int command) throws Exception { turns = h.headMove(command); }

            @Override public void stop() throws Exception { send(stops); }
        }, GeometryOwed.mark(GeometryOwed.HEAD), HeldMotor.Written.AFTER_THE_START);
    }

    HeldMotor head() { return head; }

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
        if (!ak) return;
        GeometryOwed.owe(GeometryOwed.MOVE_AK);
        h.moveAkTriggerSet(false);
    }

    /** One key DOWN or repeat (PtzViewModel.onKey ACTION_DOWN, then displacementCheckPoint at the edge). */
    PanTiltStep down(int keyCode) throws Exception {
        int d = direction(keyCode);
        if (d == 0) return PanTiltStep.NONE;
        head.feed();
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
        if (headMoving() || h.translate(d, true) != PanTiltHal.AT_EDGE) return PanTiltStep.EDGE;
        int cmd = headCommand(d);
        if (cmd == 0) return PanTiltStep.EDGE;
        if (ak) h.moveAkTriggerSet(true);
        head.press(cmd);
        return turns ? PanTiltStep.HEAD : PanTiltStep.EDGE;
    }

    /**
     * A DPAD key UP (onKey ACTION_UP): the stop of that arrow for every DPAD key, as stock, then the stop of the axis that
     * still turns when another arrow started it. False for any other key.
     */
    boolean up(int keyCode) throws Exception {
        int d = direction(keyCode);
        if (d == 0) return false;
        int stop = stopCommand(d);
        if (!headMoving()) {
            send(stop);
            return true;
        }
        stops = new int[] {stop, head.way() == PanTiltHal.HEAD_UP || head.way() == PanTiltHal.HEAD_DOWN
                ? PanTiltHal.HEAD_STOP_TILT : PanTiltHal.HEAD_STOP_PAN};
        try {
            head.stop();
        } finally {
            stops = BOTH;
        }
        return true;
    }

    /** The window lost the focus or closes: both stops, also when idle. */
    void stopHead() throws Exception {
        if (!head.stop()) send(BOTH);
    }

    boolean headMoving() { return head.moving(); }

    /** The head may move, and the vendor took the command that turns it. */
    boolean turning() { return head.moving() && turns; }

    /** The panel of these projectors in the corners' pixels. */
    static final int PANEL_W = 3840, PANEL_H = 2160;

    /**
     * Where the picture stands in the panel and which ways it can still go: the corners the vendor has now
     * (DisplayManager 16) and the stock four way check (72 with onlyCheck, as the tint of the stock arrows). Corners that
     * the vendor does not answer are unknown, a way that it does not answer is closed. The head has no position to read.
     */
    PictureSpot spot(Hal corners) {
        int[] c;
        try {
            c = Keystone.corners(corners.keystoneGet());
        } catch (Exception e) {
            c = null;
        }
        int[] way = new int[4];
        for (int d = PanTiltHal.UP; d <= PanTiltHal.RIGHT; d++) {
            try {
                way[d - 1] = h.translate(d, true);
            } catch (Exception e) {
                way[d - 1] = PanTiltHal.AT_EDGE;
            }
        }
        return PictureSpot.of(c, PANEL_W, PANEL_H, PictureSpot.ways(way[0], way[1], way[2], way[3]));
    }

    /**
     * PtzViewModel.close: the head stops first (Lumen), then temporarySwitchTrigger(2, true) when it was paused, then
     * OnlyDisplacementView.close's setKstPrepare(false, 1) when the first key sent true.
     */
    void close() throws Exception {
        try {
            stopHead();
        } finally {
            try {
                if (ak) GeometryOwed.resumeMoveAk(GeometryOwed.MOVE_AK, () -> h.moveAkTriggerSet(true));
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
    private void send(int... stops) throws Exception {
        Exception failed = null;
        for (int i = 0; i < stops.length; i++) {
            if (i > 0 && stops[i] == stops[0]) continue;
            try {
                h.headMove(stops[i]);
            } catch (Exception e) {
                if (failed == null) failed = e;
            }
        }
        if (failed != null) throw failed;
    }
}
