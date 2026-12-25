// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.OwedCalls;

import java.util.ArrayList;
import java.util.List;

/**
 * What the geometry of this family owes the vendor ({@link OwedCalls}): the stops of its three held motors, the zoom
 * session (DisplayManager 94), DisplayManager 185 setKstPrepare(false, type) (the warp preview the pages run on while keys
 * move the picture), the move auto keystone resumed (MotionDetectionManager 15 temporarySwitchTrigger(2, true)) and
 * SystemManager 147 setPushPullScreenState(0). {@link #settle} sends what a dead process left, on the HAL thread at the
 * start of the next one: the motors first, then the stock KeyStoneWind.hideKstWind order (185, 15, 147). App installs the
 * store on disk, the tests keep the one in memory.
 */
final class GeometryOwed {
    /** The stop of a motor that runs while a key is held: the focus, the lens shift, the head that turns the projector. */
    static final String FOCUS = "focus_moving", SHIFT = "shift_moving", HEAD = "head_moving";
    /** 94 zoomFinish(0) owed. */
    static final String ZOOM = "zoom_session";
    /** 185 setKstPrepare(false, type) owed, per type: 0 corners and rotation, 1 shift, 2 zoom. */
    static final String PREPARE = "kst_prepare_";
    /** 15 temporarySwitchTrigger(2, true) owed: the move auto keystone was on and is paused, by a page or by the level angles. */
    static final String MOVE_AK = "move_ak_paused", ANGLES_AK = "angles_ak_paused";
    /** 147 setPushPullScreenState(0) owed. */
    static final String SCREEN = "screen_open";
    /** The setKstPrepare types the pages send (GeometryHal.PREPARE_KEYSTONE, Hal.PREPARE_SHIFT, Hal.PREPARE_ZOOM). */
    static final int[] TYPES = {0, 1, 2};

    private static volatile OwedCalls sCalls = memory();

    private GeometryOwed() {}

    static OwedCalls memory() { return new OwedCalls(new OwedCalls.Memory(), (key, e) -> { }); }

    static void install(OwedCalls calls) { sCalls = calls; }

    static String prepare(int type) { return PREPARE + type; }

    /** Before the opening call: its close is owed from now on. */
    static void owe(String key) { sCalls.owe(key); }

    /** After the closing call returned (whatever it answered). */
    static void paid(String key) { sCalls.paid(key); }

    static boolean owed(String key) { return sCalls.owed(key); }

    /** The mark of a held motor, in the list that is installed when it moves. */
    static HeldMotor.Mark mark(String key) {
        return new HeldMotor.Mark() {
            @Override public boolean owed() { return sCalls.owed(key); }

            @Override public boolean owe() { return sCalls.owe(key); }

            @Override public void paid() { sCalls.paid(key); }
        };
    }

    /** The close of a page ({@link #MOVE_AK}) or of the angles ({@link #ANGLES_AK}); the other one may still need the pause. */
    static void resumeMoveAk(String key, OwedCalls.Call resume) throws Exception {
        if (!owed(key.equals(MOVE_AK) ? ANGLES_AK : MOVE_AK)) resume.run();
        paid(key);
    }

    /** Process start, HAL thread: sends every close a dead process still owed. Returns how many threw. */
    static int settle(Hal h, PanTiltHal head) {
        List<OwedCalls.Close> closes = new ArrayList<>();
        closes.add(new OwedCalls.Close(FOCUS, () -> h.manualFocus(Hal.FOCUS_STOP)));
        closes.add(new OwedCalls.Close(SHIFT, () -> {
            h.shiftMove(Hal.SHIFT_STOP);
            h.shiftCompensation();
        }));
        closes.add(new OwedCalls.Close(HEAD, () -> {
            head.headMove(PanTiltHal.HEAD_STOP_PAN);
            head.headMove(PanTiltHal.HEAD_STOP_TILT);
        }));
        closes.add(new OwedCalls.Close(ZOOM, h::zoomFinish));
        for (int t : TYPES) closes.add(new OwedCalls.Close(prepare(t), () -> h.kstPrepare(false, t)));
        closes.add(new OwedCalls.Close(ANGLES_AK, () -> { if (!owed(MOVE_AK)) h.moveAkTriggerSet(true); }));
        closes.add(new OwedCalls.Close(MOVE_AK, () -> h.moveAkTriggerSet(true)));
        closes.add(new OwedCalls.Close(SCREEN, () -> h.pushPullScreenState(0)));
        return sCalls.settle(closes);
    }
}
