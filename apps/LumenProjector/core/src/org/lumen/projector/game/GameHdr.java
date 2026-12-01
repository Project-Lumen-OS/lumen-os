// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * The HDR choice of the game mode (stock xhplayer HDR_SETTINGS: off, dynamic tone mapping, HGiG; HDR10 only), kept for
 * every later game mode start as the user last picked it while a game ran.
 *
 * <h3>Stock</h3> The X50 / TITAN / RS30 / MIRA / AURA vendor (DispDispatchV4 of its TV library, 1.3.38 line) ends every
 * setGameModeState(0) with a toggle of the HDMI source's tone mapping to its PQ database disp_config_static
 * dtmo_for_game_mode ("-1:1:1:1" on every model that has the row: HDMI 1..3 on; the AURA 3 Max has no row, the code
 * default "-1:0:0:0" turns it off), not saved; HGiG lives in RAM only and goes off when the game mode ends and on
 * every source switch. The HB 6.17 vendor writes the same code default (off) when the game picture mode loads with
 * HDR10. So a stock user's pick in the game menu lasts until the next game mode start. The Z9X 6.15 vendor has no such
 * write (it keeps the tone mapping per picture mode key). Lumen keeps the pick instead (the user's wish, TITAN Noir Max
 * owner on AVS): never picked = the vendor's value, as stock.
 *
 * <h3>When</h3> {@link #chose}: the user's own pick (the game menu's HDR item, the tone mapping row of the picture
 * settings) while game mode runs with HDR10, read back from the vendor. {@link #apply}: at the game picture re-send
 * moments of {@link AllmGame#reasserts} (a game mode start, a vendor game mode event, a stable signal, an HDR type
 * change), after the vendor's own chain, only while game mode runs with HDR10, and only when the vendor's value
 * differs. Outside game mode the picture modes keep their own value (the vendor's per key storage). One rule, one
 * {@link Vendor} per HAL family. Plain Java (host-tested by test/game).
 */
public final class GameHdr {
    /** No pick kept yet. */
    public static final int NONE = -1;
    /** The stock HDR item values (xhplayer OtherViewModel MODE_*). */
    public static final int OFF = 0, MAPPING = 1, HGIG = 2;
    /** getHdrType of an HDR10 signal, the only one the HDR item takes (stock MutexManager hdr_settings_mutex). */
    public static final int HDR10 = 1;
    /** getGameModeProp state of a running game mode. */
    public static final int GAME_ON = 0;

    /** Where the pick lives (the app's own preferences on the device). */
    public interface Store {
        int load();

        void save(int mode);
    }

    /** The family's stock calls, on its HAL thread. */
    public interface Vendor {
        /** getGameModeProp {state, type, option} (IGmpf2 55, MT9681 / HB DisplayManager 148). */
        int[] prop() throws Exception;

        /** getHdrType (Z9X 620, HB / MT9681 TV 78). */
        int hdrType() throws Exception;

        /** Stock getCurrentHdrMode: HGiG (TV 192) first, then the tone mapping switch (175 / IGmpf2 269); -1 unread. */
        int mode() throws Exception;

        /** Does the family write this value (HGiG only where the HGiG call is)? */
        boolean offers(int mode);

        /** Stock setHdrMode (tone mapping, then HGiG where there is one), read back: true when it reads {@code mode}. */
        boolean write(int mode) throws Exception;
    }

    private GameHdr() {}

    /** Plain name for the log. */
    public static String name(int mode) {
        return mode == OFF ? "off" : mode == MAPPING ? "tone mapping" : mode == HGIG ? "HGiG" : "unknown " + mode;
    }

    static boolean valid(int mode) {
        return mode >= OFF && mode <= HGIG;
    }

    /** True when {@code prop} (getGameModeProp) reads a running game mode. */
    public static boolean running(int[] prop) {
        return prop != null && prop.length > 0 && prop[0] == GAME_ON;
    }

    /**
     * The user's own pick, read back after the write: kept when game mode runs and the signal is HDR10. True when it
     * is the kept value now (saved only when it changed).
     */
    public static boolean chose(Store s, boolean running, int hdrType, int mode) {
        if (!valid(mode) || !running || hdrType != HDR10) return false;
        if (s.load() != mode) s.save(mode);
        return true;
    }

    /** {@link #chose(Store, boolean, int, int)} with the app's store; false before {@link #install}. */
    public static boolean chose(boolean running, int hdrType, int mode) {
        Store s = sStore;
        return s != null && chose(s, running, hdrType, mode);
    }

    /** One check at a re-send moment. Returns the log line; it starts with "back" exactly when the pick was written. */
    public static String apply(Vendor v, Store s) throws Exception {
        int want = s.load();
        if (!valid(want)) return "kept: no HDR pick in game yet";
        if (!running(v.prop())) return "kept: game mode off";
        int type = v.hdrType();
        if (type != HDR10) return "kept: HDR type " + type + ", not HDR10";
        if (!v.offers(want)) return "kept: " + name(want) + " is not on this model";
        int now = v.mode();
        if (now == want) return "kept: " + name(want);
        if (!v.write(want)) return "could not set " + name(want) + " (vendor had " + name(now) + ")";
        return "back to " + name(want) + " (vendor had " + name(now) + ")";
    }

    /** {@link #apply(Vendor, Store)} with the app's store; nothing read before {@link #install}. */
    public static String apply(Vendor v) throws Exception {
        Store s = sStore;
        return s == null ? "kept: no store" : apply(v, s);
    }

    // ------------------------------------------------------------------ the app's store

    private static volatile Store sStore;

    /** App start, once: where the pick lives (GameHdrPrefs on the device, a test store on the host; null drops it). */
    public static void install(Store s) { sStore = s; }

    /** True once the app installed its store (the game module of the app runs). */
    public static boolean installed() { return sStore != null; }

    /** True when the app's store holds a pick: no vendor call is needed before that. */
    public static boolean picked() {
        Store s = sStore;
        return s != null && valid(s.load());
    }
}
