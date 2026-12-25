// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.Arrays;
import java.util.List;

/**
 * What the stock HDMI player does with the game mode of an input whose type is Auto. The same code is in the xhplayer of the Z9X
 * V6.15.62, the HB G0148 and G0170, the X50 and TITAN 1.3.38 and the Play 6 (GameMode.check, InputActivity.dealGameModeChange and
 * the TV_ALLM_STATUS and TV_ALLM_SW_STATUS_CHANGE branches of setGmTvListener, each through GameModeService):
 * <ul>
 *   <li>with the ALLM switch on (getAllmEnableState) the game mode runs while the source asks for it (getAllmStatus);</li>
 *   <li>with it off the game mode runs while the device behind the input is a game console by its CEC name.</li>
 * </ul>
 * One answer, {@link #check}, for the start and for the end. The type stays Auto, only the state moves, and a type of Off or On is
 * the user's: nothing is sent then. What the vendor does not answer, or what the CEC list does not know, changes nothing. When the
 * rule is asked is {@link GameSession}'s; an event may allow only one direction ({@link Why}). Plain Java.
 */
public final class AutoRule {
    /** After an input came to the window: the last look at the CEC names and the time that ALLM has to hold are over then. */
    public static final long AFTER_MS = 7_000;

    /** The stock player's events of GmTvManager; lumen-hdmi TvEvents has them for the classes that may use Android. */
    static final int SIGNAL = 0, HDR = 13, GAME = 16, ALLM = 19, ALLM_SWITCH = 20;
    /** The picture of the input is up; it is not. */
    static final String SIGNAL_IN = "status:3";
    static final List<String> SIGNAL_OUT = Arrays.asList("status:1", "status:2");

    /** Why the rule is asked, and what the vendor's event has told already. */
    public enum Why {
        SHOWN("it is on the window", false, true, null, null),
        GAME_CHANGED("the game mode changed", false, true, null, null),
        ALLM_ON("the source asks for the game mode", true, false, null, true),
        ALLM_OFF("the source asks for it no longer", true, true, null, null),
        SWITCH_ON("the ALLM switch went on", true, true, true, null),
        SWITCH_OFF("the ALLM switch went off", true, true, false, null);

        final String text;
        final boolean starts, ends;
        final Boolean allmSwitch, allm;

        Why(String text, boolean starts, boolean ends, Boolean allmSwitch, Boolean allm) {
            this.text = text;
            this.starts = starts;
            this.ends = ends;
            this.allmSwitch = allmSwitch;
            this.allm = allm;
        }
    }

    /** The calls of one family that start the game mode at the speed that the vendor has. */
    public interface Start {
        boolean run(GameHal h, int option) throws Exception;
    }

    /** What became of one question. */
    public static final class Answer {
        /** True: the game mode was started. False: ended. Null: nothing was sent. */
        public final Boolean on;
        /** The vendor's answer to it. */
        public final boolean took;
        public final String line;

        private Answer(Boolean on, boolean took, String line) {
            this.on = on;
            this.took = took;
            this.line = line;
        }
    }

    private AutoRule() {}

    /** The question behind an event of the vendor, null for every other event. Any thread. */
    public static Why why(int type, String msg) {
        if (type == GAME) return Why.GAME_CHANGED;
        if (msg == null) return null;
        if (type == ALLM) return msg.contains("status:1") ? Why.ALLM_ON : msg.contains("status:0") ? Why.ALLM_OFF : null;
        if (type == ALLM_SWITCH) return msg.contains("sw:1") ? Why.SWITCH_ON : msg.contains("sw:0") ? Why.SWITCH_OFF : null;
        return null;
    }

    /** The vendor may have put its own picture on after this event: what the game mode keeps goes out again ({@link GameKeep}). */
    static boolean restyles(int type, String msg) { return type == GAME || type == HDR || type == SIGNAL && SIGNAL_IN.equals(msg); }

    /**
     * The rule for HDMI {@code port} on the window, HAL thread. {@code console}: the device behind it, null when it is not known.
     * {@code start}: null where Lumen does not start the game mode now.
     */
    public static Answer check(GameHal h, Why why, int port, Boolean console, Start start) throws Exception {
        GameState now = h.gameNow();
        if (now == null) return kept("the answers about the game mode do not fit");
        if (!now.auto) return kept("the type is not Auto");
        if (now.running ? !why.ends : start == null) return kept(now.toString());
        boolean bySignal = why.allmSwitch != null ? why.allmSwitch : h.allm();
        Boolean wanted = !bySignal ? console : why.allm != null ? why.allm : (Boolean) h.allmStatus(port);
        String line = now + ", " + (bySignal ? "by ALLM: " + (wanted ? "on" : "off") : "by the device: " + (wanted == null ? "not known" : wanted ? "a console" : "no console"));
        if (wanted == null || wanted == now.running) return kept(line);
        boolean took = wanted ? start.run(h, now.option) : h.gameStateSet(false);
        return new Answer(wanted, took, (wanted ? "started" : "ended") + " as stock -> " + took + ": " + line);
    }

    private static Answer kept(String line) { return new Answer(null, false, "kept: " + line); }
}
