// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The user's option "Allow original frame rate in game mode", one engine for every projector family whose vendor keeps
 * the Original frame rate per picture key. Off (the default) = stock: game mode loads the vendor's game picture with its
 * own Original frame rate (off unless something wrote it there), and nothing is read or written here.
 *
 * <p>Stock (MT9681 libxgimi and xgimipq.db of v1.3.38, ~/lumen-build-tmp/ofgame-1202/RESULT.md): the Original frame
 * rate is not a motion compensation of its own but the stored motion level 5 of the picture key on screen (window,
 * input, picture mode, video type; DispDispatchV4::isRealCinemaOn reads the key's memc == 5), which runs the
 * REAL_CINEMA output timing with the display's VRR (Msrv_Display_Control_V4::_SetRealCinemaMode): the output follows
 * the source's frame rate, no frame is blended or made up. A game mode start switches the key to the game picture (4,
 * DispDispatchV4::_setGameModeState), whose own stored value is what plays; its end switches back to the user's
 * picture and its value. Nothing in the vendor refuses the Original frame rate in game mode (no game state check in
 * toggleFDBoost or _SetRealCinemaMode, no game rule in settings_interceptor or settings_t_chain); only the stock
 * settings refuse the whole picture page in game mode.
 *
 * <p>On: outside game mode the user's value of the picture on screen is noted per input and HDR type ({@link #look}
 * with game mode off). In game mode, where that value is the Original frame rate, the game picture gets it with the
 * row's own setter, read back; what the game picture had is stored first and owed back ({@link #owes}). The other
 * motion levels are never carried into game mode. When the option goes off or the user's own value is no longer the
 * Original frame rate, the next look in game mode on that picture writes the game picture's own value back with the
 * same setter, so the game picture is stock again; a game picture that no longer reads the Original frame rate (the
 * vendor's or the user's change) is left as it is. Game mode ending needs no write: the vendor loads the user's picture
 * with its own value. A stock refusal of the Original frame rate (Ultra 120 Hz on) is kept. What is owed survives the
 * app's restart and the option going off. Plain Java; every call on the family's HAL thread except {@link #option},
 * {@link #on}, {@link #keeps}, {@link #owes} and {@link #busy}.
 */
public final class GameOriginalFrame {
    /** The option's key in the store: 1 on, anything else off. */
    public static final String OPTION = "original_frame_game";
    /** Per picture key ({@link #where}): the user's value outside game mode (1 the Original frame rate, 0 another). */
    static final String USER = "original_frame_game.user.";
    /** Per picture key: 1 while Lumen owes the game picture its own value, and that value. */
    static final String OWED = "original_frame_game.owed.", LEFT = "original_frame_game.left.";
    /** How many game pictures are owed their own value (no vendor read is needed while 0 and the option is off). */
    static final String DEBTS = "original_frame_game.debts";
    private static final int ON = 1, NONE = Integer.MIN_VALUE;

    private final PictureHold.Store store;

    /** The engine over the family's store (null: the option reads off and takes nothing). */
    public GameOriginalFrame(PictureHold.Store store) { this.store = store; }

    /** The picture key a value belongs to: the input on screen and the HDR type (the vendor's key adds the mode). */
    public static String where(int input, int hdrType) { return input + "." + hdrType; }

    private int get(String key) {
        try {
            return store == null ? NONE : store.get(key, NONE);
        } catch (RuntimeException e) {
            return NONE;
        }
    }

    private boolean put(String key, int v) {
        try {
            return store != null && store.put(key, v) && store.get(key, NONE) == v;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Whether the option is on (off when nothing is stored). */
    public boolean on() { return get(OPTION) == ON; }

    /** The option's row: stored and read back (false when the store did not take it). Off keeps what is owed. */
    public boolean option(boolean on) { return put(OPTION, on ? ON : 0); }

    /** Whether the game mode of {@code where} keeps the user's Original frame rate (no vendor call). */
    public boolean keeps(String where) { return on() && get(USER + where) == ON; }

    /** Whether Lumen owes the game picture of {@code where} its own value (no vendor call). */
    public boolean owes(String where) { return get(OWED + where) == ON; }

    /** Whether a look can do anything: the option on or a game picture owed (no vendor call). */
    public boolean busy() { return on() || get(DEBTS) > 0; }

    private void forget(String where) {
        put(OWED + where, NONE);
        put(DEBTS, Math.max(0, get(DEBTS) - 1));
    }

    private interface Step { int run() throws Exception; }

    private static int safely(Step s) {
        try {
            return s.run();
        } catch (Exception e) {
            return PictureHold.FAILED;
        }
    }

    /**
     * HAL thread, one look at the picture on screen ({@code where}, the family's Original frame rate row {@code f}):
     * {@code gameOn} the game mode read now, null when unread (SKIPPED). Game mode off: with the option on, the row's
     * value is the user's (SAME, nothing written; FAILED when the store did not take it). Game mode on: the user's
     * Original frame rate written into the game picture (WRITTEN; SAME when it reads it already; SKIPPED when stock
     * refuses it now, Ultra 120 Hz on), or the game picture's own value given back when it is owed and not kept any
     * more (WRITTEN; SAME when it no longer reads the Original frame rate); FAILED when the store or the vendor did not
     * take it (a refused give back stays owed and the next look tries again). SKIPPED with nothing to do: no read.
     */
    public int look(Boolean gameOn, String where, ThreeDOriginalFrame.Frame f) {
        if (f == null || where == null || gameOn == null) return PictureHold.SKIPPED;
        return safely(() -> gameOn ? game(where, f) : outside(where, f));
    }

    private int outside(String where, ThreeDOriginalFrame.Frame f) throws Exception {
        if (!on()) return PictureHold.SKIPPED;
        int user = f.read.get() == f.original ? ON : 0;
        if (get(USER + where) == user) return PictureHold.SAME;
        return put(USER + where, user) ? PictureHold.SAME : PictureHold.FAILED;
    }

    private int game(String where, ThreeDOriginalFrame.Frame f) throws Exception {
        boolean keep = keeps(where);
        if (!keep && !owes(where)) return PictureHold.SKIPPED;
        int now = f.read.get();
        if (keep) {
            if (now == f.original) return PictureHold.SAME;
            if (f.refused.open()) return PictureHold.SKIPPED;
            boolean had = owes(where);
            if (!put(LEFT + where, now) || !put(OWED + where, ON)) return PictureHold.FAILED;   // stored before the write
            if (!had) put(DEBTS, Math.max(0, get(DEBTS)) + 1);
            f.write.set(f.original);
            int after = f.read.get();
            if (after == f.original) return PictureHold.WRITTEN;
            if (after != now) f.write.set(now);                        // the vendor moved it elsewhere: its value back
            forget(where);
            return PictureHold.FAILED;
        }
        if (now != f.original) {
            forget(where);
            return PictureHold.SAME;
        }
        int left = get(LEFT + where);
        f.write.set(left == NONE ? f.off : left);
        if (f.read.get() == f.original) return PictureHold.FAILED;
        forget(where);
        return PictureHold.WRITTEN;
    }
}
