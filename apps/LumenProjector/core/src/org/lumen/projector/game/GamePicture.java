// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.List;

/**
 * The picture mode of the game mode, when the user allows it (Lumen option "Allow picture mode in game mode", menu row
 * game.picture_free; off = stock).
 *
 * <h3>Stock</h3> Every stock settings app refuses the picture mode list while the game mode runs (core-menu
 * PictureSettingsRule.gamePictureMode). The vendor itself refuses only its own game picture: any other mode written in
 * game mode loads that mode's own stored values, its motion compensation and noise reduction too (X50 / TITAN 1.3.38
 * picture database tbl_PicMode_Setting: Cinema MEMC 2; the game pictures of tbl_GamePicMode_Setting all have noise
 * reduction 0 and MEMC 0 but Sports). A TITAN owner had HDR10 Cinema with MEMC on under game mode and more than a second
 * of lag.
 *
 * <h3>With the option on</h3> The user's own pick while game mode runs ({@link #chose}) is the game mode's picture mode
 * for that HDR type, kept in the app's preferences. At the game picture re-send moments of {@link AllmGame#reasserts}
 * and right after a pick ({@link #apply}) the pick goes back on screen where the vendor's game picture replaced it,
 * then the settings that add frames of delay ({@link Latency}: motion compensation, noise reduction) go off when they
 * read on (a level another option keeps, {@link Latency#kept}, stays: the Original frame rate the user allows in game
 * mode). The user's own level of each is held per picture mode and HDR type (never Lumen's own off) and written back
 * when game mode has ended, so the picture mode outside games keeps its values. While a pick leads ({@link #leads}),
 * the family does not send the game picture again (it would load the game picture over the user's mode); a game
 * picture the user chooses in the game menu drops the pick ({@link #drop}). The game mode itself is never written: its
 * low latency path stays the vendor's. One rule, one {@link Vendor} per HAL family. Plain Java (host-tested by
 * test/game).
 *
 * <h3>Input lag of a pick</h3> Where the vendor's low latency game processing lives only in its game picture
 * ({@link Vendor#gameOnlyLowLatency}), a pick costs that processing while the game mode still reads on: TITAN Noir
 * beta22 (FS's logcat, 2026-12-09) loads any other mode with PQ game flag 0, DLC game mode 0 and "exit from game mode"
 * in the vendor's picture setter, about 100 ms more lag, and the only setter of that processing is the game mode start
 * (setGameModeState 0), which loads the game picture again. Stock never meets this (its settings refuse the list in game
 * mode), so nothing can re-apply it under the user's mode: each pick of another mode tells the user once
 * ({@link Notice#lag}), and a game picture chosen in the game menu brings the low lag back (the vendor's own setter).
 */
public final class GamePicture {
    /** No value: no pick, no hold, an unread level. */
    public static final int NONE = -1;
    /** getGameModeProp state of a running game mode. */
    public static final int GAME_ON = 0;

    private static final String PICK = "pick_", HELD = "held_";

    /** Where picks and holds live (the app's own preferences on the device), every value an int, NONE removes it. */
    public interface Store {
        int get(String key);

        void put(String key, int value);

        java.util.Set<String> keys();
    }

    /** One setting that adds frames of delay, with the family's stock calls (HAL thread). */
    public interface Latency {
        /** Short name, part of the hold key ("memc", "nr"). */
        String name();

        /** The level now; NONE when unread. */
        int read() throws Exception;

        /** The level that adds no frame. */
        int off();

        /** The stock setter, read back: true when it reads {@code level}. */
        boolean write(int level) throws Exception;

        /**
         * True when {@code level} stays on in game mode: another option of the user keeps it and it adds no frame of
         * delay (the Original frame rate under Allow original frame rate in game mode, org.lumen.aipq.GameOriginalFrame).
         */
        default boolean kept(int level) { return false; }
    }

    /** The family's stock calls, on its HAL thread. */
    public interface Vendor {
        /** getGameModeProp {state, type, option} (IGmpf2 55, MT9681 / HB DisplayManager 148). */
        int[] prop() throws Exception;

        /** getHdrType (Z9X 620, HB / MT9681 TV 78). */
        int hdrType() throws Exception;

        /** The picture mode on screen (MT9681 / HB TV 34, Z9X 668). */
        int mode() throws Exception;

        /** The stock picture mode setter, read back: true when the mode reads {@code mode}. */
        boolean write(int mode) throws Exception;

        /** True for the vendor's own game picture mode (picking it is going back to the game pictures). */
        boolean gamePicture(int mode);

