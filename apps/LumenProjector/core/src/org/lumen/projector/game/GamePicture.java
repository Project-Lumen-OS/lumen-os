// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.List;

/**
 * The game picture and what is left of the removed option Allow picture mode in game mode.
 *
 * <h3>Stock</h3> On every line with a game mode (the MT9681 lines, the gmpf HIDL line, the gmpf AIDL line) the vendor
 * runs its low latency game processing only inside its own game picture: the game mode start (setGameModeState 0) loads
 * picture 4, and the vendor's picture setter applies the PQ game flag stored with the picture it loads (its display
 * library's Msrv_Tv_ControlV2::_setPictureMode logs PQCfg game/pc/film from the picture table, where u8gameMode is 1
 * only in picture 4; the porting layer's PlatformPicture::setPqMode keeps m_bGameModeEnable only for PQ mode 1). Any
 * other picture mode loads with the game flag 0: the input lag and the 4:4:4 path of the game mode go, while
 * getGameModeProp still reads on. No vendor call sets the flag for another picture,
 * so the option was dead on every line and is gone; the menu names the game picture while the game mode runs
 * ({@link #GAME_TOKEN}).
 *
 * <h3>Copy into Game</h3> The menu's copy of a picture mode's values into the game picture (lumen-menu InputCopy) needs
 * both: the adapter names the game picture ({@link #GAME_TOKEN}; MT9681 by the game mode state, the gmpf AIDL line by
 * {@link #modeToken}) and the vendor keeps user values of picture 4 (the field rules of its picture database list mode 4
 * on the MT9681 lines and the gmpf AIDL line). The gmpf HIDL line's rules list no picture field for mode 4 (the vendor
 * keeps no user value of that line's game picture), so its menu keeps the row off with that reason.
 *
 * <h3>Left over</h3> While the option was on, Lumen turned the settings that add frames of delay (motion compensation,
 * noise reduction) off under the user's pick and held the user's own level per picture mode and HDR type in the app's
 * store. {@link #restore} gives each held level back once the game mode reads off, where the setting still reads off (a
 * level the user moved since stays), and empties the store; with nothing held nothing is read. One rule, one
 * {@link Vendor} per HAL family. Plain Java (host-tested by test/game).
 */
public final class GamePicture {
    /** No value: an unread level, nothing held. */
    public static final int NONE = -1;
    /** getGameModeProp state of a running game mode. */
    public static final int GAME_ON = 0;
    /** The picture mode token of the vendor's own game picture (label "Game"). */
    public static final String GAME_TOKEN = "game";
    /**
     * The vendor's id of its game picture, picture mode 4 on every line with a game mode (its picture table sets the PQ
     * game flag in row 4 only). The gmpf getters (HIDL 666, AIDL TV 34) read it while the game mode runs; the MT9681
     * getter answers the user's mode there, so that family names the game picture by the game mode state instead.
     */
    public static final int MODE = 4;

    private static final String PICK = "pick_", HELD = "held_";

