// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;

/**
 * The gmpf driver of core {@link GameHdr} (Z9X, RS 20, Z9X HB; the core reaches it through the family adapter,
 * Family.installGameKeeps, the row through panel.GmpfProRows): the picture settings' HDR tone mapping row is the
 * only HDR setting of these menus (no HGiG row), written in game mode it is the game mode's pick; at the re-send
 * moments of {@link AllmGame#reasserts} (the vendor's game mode event, a stable signal, an HDR type change) the pick
 * goes back 200 ms later where the vendor moved it, after the user's picture mode ({@link GmpfGameKeep}; the HB 6.17
 * vendor writes its code default off when the game picture mode loads with HDR10). Calls: getGameModeProp (IGmpf2 55, HB DISPLAY 148), getHdrType (620, HB TV 78), the
 * tone mapping pair (IGmpf2 269 / 270, HB TV 175 / 174), the same ones the menu and the game profile send. Nothing is
 * read before the user picked something in a game.
 */
public final class GmpfGameHdr {
    private GmpfGameHdr() {}

    /**
     * HAL thread, after the tone mapping row's write returned true: in game mode with HDR10 the value read back is the
     * game mode's pick (read only where a store is installed, the app's game module).
     */
    public static void picked(GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!GameHdr.installed() || !GameState.running(g2.getGameModeProp())) return;        // reads only in game mode
        int type = g.getHdrType();
        if (type == GameHdr.HDR10) GameHdr.chose(true, type, g2.getHdrDynamicToneMapping() ? GameHdr.MAPPING : GameHdr.OFF);
    }

    /** The gmpf calls of the shared check: tone mapping only (no HGiG call on these menus). */
    private static GameHdr.Vendor vendor(final GmpfClient g, final Gmpf2Client g2) {
        return new GameHdr.Vendor() {
            @Override public int[] prop() throws Exception { return g2.getGameModeProp(); }
            @Override public int hdrType() throws Exception { return g.getHdrType(); }
            @Override public int mode() throws Exception { return g2.getHdrDynamicToneMapping() ? GameHdr.MAPPING : GameHdr.OFF; }
            @Override public boolean offers(int mode) { return mode == GameHdr.OFF || mode == GameHdr.MAPPING; }
        };
    }

    /** HAL thread, a re-send moment: the pick back where the vendor moved it. */
    static String keep(GmpfClient g, Gmpf2Client g2) throws Exception {
        return GameHdr.apply(vendor(g, g2), mode -> {
            g2.setHdrDynamicToneMapping(mode == GameHdr.MAPPING);
            return g2.getHdrDynamicToneMapping() == (mode == GameHdr.MAPPING);
        });
    }
}
