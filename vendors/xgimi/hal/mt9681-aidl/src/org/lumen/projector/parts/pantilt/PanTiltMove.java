// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.pantilt;

import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.Way;

import java.util.Collections;
import java.util.List;

/**
 * The stock screen displacement (move_only) with its pan-tilt head where there is one ({@link PanTiltShift}), plain Java over {@link PanTiltHal}: newsettings
 * v1.1.42 keystone/view/zoommove/displacement/PtzViewModel (init, onKey, setArrowTint, close) as a projector on a head with motors runs it
 * (support_kst_translation 2 = supportPtzDisplace, support_pantilt_type 2, or 3 for up and down alone). A DPAD key DOWN (and each repeat)
 * first asks translationKst(d, true); when the picture can move it moves one step (translationKst(d, false)); at its
 * edge the head turns that way, once per hold. Every DPAD key UP stops the head (8 after up / down, 5 after left /
 * right), as stock. Lumen on top: the axis that still turns gets its stop too when another arrow is released, and the head
 * is a {@link HeldMotor} (watchdog, a lost stop sent again, a mark for the next process); the watchdog, the focus loss and
 * the close send both stops. Not sent: the reads stock makes only for its data reporter (getCorrectKeystone 12 at open and
 * close, setImageShift). The tint reads of the arrows are the ways of {@link #spot}.
 * As the stock's OnlyDisplacementView the page sends setKstPrepare(true, 1) before the translationKst of its first key that is not OK or BACK, and
 * setKstPrepare(false, 1) at its end if it did. Without it the picture does not move.
 * The X50 and the TITAN (support_pantilt_type 0) and the RS30 and the Dangbei S9 (1, a stand that is moved by hand) have the same page without
 * such a head: the same calls, but nothing for the head. The feature.xml of the S9 has support_kst_translation 0, the shift in the panel alone, so its stock sends nothing
 * there. Lumen did until 1.0.10-beta6, and in a report of an S9 38 turns left its angle where it was.
 */
public final class PanTiltMove {
    /** What of the projector turns past the edge of the panel. */
    public enum Head {
        NONE,
        /** Up and down alone (support_pantilt_type 3). */
        TILTS,
        /** Left and right too. */
        PANS
    }

    private final PanTiltHal h;
    private final Head turnable;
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

    /**
     * What a dead process can still owe of this page: the stops of the head. Null = there is none, and what an earlier version of the app owes is paid with nothing:
     * it told stands that are moved by hand to turn.
     */
    public static List<OwedCalls.Close> owed(PanTiltHal head) {
        return Collections.singletonList(new OwedCalls.Close(GeometryOwed.HEAD, () -> {
            if (head == null) return;
            head.headMove(PanTiltHal.HEAD_STOP_PAN);
            head.headMove(PanTiltHal.HEAD_STOP_TILT);
        }));
    }

    public PanTiltMove(PanTiltHal h, Head turnable) {
        this.h = h;
        this.turnable = turnable;
        this.head = new HeldMotor(new HeldMotor.Drive() {
            @Override public void start(int command) throws Exception { turns = h.headMove(command); }

            @Override public void stop() throws Exception { send(stops); }
        }, GeometryOwed.mark(GeometryOwed.HEAD), HeldMotor.Written.AFTER_THE_START);
    }

    public HeldMotor head() { return head; }

    /** The translationKst direction of an arrow (PtzViewModel.onKey). */
    static int direction(Way way) {
        switch (way) {
            case UP: return PanTiltHal.UP;
            case DOWN: return PanTiltHal.DOWN;
            case LEFT: return PanTiltHal.LEFT;
            default: return PanTiltHal.RIGHT;
        }
    }

    /** The head command of a direction (setArrowTint), 0 when the head does not turn that way. */
    int headCommand(int direction) {
        if (turnable == Head.NONE) return 0;
        boolean pan = turnable == Head.PANS;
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
    public void open() throws Exception {
        ak = (GeometryOwed.moveAkPaused() || h.moveAk()) && GeometryOwed.pauseMoveAk(GeometryOwed.MOVE_AK);
        if (ak) h.moveAkTriggerSet(false);
    }

    /** One arrow down or its repeat (PtzViewModel.onKey ACTION_DOWN, then displacementCheckPoint at the edge). */
    public PanTiltStep down(Way way) throws Exception {
        int d = direction(way);
        head.feed();
        if (!prepared) {
            GeometryOwed.mustOwe(GeometryOwed.prepare(GeometryHal.PREPARE_SHIFT));
            prepared = true;
            h.kstPrepare(true, GeometryHal.PREPARE_SHIFT);
        }
        int r = h.translate(d, true);
        boolean can = r == PanTiltHal.CAN_MOVE;
        if (can) r = h.translate(d, false);
        if (can && r != PanTiltHal.AT_EDGE) {
            if (ak) h.moveAkTriggerSet(false);
            return PanTiltStep.SHIFTED;
        }
        int cmd = headCommand(d);
        if (cmd == 0 || headMoving() || h.translate(d, true) != PanTiltHal.AT_EDGE) return PanTiltStep.EDGE;
        if (ak) h.moveAkTriggerSet(true);
        head.press(cmd);
        return turns ? PanTiltStep.HEAD : PanTiltStep.EDGE;
    }

    /**
     * The arrow is up (onKey ACTION_UP): its stop, as the stock sends it whatever moved, then the stop of the axis that still
     * turns when another arrow started it.
     */
    public void up(Way way) throws Exception {
        if (turnable == Head.NONE) return;
        int stop = stopCommand(direction(way));
        if (!headMoving()) {
            send(stop);
            return;
        }
        stops = new int[] {stop, head.way() == PanTiltHal.HEAD_UP || head.way() == PanTiltHal.HEAD_DOWN
                ? PanTiltHal.HEAD_STOP_TILT : PanTiltHal.HEAD_STOP_PAN};
        try {
            head.stop();
        } finally {
            stops = BOTH;
        }
    }

    /** The window lost the focus or closes: both stops, also when idle. */
    void stopHead() throws Exception {
        if (!head.stop() && turnable != Head.NONE) send(BOTH);
    }

    public boolean headMoving() { return head.moving(); }

    /** The head may move, and the vendor took the command that turns it. */
    boolean turning() { return head.moving() && turns; }

    /** The panel of these projectors in the corners' pixels. */
    static final int PANEL_W = 3840, PANEL_H = 2160;

    /**
     * Where the picture stands in the panel and which ways it can still go: the corners the vendor has now
     * (DisplayManager 16) and the stock four way check (72 with onlyCheck, as the tint of the stock arrows). Corners that
     * the vendor does not answer are unknown, a way that it does not answer is closed. The head has no position to read.
     */
    PictureSpot spot(GeometryHal corners) {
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
    public void close() throws Exception {
        try {
            stopHead();
        } finally {
            try {
                if (ak) GeometryOwed.resumeMoveAk(GeometryOwed.MOVE_AK, () -> h.moveAkTriggerSet(true));
                ak = false;
            } finally {
                if (prepared) {
                    prepared = false;
                    h.kstPrepare(false, GeometryHal.PREPARE_SHIFT);
                    GeometryOwed.paid(GeometryOwed.prepare(GeometryHal.PREPARE_SHIFT));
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
