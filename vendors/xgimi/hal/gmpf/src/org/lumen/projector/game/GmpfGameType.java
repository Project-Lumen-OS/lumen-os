// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.GameModeType;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.panel.QuickPanel;

/**
 * The gmpf driver of core {@link GameTypeAuto} (Z9X, RS 20, Z9X HB): the one-time move of an old build's game mode
 * Manual to Auto, per HDMI input. The core reaches it through the family adapter (Family.installGameTypeOnce,
 * Family.gameTypeOnce): {@link GameProfile} runs it on its HAL thread while the input is the vendor's current
 * source (696) with a stable picture, before its own snapshot and before the stock close of a non game source, so both
 * see the input's real type. The calls are the Game mode row's: getGameModeOption (647, HB DISPLAY 77) with
 * getGameModeProp (IGmpf2 55, HB DISPLAY 148) for the type, getHdrType (620, HB TV 78) and the 3D reads (192 / 193,
 * none on the HB) for the row's refusal, setGameModeType(1) (IGmpf2 56, HB DISPLAY 147). Installed by the app only where
 * the family's Lumen wrote Manual ({@code Family.GAME_TYPE_AUTO_ONCE}); nothing is read before that or once every input
 * moved.
 */
public final class GmpfGameType {
    private static final String TAG = "LumenGameType";
    /** QuickPanel's game mode value of Auto (0 off, 1 on, 2 auto). */
    private static final int PANEL_AUTO = 2;
    private static final int[] PORTS = {1, 2};
    private static volatile GameTypeAuto.Store sStore;
    private static volatile Context sApp;

    private GmpfGameType() {}

    /** App start, once (the family's capability): the flags live in the app's preferences. */
    public static void install(Context c) {
        sApp = c.getApplicationContext();
        sStore = new GameTypePrefs(c);
    }

    /**
     * HAL thread, HDMI {@code port} is the vendor's current source with a stable picture: the input's one-time move.
     * The log line, or null when nothing waits there (no HAL call then).
     */
    public static String once(GmpfClient g, Gmpf2Client g2, int port) {
        GameTypeAuto.Store s = sStore;
        if (!GameTypeAuto.pending(s, port)) return null;
        String r;
        try {
            r = GameTypeAuto.once(vendor(g, g2), s, port);
        } catch (Throwable t) {
            return "not read (" + t + "): again at the next session";
        }
        Context app = sApp;
        if (r.startsWith("auto") && app != null) {
            // the quick panel's value when 55 is not trusted shows the new type too
            app.getSharedPreferences(QuickPanel.PREFS, Context.MODE_PRIVATE).edit()
                    .putInt(QuickPanel.KEY_GAME_MODE, PANEL_AUTO).apply();
        }
        return r;
    }

    /**
     * HAL thread, after a Game mode row write that answered true: the user's choice on the input on screen (696, else
     * the HDMI session on screen) is final there, the move never runs on it.
     */
    public static void userChose(GmpfClient g) {
        GameTypeAuto.Store s = sStore;
        if (!GameTypeAuto.pending(s, PORTS[0]) && !GameTypeAuto.pending(s, PORTS[1])) return;
        int src = -1;
        try { src = g.getCurrentInputSource(); } catch (Throwable t) { Log.d(TAG, "696: " + t); }
        int port = src == GmpfClient.SOURCE_HDMI1 ? 1 : src == GmpfClient.SOURCE_HDMI2 ? 2 : GameProfile.activePort();
        if (!GameTypeAuto.pending(s, port)) return;
        GameTypeAuto.userChose(s, port);
        Log.i(TAG, "HDMI " + port + ": the user chose a game mode there, no move to Auto");
    }

    /** The gmpf calls of the shared rule (the Game mode row's: the type read, its Auto refusal, the Auto write). */
    static GameTypeAuto.Vendor vendor(final GmpfClient g, final Gmpf2Client g2) {
        return new GameTypeAuto.Vendor() {
            @Override public int type() throws Exception {
                GameModeOption o = g.getGameModeOption();                                               // 647
                GameState now = GameState.of(g2.getGameModeProp(), o == null ? -1 : o.wire);             // 55
                return now == null ? GameTypeAuto.UNKNOWN : now.auto ? GameTypeAuto.AUTO : GameTypeAuto.MANUAL;
            }
            @Override public boolean refused() throws Exception {                   // the row: Dolby Vision, then 3D
                return g.getHdrType() == GmpfClient.HDR_DOLBY_VISION || g.getCurrent3DFormat() != 1 || g.is3DTo2DEnabled();
            }
            @Override public boolean auto() throws Exception { return g2.setGameModeType(GameModeType.AUTO); }    // 56(1)
        };
    }
}
