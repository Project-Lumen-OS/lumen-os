// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * One answer of the vendor's getGameModeProp for the HDMI input on screen, and the only decoder of it: the gmpf families
 * ask IGmpf2 55 (Play 6: 33), the AIDL line and the MT9681 family DisplayManager 148. The reply is {state, type, option}:
 * state 0 = the game mode runs, 1 = it does not; type 0 = Manual, 1 = Auto; option = the speed level, the one
 * getGameModeOption reads. Anything else is no answer (null), never "off". Plain Java.
 */
public final class GameState {
    /** What the Game mode row shows and stock's setGameMode takes; the app's stored snapshots hold it too. */
    public static final int UNKNOWN = -1, OFF = 0, ON = 1, AUTO = 2;
    /** The speed levels of getGameModeOption and setGameModeOption; HFR: the input may bring a high frame rate. */
    public static final int BASIC = 0, BASIC_HFR = 1, TOP_HFR = 2, TOP = 3;

    /** The game mode runs now, with either type. */
    public final boolean running;
    /** The type is Auto: the source and its console decide. */
    public final boolean auto;
    /** The speed level 0..3. */
    public final int option;

    private GameState(boolean running, boolean auto, int option) {
        this.running = running;
        this.auto = auto;
        this.option = option;
    }

    /** The state of a reply, null when it is none. */
    public static GameState of(int[] prop) {
        if (prop == null || prop.length < 3 || !flag(prop[0]) || !flag(prop[1])) return null;
        return new GameState(prop[0] == 0, prop[1] == 1, prop[2]);
    }

    /**
     * The state of a reply that belongs to {@code option}, the getGameModeOption read just before; null when it does not:
     * the two answers are of different inputs or moments then.
     */
    public static GameState of(int[] prop, int option) {
        GameState s = of(prop);
        return s == null || s.option != option ? null : s;
    }

    /** {@code option} is one of the four speed levels. */
    public static boolean isSpeed(int option) { return option >= BASIC && option <= TOP; }

    /** Top speed: the shortest delay, with the keystone off. */
    public static boolean topSpeed(int option) { return option == TOP || option == TOP_HFR; }

    /** {@code option} with top speed switched on or off; the high frame rate half stays as it is. */
    public static int withTopSpeed(int option, boolean top) {
        boolean hfr = option == BASIC_HFR || option == TOP_HFR;
        return top ? (hfr ? TOP_HFR : TOP) : (hfr ? BASIC_HFR : BASIC);
    }

    /** True when the reply says that the game mode runs. */
    public static boolean running(int[] prop) {
        GameState s = of(prop);
        return s != null && s.running;
    }

    /** {@link #AUTO}, {@link #ON} or {@link #OFF}. */
    public int mode() { return auto ? AUTO : running ? ON : OFF; }

    /** {@link #mode()}, {@link #UNKNOWN} without a state. */
    public static int mode(GameState s) { return s == null ? UNKNOWN : s.mode(); }

    private static boolean flag(int v) { return v == 0 || v == 1; }

    @Override public String toString() {
        return (running ? "running" : "not running") + ", type " + (auto ? "Auto" : "Manual") + ", option " + option;
    }
}