        /** The settings that add frames of delay this model offers. */
        List<Latency> latency();

        /**
         * True when the vendor runs its low latency game processing only inside its game picture, so another picture
         * mode under the game mode adds input lag (the MT9681 lines); false where that is not proven.
         */
        default boolean gameOnlyLowLatency() { return false; }
    }

    /** What the user is told when a pick costs the vendor's low latency processing (the app's toast). */
    public interface Notice {
        void lag();
    }

    private GamePicture() {}

    /** What the menu shows of a running game mode ({@link #shown}). */
    public enum Shown {
        /** the picture mode and the game mode as the family reads them */
        AS_READ,
        /** the picture mode row names the vendor's game picture ({@link #GAME_TOKEN}), whatever the getter answers */
        GAME_PICTURE,
        /** the game mode row reads off: the vendor's low latency processing has left with the user's pick */
        LOW_LATENCY_LEFT
    }

    /** The picture mode token of the vendor's own game picture (label "Game"). */
    public static final String GAME_TOKEN = "game";

    /**
     * What the menu shows while the game mode runs, so it never claims what the vendor does not run (FS Home Theater,
     * TITAN Noir Max beta22..24, Discord "Picture mode change silently exits game mode": the vendor loads its game
     * picture 4 at game mode on while its picture getter keeps answering the user's mode, and a pick of another mode
     * leaves its game processing while getGameModeProp still reads on). Without a pick the vendor runs its game
     * picture; with a pick where the low latency lives only in that picture ({@link Vendor#gameOnlyLowLatency}) the
     * game mode is off in effect, and the user's mode on screen reads as itself. Turning the game mode on again sends
     * the vendor's own start, which brings the game picture and its low latency back (the family drops the pick then).
     *
     * @param running            getGameModeProp reads a running game mode ({@link #running})
     * @param leads              a pick of the HDR type on screen leads ({@link #leads(Store, boolean, int)})
     * @param gameOnlyLowLatency the family's {@link Vendor#gameOnlyLowLatency}
     */
    public static Shown shown(boolean running, boolean leads, boolean gameOnlyLowLatency) {
        if (!running) return Shown.AS_READ;
        if (!leads) return Shown.GAME_PICTURE;
        return gameOnlyLowLatency ? Shown.LOW_LATENCY_LEFT : Shown.AS_READ;
    }

    /** True when {@code prop} (getGameModeProp) reads a running game mode. */
    public static boolean running(int[] prop) {
        return prop != null && prop.length > 0 && prop[0] == GAME_ON;
    }

    /** The store key of the pick of HDR type {@code hdrType}. */
    public static String pickKey(int hdrType) {
        return PICK + hdrType;
    }

    /** The store key of the user's own level of setting {@code name} in {@code mode} with {@code hdrType}. */
    public static String heldKey(int mode, int hdrType, String name) {
        return HELD + mode + "_" + hdrType + "_" + name;
    }

    private static boolean any(Store s, String prefix) {
        for (String k : s.keys()) if (k.startsWith(prefix)) return true;
        return false;
    }

    /** True when a pick of any HDR type leads the game mode (the option on): reads nothing. */
    public static boolean leads(Store s, boolean option) {
        return option && any(s, PICK);
    }

    /** True when the pick of {@code hdrType} leads the game mode (the option on). */
    public static boolean leads(Store s, boolean option, int hdrType) {
        return option && s.get(pickKey(hdrType)) != NONE;
    }

    /** A game picture the user chose in the game menu: the pick of that HDR type goes, the game pictures lead again. */
    public static void drop(Store s, int hdrType) {
        s.put(pickKey(hdrType), NONE);
    }

    /**
     * The user's own picture mode write, read back as {@code mode}: with the option on and game mode running it is the
     * pick of the HDR type on screen (the vendor's game picture is no pick). Returns the log line; it starts with
     * "picked" exactly when a pick was kept (the family then runs {@link #apply} at once).
     */
    public static String chose(Vendor v, Store s, boolean option, int mode) throws Exception {
        if (!option) return "kept: option off";
        if (!running(v.prop())) return "kept: game mode off";
        int hdr = v.hdrType();
        if (v.gamePicture(mode)) {
            drop(s, hdr);
            return "game picture " + mode + ": no pick for HDR type " + hdr;
        }
        s.put(pickKey(hdr), mode);
        if (!v.gameOnlyLowLatency()) return "picked mode " + mode + " for HDR type " + hdr;
        Notice n = sNotice;
        if (n != null) n.lag();
        return "picked mode " + mode + " for HDR type " + hdr + " (the vendor's low latency processing stays in its game picture)";
    }

