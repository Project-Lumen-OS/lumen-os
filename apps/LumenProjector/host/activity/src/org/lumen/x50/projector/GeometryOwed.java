// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.util.HashMap;
import java.util.Map;

/**
 * The closing calls the manual geometry pages owe the vendor, written down before the call that opens them. A process
 * that dies with the corner, rotation, zoom or shift page open (crash, kill, app update) never sends its close, and
 * the vendor stays where the page put it: DisplayManager 185 setKstPrepare(true, type) (the warp preview the pages run
 * on while keys move the picture), the move auto keystone paused (MotionDetectionManager 15 temporarySwitchTrigger(2,
 * false)) and SystemManager 147 setPushPullScreenState(1). The next process start sends what is still owed, in the
 * stock KeyStoneWind.hideKstWind order (185, 15, 147), as the Z9X pages do with their markers (ManualKeystonePanel,
 * OpticalZoomPanel, ZoomShiftPanel and the rotation page).
 *
 * A marker is set before its opening call goes out and cleared after its closing call returned; a call that throws
 * keeps it for the next try. {@link #settle} runs once per process on the HAL thread, before any page can open. Plain
 * Java (test/GeometryTest); App installs the device-protected store, the tests keep the in-memory one.
 */
final class GeometryOwed {
    /** Where the markers live; {@code put} must be on disk when it returns (SharedPreferences.commit). */
    interface Store {
        boolean get(String key);

        void put(String key, boolean on);
    }

    /** 185 setKstPrepare(false, type) owed, per type: 0 corners and rotation, 1 shift, 2 zoom. */
    static final String PREPARE = "kst_prepare_";
    /** 15 temporarySwitchTrigger(2, true) owed: the move auto keystone was on and is paused. */
    static final String MOVE_AK = "move_ak_paused";
    /** 147 setPushPullScreenState(0) owed. */
    static final String SCREEN = "screen_open";
    /** The setKstPrepare types the pages send (GeometryHal.PREPARE_KEYSTONE, Hal.PREPARE_SHIFT, Hal.PREPARE_ZOOM). */
    static final int[] TYPES = {0, 1, 2};

    private static volatile Store sStore = new Memory();
    /** Opening calls written down by this process (a page opened since {@link #settle} was queued: it is left alone). */
    private static volatile int sOwes;

    private GeometryOwed() {}

    static void install(Store s) {
        sStore = s;
    }

    static String prepare(int type) {
        return PREPARE + type;
    }

    /** Before the opening call: its close is owed from now on. */
    static void owe(String key) {
        sOwes++;
        sStore.put(key, true);
    }

    /** The count {@link #settle} compares: read when the settle is queued (App.onCreate, before any page). */
    static int owes() {
        return sOwes;
    }

    /** Anything owed at all (for the log line). */
    static boolean any() {
        for (int t : TYPES) if (owed(prepare(t))) return true;
        return owed(MOVE_AK) || owed(SCREEN);
    }

    /** After the closing call returned (whatever it answered): nothing owed any more. */
    static void paid(String key) {
        sStore.put(key, false);
    }

    static boolean owed(String key) {
        return sStore.get(key);
    }

    /**
     * Process start, HAL thread: sends every close a dead process still owed, 185(false, type) for each type, then
     * 15(2, true), then 147(0); each marker is cleared once its call returned. Returns the number of calls that threw
     * (their markers stay for the next start). Nothing is sent when a page wrote an opening call since {@code since}
     * ({@link #owes} when the settle was queued): that page's own close settles the vendor, the rest waits for the
     * next start.
     */
    static int settle(GeometryHal h, int since) {
        if (sOwes != since) return 0;
        int failed = 0;
        for (int t : TYPES) {
            String k = prepare(t);
            if (owed(k)) failed += send(k, () -> h.kstPrepare(false, t));
        }
        if (owed(MOVE_AK)) failed += send(MOVE_AK, () -> h.moveAkTriggerSet(true));
        if (owed(SCREEN)) failed += send(SCREEN, () -> h.pushPullScreenState(0));
        return failed;
    }

    interface Call {
        boolean run() throws Exception;
    }

    private static int send(String key, Call c) {
        try {
            c.run();
            paid(key);
            return 0;
        } catch (Exception e) {
            return 1;
        }
    }

    /** The store of the host tests and of a process before App installed the real one. */
    static final class Memory implements Store {
        private final Map<String, Boolean> map = new HashMap<>();

        @Override public synchronized boolean get(String key) {
            return Boolean.TRUE.equals(map.get(key));
        }

        @Override public synchronized void put(String key, boolean on) {
            map.put(key, on);
        }
    }
}
