// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * The game mode type of every HDMI input moved once from Manual to Auto, the stock default (2026-11-30).
 *
 * <h3>Why</h3> Lumen builds of the gmpf families (Z9X, RS 20, Z9X HB) before integ 8b0d93eac wrote setGameModeType(0)
 * Manual on every console session (GameProfile). The vendor keeps that type per input and answers getAllmEnableState
 * false whenever it is not Auto (HB LR-TR05V1, LR-03VRCJ: "gameType:0(not auto), return false"), so the ALLM switch did
 * nothing on those inputs ever after. Lumen cannot tell such an input from one the user set to off or on, so every input
 * goes to Auto once and is never touched again: a choice the user makes later stays, across reboots and updates.
 *
 * <h3>When</h3> The vendor writes the type of the input on screen only (no call names another input), so each input
 * moves the first time it is on screen with a stable picture after the update (the family's driver checks that).
 * {@link #once}: read the type; Auto already = done; the stock Game mode row's refusal of Auto (Dolby Vision, 3D) =
 * wait for a later session; else the stock Auto write, read back. A refused write is tried again at the next sessions,
 * {@link #TRIES} at most. {@link #userChose}: the user picked a game mode on an input that still waits; that is final.
 * One rule, one {@link Vendor} per HAL family, a {@link Store} in the app's own preferences. Plain Java (test/game).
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

    /** The family's stock calls for the input on screen, on its HAL thread. */
    public interface Vendor {
        /** {@link #AUTO}, {@link #MANUAL} or {@link #UNKNOWN} (unread, a reply that does not fit). */
        int type() throws Exception;

        /** The stock Game mode row refuses Auto now (Z9X: Dolby Vision, then 3D). */
        boolean refused() throws Exception;

        /** The stock Auto write of the Game mode row (setGameModeType(1)); its answer. */
        boolean auto() throws Exception;
    }

    private GameTypeAuto() {}

    /** Plain name for the log. */
    public static String name(int type) {
        return type == AUTO ? "Auto" : type == MANUAL ? "Manual" : "unread";
    }

    /** True while HDMI {@code port} still waits for its move (nothing to read otherwise). */
    public static boolean pending(Store s, int port) {
        return s != null && port > 0 && !s.done(port);
    }

    /**
     * One try on HDMI {@code port}, the input on screen. Returns the log line; it starts with "auto" exactly when the
     * move was written. A failing first read throws (nothing sent, nothing counted).
     */
    public static String once(Vendor v, Store s, int port) throws Exception {
        if (!pending(s, port)) return "kept: moved before";
        int was = v.type();
        if (was == AUTO) {
            s.save(port, true, 0);
            return "kept: Auto already";
        }
        if (v.refused()) return "waits: the Game mode row refuses Auto now (Dolby Vision or 3D)";
        boolean r;
        try {
            r = v.auto();
        } catch (Exception e) {
            r = false;
        }
        int now;
        try {
            now = v.type();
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
