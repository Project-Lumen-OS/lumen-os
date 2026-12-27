// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.Marks;

/**
 * The preferences of {@link GameHold}: the switches of the page Game mode, the inputs that the user marked, what the user had on an
 * input that has the settings for a console, and what Lumen knows of the keystone. File and keys stay: an update may come in the
 * middle of a game.
 */
public final class GamePrefs implements GameHold.Store {
    private static final String TAG = "LumenGame", FILE = "lumen_game";
    private static final String CONSOLES = "auto_console", FAST = "hfr_consoles", TOP = "top_speed", MARK = "console_port_";
    private static final String APPLIED = "applied_", MODE = "prev_state_", OPTION = "prev_opt_", SET = "set_opt_", TRIES = "restore_attempts_";
    private static final String ULTRA = "u120_pending", FULL_FRAME = "kst_neutral";
    /** Of older versions. */
    private static final String[] OLD = {"set_allm_", "prev_panel_", "restore_deferred_"};
    private static final String PANEL_FILE = "lumen_panel";
    private static final String[] OLD_PANEL = {"game_mode", "ultra_120"};

    private final SharedPreferences prefs;
    private final boolean consoles;

    public GamePrefs(Context c) { this(c, true); }

    /** {@code consoles}: the switch for consoles as it comes; off where the stock starts the game mode by itself. */
    public GamePrefs(Context c, boolean consoles) {
        prefs = file(c, FILE);
        this.consoles = consoles;
    }

    private static SharedPreferences file(Context c, String name) { return c.getApplicationContext().getSharedPreferences(name, Context.MODE_PRIVATE); }

    /** App start: the menu's own copies of the game mode and of Ultra 120 Hz, which the vendor tells by itself, go. */
    public static void forgetCopies(Context c) {
        SharedPreferences p = file(c, PANEL_FILE);
        for (String k : OLD_PANEL) if (p.contains(k)) p.edit().remove(k).apply();
    }

    // ------------------------------------------------------------------ the switches

    @Override public boolean consoles() { return prefs.getBoolean(CONSOLES, consoles); }

    /** Off as it comes: the stock never does it, and no console has been tried with it. */
    @Override public boolean fastConsoles() { return prefs.getBoolean(FAST, false); }

    @Override public boolean topSpeed() { return prefs.getBoolean(TOP, true); }

    @Override public boolean marked(int port) { return port > 0 && prefs.getBoolean(MARK + port, false); }

    void consoles(boolean on) { put(CONSOLES, on); }

    void fastConsoles(boolean on) { put(FAST, on); }

    void mark(int port, boolean on) { put(MARK + port, on); }

    private void put(String key, boolean on) {
        prefs.edit().putBoolean(key, on).apply();
        Log.i(TAG, key + "=" + on);
    }

    // ------------------------------------------------------------------ what the user had

    @Override public GameHold.Kept load(int port) {
        if (!prefs.getBoolean(APPLIED + port, false)) return null;
        return new GameHold.Kept(prefs.getInt(MODE + port, GameState.UNKNOWN), prefs.getInt(OPTION + port, GameState.UNKNOWN),
                prefs.getInt(SET + port, GameState.UNKNOWN), prefs.getInt(TRIES + port, 0));
    }

    @Override public boolean save(int port, GameHold.Kept k) {
        String[] keys = {APPLIED + port, MODE + port, OPTION + port, SET + port, TRIES + port};
        if (k == null) {
            Marks.paid(prefs, e -> {
                for (String old : OLD) e.remove(old + port);
                for (String key : keys) e.remove(key);
            });
            return true;
        }
        return Marks.keep(prefs, e -> {
            for (String old : OLD) e.remove(old + port);
            e.putBoolean(APPLIED + port, true).putInt(MODE + port, k.mode).putInt(OPTION + port, k.option).putInt(SET + port, k.set)
                    .putInt(TRIES + port, k.tries);
        }, keys);
    }

    @Override public boolean owesUltra() { return prefs.getBoolean(ULTRA, false); }

    @Override public boolean oweUltra(boolean owed) {
        if (owed == owesUltra()) return true;
        if (owed) return Marks.keep(prefs, e -> e.putBoolean(ULTRA, true), ULTRA);
        Marks.paid(prefs, e -> e.putBoolean(ULTRA, false));
        return true;
    }

    // ------------------------------------------------------------------ the keystone

    /*
     * Top speed puts the picture back to its full frame, so Lumen takes it by itself only where that changes nothing. The four corners
     * alone cannot tell: a 3x3 keystone may be on with all of them in place, and its mode has no checked read.
     */

    @Override public boolean fullFrame() { return prefs.getBoolean(FULL_FRAME, false); }

    /** The keystone has been set by hand or by the projector. Any thread. */
    public static void keystoneChanged(Context c, String why) { keystone(c, false, why); }

    /** The full frame has been set. Any thread. */
    public static void keystoneFullFrame(Context c, String why) { keystone(c, true, why); }

    private static void keystone(Context c, boolean full, String why) {
        SharedPreferences p = file(c, FILE);
        if (p.getBoolean(FULL_FRAME, false) == full) return;
        p.edit().putBoolean(FULL_FRAME, full).apply();
        Log.i(TAG, (full ? "the keystone is the full frame: " : "the keystone has changed: ") + why);
    }
}