    /**
     * One check at a re-send moment or right after a pick. Nothing kept: no call. Game mode off: the held levels of the
     * mode on screen come back. Option off: the picks go. Else the pick of the HDR type on screen is written where the
     * vendor moved it, then the latency settings go off. Returns the log line.
     */
    public static String apply(Vendor v, Store s, boolean option) throws Exception {
        if (!option && any(s, PICK)) for (String k : s.keys()) if (k.startsWith(PICK)) s.put(k, NONE);
        if (!any(s, PICK) && !any(s, HELD)) return "kept: nothing picked";
        if (!running(v.prop())) return "game mode off: " + restore(v, s);
        if (!option) return "kept: option off, the held levels come back when game mode ends";
        int hdr = v.hdrType();
        int want = s.get(pickKey(hdr));
        if (want == NONE) return "kept: no pick for HDR type " + hdr;
        int now = v.mode();
        String head = "kept: mode " + want;
        if (now != want) {
            if (!v.write(want)) return "could not set mode " + want + " (vendor had " + now + ")";
            head = "back to mode " + want + " (vendor had " + now + ")";
        }
        return head + "; " + quiet(v, s, want, hdr);
    }

    /** Each latency setting that reads on: the user's level held (ours is always off), then off. */
    private static String quiet(Vendor v, Store s, int mode, int hdr) throws Exception {
        StringBuilder b = new StringBuilder();
        for (Latency l : v.latency()) {
            int now = l.read();
            if (now == NONE || now == l.off() || l.kept(now)) continue;
            s.put(heldKey(mode, hdr, l.name()), now);
            b.append(l.write(l.off()) ? l.name() + " off (was " + now + ") " : l.name() + " could not be turned off ");
        }
        return b.length() == 0 ? "latency settings off" : b.toString().trim();
    }

    /** Game mode off: the held levels of the mode on screen back where they still read off; their holds go. */
    private static String restore(Vendor v, Store s) throws Exception {
        if (!any(s, HELD)) return "nothing held";
        int hdr = v.hdrType();
        int mode = v.mode();
        StringBuilder b = new StringBuilder();
        for (Latency l : v.latency()) {
            String key = heldKey(mode, hdr, l.name());
            int held = s.get(key);
            if (held == NONE) continue;
            s.put(key, NONE);
            if (l.read() != l.off()) {
                b.append(l.name()).append(" moved since, kept ");
                continue;
            }
            b.append(l.write(held) ? l.name() + " back to " + held + " " : l.name() + " could not be set back ");
        }
        return b.length() == 0 ? "nothing held for mode " + mode : b.toString().trim();
    }

    // ------------------------------------------------------------------ the app's store

    private static volatile Store sStore;
    private static volatile Notice sNotice;

    /** App start, once: how a pick that costs the vendor's low latency is told (null: not told). */
    public static void notice(Notice n) { sNotice = n; }

    /** App start, once: where picks and holds live (GamePicturePrefs on the device, a test store on the host). */
    public static void install(Store s) { sStore = s; }

    /** True once the app installed its store (the game module of the app runs). */
    public static boolean installed() { return sStore != null; }

    /** True when the app's store holds a pick or a hold: no vendor call is needed before that. */
    public static boolean busy() {
        Store s = sStore;
        return s != null && !s.keys().isEmpty();
    }

    /** {@link #leads(Store, boolean)} with the app's store. */
    public static boolean leads(boolean option) {
        Store s = sStore;
        return s != null && leads(s, option);
    }

    /** {@link #leads(Store, boolean, int)} with the app's store. */
    public static boolean leads(boolean option, int hdrType) {
        Store s = sStore;
        return s != null && leads(s, option, hdrType);
    }

    /** {@link #drop(Store, int)} with the app's store. */
    public static void drop(int hdrType) {
        Store s = sStore;
        if (s != null) drop(s, hdrType);
    }

    /** {@link #chose(Vendor, Store, boolean, int)} with the app's store; nothing read before {@link #install}. */
    public static String chose(Vendor v, boolean option, int mode) throws Exception {
        Store s = sStore;
        return s == null ? "kept: no store" : chose(v, s, option, mode);
    }

    /** {@link #apply(Vendor, Store, boolean)} with the app's store; nothing read before {@link #install}. */
    public static String apply(Vendor v, boolean option) throws Exception {
        Store s = sStore;
        return s == null ? "kept: no store" : apply(v, s, option);
    }
}
