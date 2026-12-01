// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * The stock HDMI player's game mode start from the vendor's ALLM events, and when Lumen sends the game picture again.
 *
 * <h3>Start</h3> The X50 / TITAN 1.3.38 xhplayer (the same code in Z9X V6.15.62, HB G0148, G0170)
 * InputActivity.setGmTvListener, TV_ALLM_STATUS (19) and TV_ALLM_SW_STATUS_CHANGE (20), each starting GameModeService
 * with GAME_OPTION "auto" (newGameModeAuto: gmuiapi DisplayManager.setGameModeOption = the option, then
 * setGameModeState(0); GameModeApi.afterGameModeApi 200 ms later). With game mode not running:
 * <ul>
 *   <li>19 "status:1" and the ALLM switch on (getAllmEnableState) -> on;</li>
 *   <li>19 "status:0", the switch off and a game device -> on;</li>
 *   <li>20 "sw:1" and the input sends ALLM (getAllmStatus) -> on;</li>
 *   <li>20 "sw:0" and a game device -> on.</li>
 * </ul>
 * The close branches of the same events are {@link NonGameClose}. The vendor already drops an ALLM event equal to the
 * game state and the first allm=0 after a stable signal (the vendor's TV library 1.3.38, Msrv_Tv_Control
 * threadRun): Lumen acts only on the events it reports and reads the state again first. One Lumen guard: the type must read Auto (the user's Game mode
 * row on Auto); stock's game device branches do not test it. The speed level stays the one the vendor reads (stock picks
 * top speed when no keystone is set: not done here, no keystone read on every family yet).
 *
 * <h3>Game picture</h3> {@link #reasserts}: stock sends VRR and the game picture again 200 ms after its game mode start
 * (afterGameModeApi); Lumen does the same after every vendor game mode event (16), a stable signal (0 "status:3") and an
 * HDR type change (13), and the family's driver sends nothing while game mode is off. One rule, one {@link Vendor} per
 * HAL family. Plain Java (host-tested by test/game).
 */
public final class AllmGame {
    /** The stock player's TV manager events (xhplayer utils/TV). */
    public static final int EV_SIGNAL = 0, EV_HDR = 13, EV_GAME = 16, EV_ALLM = 19, EV_ALLM_SWITCH = 20;
    /** Stock afterGameModeApi: RxUtilsKt.postIoDelay(200L). */
    public static final long AFTER_MS = 200;
    /** A trigger this soon after Lumen's own game picture writes is their echo, not a new picture. */
    public static final long ECHO_MS = 1_000;
    static final String SIGNAL_IN = "status:3";

    /** Which stock branch an event can take: none, or one of the four starts. */
    enum Kind { NONE, ALLM_ON, ALLM_OFF, SWITCH_ON, SWITCH_OFF }

    /** The vendor calls of one start check, on the family's HAL thread. */
    public interface Vendor {
        /** The game mode option (gmpf IGmpf 647, MT9681 DisplayManager 77); -1 when unreadable. */
        int option() throws Exception;

        /** getGameModeProp {state, type, option} (IGmpf2 55, MT9681 DisplayManager 148). */
        int[] prop() throws Exception;

        /** The ALLM switch, getAllmEnableState (IGmpf2 311, HB / MT9681 TV 130); false whenever the type is not Auto. */
        boolean allmSwitch() throws Exception;

        /** The source on {@code port} sends ALLM, getAllmStatus (IGmpf2 310, HB / MT9681 TV 131). */
        boolean allm(int port) throws Exception;

        /** Stock "auto": setGameModeOption(option), then setGameModeState(0); the type stays Auto. */
        boolean on(int option) throws Exception;
    }

    private AllmGame() {}

    static Kind kind(int type, String msg) {
        if (msg == null) return Kind.NONE;
        if (type == EV_ALLM) return msg.contains("status:1") ? Kind.ALLM_ON : msg.contains("status:0") ? Kind.ALLM_OFF : Kind.NONE;
        if (type == EV_ALLM_SWITCH) return msg.contains("sw:1") ? Kind.SWITCH_ON : msg.contains("sw:0") ? Kind.SWITCH_OFF : Kind.NONE;
        return Kind.NONE;
    }

    /** True when a vendor event can start game mode as stock (any thread). */
    public static boolean starts(int type, String msg) {
        return kind(type, msg) != Kind.NONE;
    }

    /** True when Lumen sends the game picture again after this event (when game mode runs then). */
    public static boolean reasserts(int type, String msg) {
        return type == EV_GAME || type == EV_HDR || (type == EV_SIGNAL && SIGNAL_IN.equals(msg));
    }

    /**
     * One start check of the source on {@code port}: the reads, then the start when stock starts. {@code gameDevice}
     * null = the CEC device list could not be read (no start where the answer needs it). Returns the log line; it starts
     * with "on" exactly when game mode was turned on.
     */
    public static String check(Vendor v, int type, String msg, int port, Boolean gameDevice) throws Exception {
        Kind k = kind(type, msg);
        if (k == Kind.NONE) return "kept: not a start event";
        int option = v.option();
        if (option < 0) return "kept: option unreadable, nothing sent";
        int[] prop = v.prop();
        if (prop == null || prop.length < 3 || prop[2] != option) return "kept: getGameModeProp does not fit";
        if (prop[1] != 1) return "kept: the game mode type is not Auto";
        if (prop[0] == 0) return "kept: game mode runs already";
        boolean start;
        switch (k) {
            case ALLM_ON: start = v.allmSwitch(); break;
            case ALLM_OFF: start = !v.allmSwitch() && Boolean.TRUE.equals(gameDevice); break;
            case SWITCH_ON: start = v.allm(port); break;
            default: start = Boolean.TRUE.equals(gameDevice); break;
        }
        String line = k + " option=" + option + " game device " + gameDevice;
        if (!start) return "kept: " + line;
        return "on as stock -> " + v.on(option) + ": " + line;
    }
}
