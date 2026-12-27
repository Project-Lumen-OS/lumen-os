// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the geometry of this family owes the vendor ({@link OwedCalls}): the stops of its three held motors, the zoom
 * session (DisplayManager 94), DisplayManager 185 setKstPrepare(false, type) (the warp preview the pages run on while keys
 * move the picture), the move auto keystone resumed (MotionDetectionManager 15 temporarySwitchTrigger(2, true)) and
 * SystemManager 147 setPushPullScreenState(0). {@link #settle} sends what a dead process left, on the HAL thread at the
 * start of the next one: the motors first, then the stock KeyStoneWind.hideKstWind order (185, 15, 147). Mt9681Modules installs the
 * store on disk, the tests keep the one in memory.
 */
public final class GeometryOwed {
    /** The stop of a motor that runs while a key is held: the focus, the lens shift, the head that turns the projector. */
    public static final String FOCUS = "focus_moving", SHIFT = "shift_moving", HEAD = "head_moving";
    /** 94 zoomFinish(0) owed. */
    public static final String ZOOM = "zoom_session";
    /** 185 setKstPrepare(false, type) owed, per type: 0 corners and rotation, 1 shift, 2 zoom. */
    static final String PREPARE = "kst_prepare_";
    /** 15 temporarySwitchTrigger(2, true) owed: the move auto keystone was on and is paused, by a page or by the level angles. */
    public static final String MOVE_AK = "move_ak_paused", ANGLES_AK = "angles_ak_paused";
    /** 147 setPushPullScreenState(0) owed. */
    public static final String SCREEN = "screen_open";
    /** The setKstPrepare types the pages send (GeometryHal.PREPARE_KEYSTONE, GeometryHal.PREPARE_SHIFT, GeometryHal.PREPARE_ZOOM). */
    static final int[] TYPES = {0, 1, 2};

    private static volatile OwedCalls sCalls = memory();
    /** Who holds the move auto keystone paused now. The mark of a dead process, or of a close that got lost, holds nothing. */
    private static final Set<String> PAUSES = ConcurrentHashMap.newKeySet();

    private GeometryOwed() {}

    static OwedCalls memory() { return new OwedCalls(new OwedCalls.Memory(), (key, e) -> { }); }

    public static void install(OwedCalls calls) {
        sCalls = calls;
        PAUSES.clear();
    }

    public static String prepare(int type) { return PREPARE + type; }

    /** Before the opening call: its close is owed from now on. False: it is not on the disk, and the call may not go out. */
    public static boolean owe(String key) { return sCalls.owe(key); }

    /** The same for a call that has no other way to say no. */
    public static void mustOwe(String key) throws OwedCalls.NotKept { sCalls.mustOwe(key); }

    /** After the closing call returned (whatever it answered). */
    public static void paid(String key) { sCalls.paid(key); }

    public static boolean owed(String key) { return sCalls.owed(key); }

    /** The mark of a held motor, in the list that is installed when it moves. */
    public static HeldMotor.Mark mark(String key) {
        return new HeldMotor.Mark() {
            @Override public boolean owed() { return sCalls.owed(key); }

            @Override public boolean owe() { return sCalls.owe(key); }

            @Override public void paid() { sCalls.paid(key); }
        };
    }

    /**
     * Before a page ({@link #MOVE_AK}) or the angles ({@link #ANGLES_AK}) pause it. False: the mark is not on the disk, so it goes on under
     * them, or a crash would leave the user's keystone off for good.
     */
    public static boolean pauseMoveAk(String key) {
        if (!owe(key)) return false;
        PAUSES.add(key);
        return true;
    }

    /** It is on and paused, by a page or by the angles, also of a dead process: the vendor answers that it is off then. */
    public static boolean moveAkPaused() { return owed(MOVE_AK) || owed(ANGLES_AK); }

    /** The close of a page or of the angles. While the other one is open it still needs the pause; else this pays what is left of it too. */
    public static void resumeMoveAk(String key, OwedCalls.Call resume) throws Exception {
        PAUSES.remove(key);
        if (PAUSES.isEmpty()) {
            resume.run();
            String other = key.equals(MOVE_AK) ? ANGLES_AK : MOVE_AK;
            if (owed(other)) paid(other);
        }
        paid(key);
    }

    /**
     * Process start, HAL thread: sends every close a dead process still owed, the focus first, then those of the {@code parts} (the motors of
     * the lens and the head, the zoom session), then the ones that every page can owe. Returns how many threw.
     */
    public static int settle(GeometryHal h, List<OwedCalls.Close> parts) {
        List<OwedCalls.Close> closes = new ArrayList<>();
        closes.add(new OwedCalls.Close(FOCUS, () -> h.manualFocus(GeometryHal.FOCUS_STOP)));
        closes.addAll(parts);
        for (int t : TYPES) closes.add(new OwedCalls.Close(prepare(t), () -> h.kstPrepare(false, t)));
        closes.add(new OwedCalls.Close(ANGLES_AK, () -> { if (!owed(MOVE_AK)) h.moveAkTriggerSet(true); }));
        closes.add(new OwedCalls.Close(MOVE_AK, () -> h.moveAkTriggerSet(true)));
        closes.add(new OwedCalls.Close(SCREEN, () -> h.pushPullScreenState(0)));
        return sCalls.settle(closes);
    }
}
