// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * The stock HDMI player's game mode close for a source that is not a game, under the game mode type Auto. The same code
 * in the Z9X V6.15.62, HB G0148, X50 / TITAN 1.3.38 and Play 6 xhplayer (GameMode.check once the source's CEC name is
 * known, InputActivity.dealGameModeChange and the TV_ALLM_STATUS / TV_ALLM_SW_STATUS_CHANGE branches of setGmTvListener,
 * each with GameModeService GAME_OPTION "close" -> GameModeApi.setGameModeState(1)): when the vendor reports type 1
 * (Auto) with state 0 (game mode on)
 * <ul>
 *   <li>with the ALLM switch on (getAllmEnableState): the input sends no ALLM (getAllmStatus(input)) -> close;</li>
 *   <li>with it off: the source's CEC name is not a game device (GameModeApi.isGameDevice: the game device list) ->
 *       close.</li>
 * </ul>
 * The type stays Auto (the Game mode row keeps Auto); only the state goes off. Lumen's game device check is
 * {@link ConsoleMatcher} (a console behind the port); a device list that cannot be read keeps game mode on, and an
 * input the user marked as a console is never checked. One rule, one {@link Vendor} per HAL family: GameProfile on the
 * gmpf families (Z9X, RS 20, HB: once per session after the CEC and ALLM windows, again when the input's ALLM goes off,
 * only while no Lumen console profile is applied on that port), X50NonGameClose on the MT9681 family (once per session
 * and on the stock player's vendor events). Plain Java (host-tested by test/game).
 */
public final class NonGameClose {
    /** After the session start: the last CEC re-poll (+6 s) and the 2 s ALLM hold are over. */
    public static final long AFTER_MS = 7_000;

    /** The vendor calls of one check, on the family's HAL thread. */
    public interface Vendor {
        /** The game mode option the Game mode row set (gmpf IGmpf 647, MT9681 DisplayManager 77); -1 when unreadable. */
        int option() throws Exception;

        /** getGameModeProp {state, type, option} (IGmpf2 55, MT9681 DisplayManager 148). */
        int[] prop() throws Exception;

        /** The ALLM switch, getAllmEnableState (IGmpf2 311, HB / MT9681 TV 130). */
        boolean allmSwitch() throws Exception;

        /** The source on {@code port} sends ALLM, getAllmStatus (IGmpf2 310, HB / MT9681 TV 131). */
        boolean allm(int port) throws Exception;

        /** setGameModeState(1): game mode off, the type stays (IGmpf2 57(1), MT9681 DisplayManager 146(1)). */
        boolean close() throws Exception;
    }

    private NonGameClose() {}

    /**
     * One check of the source on {@code port}: the reads, then the close when stock closes. {@code gameDevice} null =
     * the CEC device list could not be read: game mode stays on where the answer needs it. Returns the log line.
     */
    public static String check(Vendor v, int port, Boolean gameDevice) throws Exception {
        int option = v.option();
        if (option < 0) return "option unreadable, nothing sent";
        int[] prop = v.prop();
        boolean sw = v.allmSwitch();
        boolean allm = sw && v.allm(port);                       // as stock: the input's ALLM only with the switch on
        boolean device = Boolean.TRUE.equals(gameDevice);
        String line = describe(prop, option, sw, allm, device);
        if (!sw && gameDevice == null) return "kept (the CEC device list is unreadable): " + line;
        if (!closes(prop, option, sw, allm, device)) return "kept: " + line;
        return "game mode closed as stock -> " + v.close() + ": " + line;
    }

    /**
     * True when stock closes game mode. {@code prop} = getGameModeProp {state, type, option}, {@code option} the
     * getGameModeOption read just before (a reply that does not fit is never acted on).
     */
    static boolean closes(int[] prop, int option, boolean allmSwitch, boolean allm, boolean gameDevice) {
        if (prop == null || prop.length < 3 || prop[2] != option) return false;
        if (prop[1] != 1 || prop[0] != 0) return false;      // not Auto, or game mode not running
        return allmSwitch ? !allm : !gameDevice;
    }

    /** The log line of one check. */
    static String describe(int[] prop, int option, boolean allmSwitch, boolean allm, boolean gameDevice) {
        String p = prop == null ? "null" : prop.length < 3 ? "short" : "{" + prop[0] + "," + prop[1] + "," + prop[2] + "}";
        return "prop=" + p + " option=" + option + " ALLM switch " + (allmSwitch ? "on" : "off") + ", ALLM "
                + (allm ? "on" : "off") + ", game device " + gameDevice;
    }
}
