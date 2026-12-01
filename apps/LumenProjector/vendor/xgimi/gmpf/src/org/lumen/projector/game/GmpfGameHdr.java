// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;

/**
 * The gmpf driver of core {@link GameHdr} (Z9X, RS 20, Z9X HB; the core reaches it through the family adapter,
 * Family.installGameHdr and Family.gameHdrPicked): the picture settings' HDR tone mapping row is the
 * only HDR setting of these menus (no HGiG row), written in game mode it is the game mode's pick; at the re-send
 * moments of {@link AllmGame#reasserts} (the vendor's game mode event, a stable signal, an HDR type change) the pick
 * goes back 200 ms later where the vendor moved it (the HB 6.17 vendor writes its code default off when the game
 * picture mode loads with HDR10). Calls: getGameModeProp (IGmpf2 55, HB DISPLAY 148), getHdrType (620, HB TV 78), the
 * tone mapping pair (IGmpf2 269 / 270, HB TV 175 / 174), the same ones the menu and the game profile send. Nothing is
 * read before the user picked something in a game.
 */
public final class GmpfGameHdr {
    private static final String TAG = "LumenGameHdr";
    /** HAL thread: the newest check request (an older pending one is dropped) and the end of the echo window. */
    private static int sAsk;
    private static long sEchoUntil;

    private GmpfGameHdr() {}

    /** App start, once: the pick lives in the app's preferences. */
    public static void install(Context c) {
        GameHdr.install(new GameHdrPrefs(c));
    }

    /** The GmTvManager event sink (binder thread): only posts. */
    public static void onTvEvent(final int type, final String msg) {
        if (!AllmGame.reasserts(type, msg) || !GameHdr.picked()) return;
        Hal.run((g, g2) -> ask("event " + type + " " + msg));
    }

    /** HAL thread: one check {@link AllmGame#AFTER_MS} later; a newer request replaces a pending one, an echo is dropped. */
    private static void ask(final String why) {
        if (SystemClock.uptimeMillis() < sEchoUntil) return;                                  // our own write's events
        final int ask = ++sAsk;
        Hal.runDelayed((g, g2) -> {
            if (ask != sAsk) return;
            String r = GameHdr.apply(vendor(g, g2));
            sEchoUntil = SystemClock.uptimeMillis() + AllmGame.ECHO_MS;
            Log.i(TAG, "game mode HDR pick (" + why + "): " + r);
        }, AllmGame.AFTER_MS);
    }

    /**
     * HAL thread, after the tone mapping row's write returned true: in game mode with HDR10 the value read back is the
     * game mode's pick (read only where a store is installed, the app's game module).
     */
    public static void picked(GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!GameHdr.installed() || !GameHdr.running(g2.getGameModeProp())) return;        // reads only in game mode
        int type = g.getHdrType();
        if (type == GameHdr.HDR10) GameHdr.chose(true, type, g2.getHdrDynamicToneMapping() ? GameHdr.MAPPING : GameHdr.OFF);
    }

    /** The gmpf calls of the shared check: tone mapping only (no HGiG call on these menus). */
    static GameHdr.Vendor vendor(final GmpfClient g, final Gmpf2Client g2) {
        return new GameHdr.Vendor() {
            @Override public int[] prop() throws Exception { return g2.getGameModeProp(); }
            @Override public int hdrType() throws Exception { return g.getHdrType(); }
            @Override public int mode() throws Exception { return g2.getHdrDynamicToneMapping() ? GameHdr.MAPPING : GameHdr.OFF; }
            @Override public boolean offers(int mode) { return mode == GameHdr.OFF || mode == GameHdr.MAPPING; }
            @Override public boolean write(int mode) throws Exception {
                g2.setHdrDynamicToneMapping(mode == GameHdr.MAPPING);
                return g2.getHdrDynamicToneMapping() == (mode == GameHdr.MAPPING);
            }
        };
    }
}