    /** Where the held levels live (the app's own preferences on the device), every value an int, NONE removes it. */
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
    }

    /** The family's stock calls, on its HAL thread. */
    public interface Vendor {
        /** getGameModeProp {state, type, option} (IGmpf2 55, MT9681 / HB DisplayManager 148). */
        int[] prop() throws Exception;

        /** getHdrType (gmpf HIDL 620, gmpf AIDL / MT9681 TV 78). */
        int hdrType() throws Exception;

        /** The picture mode on screen (MT9681 / gmpf AIDL TV 34, gmpf HIDL 668). */
        int mode() throws Exception;

        /** The settings that add frames of delay this model offers. */
        List<Latency> latency();
    }

    private GamePicture() {}

    /** True when {@code prop} (getGameModeProp) reads a running game mode. */
    public static boolean running(int[] prop) {
        return prop != null && prop.length > 0 && prop[0] == GAME_ON;
    }

    /** True when a picture mode read ({@code raw}, null = not read) is the vendor's game picture {@link #MODE}. */
    public static boolean isGame(Integer raw) {
        return raw != null && raw == MODE;
    }

    /**
     * The picture mode token of a gmpf read: the game picture is {@link #GAME_TOKEN} (the picture mode row shows Game,
     * Copy into Game keys its values by it), any other read keeps the adapter's own token {@code other}.
     */
    public static String modeToken(Integer raw, String other) {
        return isGame(raw) ? GAME_TOKEN : other;
    }

    /** The store key of the user's own level of setting {@code name} in {@code mode} with {@code hdrType}. */
    public static String heldKey(int mode, int hdrType, String name) {
        return HELD + mode + "_" + hdrType + "_" + name;
    }

    private static boolean any(Store s, String prefix) {
        for (String k : s.keys()) if (k.startsWith(prefix)) return true;
        return false;
    }

    /**
     * One check at a re-send moment: the old picks go; while the game mode runs the held levels wait; when it reads off,
     * each held level of the mode on screen comes back where the setting still reads off, and its hold goes either way.
     * Nothing held: no call. Returns the log line.
     */
    public static String restore(Vendor v, Store s) throws Exception {
        if (any(s, PICK)) for (String k : s.keys()) if (k.startsWith(PICK)) s.put(k, NONE);
        if (!any(s, HELD)) return "kept: nothing held";
        if (running(v.prop())) return "kept: game mode on, the held levels come back when it ends";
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

    /** App start, once: where the held levels live (GamePicturePrefs on the device, a test store on the host). */
    public static void install(Store s) { sStore = s; }

    /** True when the app's store holds a level (or an old pick): no vendor call is needed before that. */
    public static boolean busy() {
        Store s = sStore;
        return s != null && !s.keys().isEmpty();
    }

    /** {@link #restore(Vendor, Store)} with the app's store; nothing read before {@link #install}. */
    public static String restore(Vendor v) throws Exception {
        Store s = sStore;
        return s == null ? "kept: no store" : restore(v, s);
    }

    // ------------------------------------------------------------------ the user's own values of the game picture

    /*
     * The game picture has two layers on the lines whose vendor keeps user values of picture 4 (the MT9681 lines, the
     * gmpf AIDL line): the values of picture 4 the picture settings page writes and reads, and the game picture style
     * of the game menu (setGamePictureMode, TITAN Noir Max beta25 log): the style writes its own table (sharpness,
     * saturation, colour temperature, white balance) to the hardware over those values and leaves them stored, so the
     * page still shows them. Stock never meets the two: its page refuses every row in game mode. Lumen opens the page
     * there, so a value the user wrote in the game picture was undone at the next style send (Lumen's re-send after a
     * game mode start, a stable signal, an HDR type change; stock afterGameModeApi after a speed change). Rule: the last
     * thing the user did leads. A value of the page written in game mode makes the user's own values lead on that HDMI
     * input and signal kind (the style is not sent over them); a style picked in the game menu, or a reset of the picture
     * mode, gives the lead back to the style. Nothing stored = the style leads, as before.
     */

    private static final String OWN = "own_";

    /** A read of the vendor's HDR type (getHdrType) for {@link #styleMay}. */
    public interface HdrRead {
        int read() throws Exception;
    }

    /** The store key of the user's own values of the game picture on HDMI {@code port} with {@code hdrType}. */
    public static String ownKey(int port, int hdrType) {
        return OWN + port + "_" + hdrType;
    }

    private static boolean ownOn(Store s, int port) {
        for (String k : s.keys()) if (k.startsWith(OWN + port + "_") && s.get(k) == 1) return true;
        return false;
    }

    /**
     * After the user's write of a picture settings page row that the vendor took while the game mode runs on HDMI
     * {@code port} with {@code hdrType}: the user's own values lead there; {@code reset} (the picture mode's reset)
     * gives the lead back to the style. No HDMI port: nothing kept.
     */
    public static void edited(Store s, int port, int hdrType, boolean reset) {
        if (port < 1) return;
        s.put(ownKey(port, hdrType), reset ? NONE : 1);
    }

    /** A game picture style the user picked in the game menu on HDMI {@code port}: the style leads again there. */
    public static void styled(Store s, int port) {
        for (String k : s.keys()) if (k.startsWith(OWN + port + "_")) s.put(k, NONE);
    }

    /**
     * True when the game picture style may be sent again on HDMI {@code port} (a re-send moment): no own values kept
     * on that port (nothing read), else the HDR type is read and the style goes only where the user's values do not
     * lead for it; an unreadable HDR type sends nothing over them.
     */
    public static boolean styleMay(Store s, int port, HdrRead hdr) {
        if (!ownOn(s, port)) return true;
        try {
            return s.get(ownKey(port, hdr.read())) != 1;
        } catch (Throwable t) {
            return false;
        }
    }

    private static volatile Store sOwn;

    /** App start, once, on the families whose page opens in game mode: where the lead lives (GamePicturePrefs.installOwn). */
    public static void installOwn(Store s) { sOwn = s; }

    /** True once the app's store of the user's own values is there (nothing is read for it before). */
    public static boolean ownKept() { return sOwn != null; }

    /** {@link #edited(Store, int, int, boolean)} with the app's store; nothing kept before {@link #installOwn}. */
    public static void edited(int port, int hdrType, boolean reset) {
        Store s = sOwn;
        if (s != null) edited(s, port, hdrType, reset);
    }

    /** {@link #styled(Store, int)} with the app's store. */
    public static void styled(int port) {
        Store s = sOwn;
        if (s != null) styled(s, port);
    }

    /** {@link #styleMay(Store, int, HdrRead)} with the app's store; true (the style leads) before {@link #installOwn}. */
    public static boolean styleMay(int port, HdrRead hdr) {
        Store s = sOwn;
        return s == null || styleMay(s, port, hdr);
    }

    /** The family's send of the game picture style on HDMI {@code port} (its game menu gate, on its HAL thread). */
    public interface StyleSender {
        void send(int port);
    }

    private static volatile StyleSender sSender;

    /** App start, once, the families whose game menu sends a game picture style: how the style goes out again. */
    public static void sendStyleWith(StyleSender s) { sSender = s; }

    /**
     * A reset of the picture mode in game mode on HDMI {@code port} (the vendor refuses its own picture reload there):
     * the lead goes back to the style and the family sends it now, so the hardware leaves the old values. Nothing sent
     * without a sender.
     */
    public static boolean resetInGame(int port, int hdrType) {
        edited(port, hdrType, true);
        StyleSender s = sSender;
        if (s == null || port < 1) return false;
        s.send(port);
        return true;
    }
}
