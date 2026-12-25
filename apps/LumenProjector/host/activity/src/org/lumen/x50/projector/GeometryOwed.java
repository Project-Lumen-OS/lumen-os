// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.projector.geometry.OwedCalls;

import java.util.ArrayList;
import java.util.List;

/**
 * What the manual geometry pages of this family owe the vendor ({@link OwedCalls}): DisplayManager 185
 * setKstPrepare(false, type) (the warp preview the pages run on while keys move the picture), the move auto keystone
 * resumed (MotionDetectionManager 15 temporarySwitchTrigger(2, true)) and SystemManager 147 setPushPullScreenState(0).
 * {@link #settle} runs once per process on the HAL thread, before any page can open, in the stock KeyStoneWind.hideKstWind
 * order (185, 15, 147). App installs the store on disk, the tests keep the one in memory.
 */
final class GeometryOwed {
    /** 185 setKstPrepare(false, type) owed, per type: 0 corners and rotation, 1 shift, 2 zoom. */
    static final String PREPARE = "kst_prepare_";
    /** 15 temporarySwitchTrigger(2, true) owed: the move auto keystone was on and is paused. */
    static final String MOVE_AK = "move_ak_paused";
    /** 147 setPushPullScreenState(0) owed. */
    static final String SCREEN = "screen_open";
    /** The setKstPrepare types the pages send (GeometryHal.PREPARE_KEYSTONE, Hal.PREPARE_SHIFT, Hal.PREPARE_ZOOM). */
    static final int[] TYPES = {0, 1, 2};

    private static volatile OwedCalls sCalls = new OwedCalls(new OwedCalls.Memory());

    private GeometryOwed() {}

    static void install(OwedCalls calls) { sCalls = calls; }

    static String prepare(int type) { return PREPARE + type; }

    /** Before the opening call: its close is owed from now on. */
    static void owe(String key) { sCalls.owe(key); }

    /** After the closing call returned (whatever it answered). */
    static void paid(String key) { sCalls.paid(key); }

    static boolean owed(String key) { return sCalls.owed(key); }

    /** The count {@link #settle} compares: read when the settle is queued (App.onCreate, before any page). */
    static int owes() { return sCalls.opened(); }

    static boolean any() {
        for (int t : TYPES) if (owed(prepare(t))) return true;
        return owed(MOVE_AK) || owed(SCREEN);
    }

    /** Process start, HAL thread: sends every close a dead process still owed. Returns how many threw. */
    static int settle(GeometryHal h, int since) {
        List<OwedCalls.Close> closes = new ArrayList<>();
        for (int t : TYPES) closes.add(new OwedCalls.Close(prepare(t), () -> h.kstPrepare(false, t)));
        closes.add(new OwedCalls.Close(MOVE_AK, () -> h.moveAkTriggerSet(true)));
        closes.add(new OwedCalls.Close(SCREEN, () -> h.pushPullScreenState(0)));
        return sCalls.settle(since, closes);
    }
}
