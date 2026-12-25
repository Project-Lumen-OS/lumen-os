// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * The game mode type of every HDMI input moved once from Manual to Auto, the stock default (2026-11-30).
 *
 * <h3>Why</h3> Lumen builds of the gmpf families (Z9X, RS 20, Z9X HB) before integ 8b0d93eac wrote setGameModeType(0)
 * Manual on every console session. The vendor keeps that type per input and answers getAllmEnableState
 * false whenever it is not Auto (HB user reports: "gameType:0(not auto), return false"), so the ALLM switch did
 * nothing on those inputs ever after. Lumen cannot tell such an input from one the user set to off or on, so every input
 * goes to Auto once and is never touched again: a choice the user makes later stays, across reboots and updates.
 *
 * <h3>When</h3> The vendor writes the type of the input on screen only (no call names another input), so each input
 * moves the first time it is on screen with a stable picture after the update, before the automatic game mode looks at it
 * ({@link GameSession}, {@link GameHold}). {@link #once}: read the type; Auto already = done; the stock Game mode row's
 * refusal of Auto (Dolby Vision, 3D) = wait for a later session; else the stock Auto write, read back. A refused write is
 * tried again at the next sessions, {@link #TRIES} at most. {@link #userChose}: the user picked a game mode on an input that
 * still waits; that is final. Plain Java.
 */
public final class GameTypeAuto {
    /** The game mode type of an input (stock getGameModeProp type: 0 manual = off or on, 1 auto); unread. */
    public static final int UNKNOWN = -1, MANUAL = 0, AUTO = 1;
    /** A refused write is tried at this many sessions of the input at most, then the input is left as it is. */
    static final int TRIES = 3;

    /** Where the per input flag lives (the app's own device protected preferences on a unit). */
    public interface Store {
        /** The input's move is behind it: moved, Auto already, given up, or the user chose a game mode there. */
        boolean done(int port);

        /** Refused writes so far. */
        int tries(int port);

        /** Both values in one write. */
        void save(int port, boolean done, int tries);
    }

    private GameTypeAuto() {}

    /** {@link #UNKNOWN} for a reply that does not fit. */
    private static int type(GameHal h) throws Exception {
        GameState now = h.gameNow();
        return now == null ? UNKNOWN : now.auto ? AUTO : MANUAL;
    }

    /** Plain name for the log. */
    public static String name(int type) {
        return type == AUTO ? "Auto" : type == MANUAL ? "Manual" : "unread";
    }

    /** True while HDMI {@code port} still waits for its move (nothing to read otherwise). */
    public static boolean pending(Store s, int port) {
        return s != null && port > 0 && !s.done(port);
    }

    /**
     * One try on HDMI {@code port}, the input on screen with its picture, on the HAL thread. Returns the log line, null when
     * nothing waits there: then nothing is read. It starts with "auto" exactly when the move was written. A first read that
     * fails counts nothing.
     */
    public static String once(GameHal h, Store s, int port) {
        if (!pending(s, port)) return null;
        try {
            return move(h, s, port);
        } catch (Exception e) {
            return "not read (" + e + "): again at the next session";
        }
    }

    private static String move(GameHal h, Store s, int port) throws Exception {
        int was = type(h);
        if (was == AUTO) {
            s.save(port, true, 0);
            return "kept: Auto already";
        }
        if (h.refusesAuto()) return "waits: the Game mode row refuses Auto now (Dolby Vision or 3D)";
        boolean r;
        try {
            r = h.gameTypeSet(true);
        } catch (Exception e) {
            r = false;
        }
        int now;
        try {
            now = type(h);
        } catch (Exception e) {
            now = UNKNOWN;
        }
        if (now == AUTO || (now == UNKNOWN && r)) {
            s.save(port, true, 0);
            return "auto: " + name(was) + " to Auto, once (write " + r + ", reads " + name(now) + ")";
        }
        int n = s.tries(port) + 1;
        boolean last = n >= TRIES;
        s.save(port, last, n);
        return "could not set Auto (write " + r + ", reads " + name(now) + "): "
                + (last ? "left as it is after " + n + " tries" : "again at the next session, " + n + " of " + TRIES);
    }

    /** The user picked a game mode on HDMI {@code port} (the Game mode row): no move there any more. */
    public static void userChose(Store s, int port) {
        if (pending(s, port)) s.save(port, true, s.tries(port));
    }
}
