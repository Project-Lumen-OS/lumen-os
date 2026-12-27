// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.DolbyMode;
import org.lumen.aipq.DolbyScreen;
import org.lumen.menu.PictureNow;
import org.lumen.projector.hal.ColorGmpf;
import org.lumen.projector.hal.HdmiGmpf;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.source.HdmiSequences;

import java.util.Set;

/**
 * The picture mode on screen of the MT9681 models. The getter (34) answers the user's mode while the vendor's game picture
 * runs, and an id of its own while Dolby Vision plays, so the game mode and the Dolby Vision mode have a say in it.
 */
public final class Mt9681PictureNow {
    /** HDR Vivid: a signal's own mode on every stock tree that has it, so no model offers it (hal/picture_modes.tsv). */
    private static final int HDR_VIVID = 26;
    private static final String HDR_VIVID_TOKEN = "hdr_vivid";

    private Mt9681PictureNow() {}

    /** The token of a vendor id on this model, null for an id that none of its lists has. */
    public static String name(ModelMenu menu, int id) { return id == HDR_VIVID ? HDR_VIVID_TOKEN : menu.pictureToken(id); }

    /** From the answers of one read pass; {@code dolby}: {@link #dolby}. */
    public static PictureNow of(ModelMenu menu, Integer mode, boolean gameRuns, Set<Integer> userIds, String dolby) {
        return PictureNow.of(mode, gameRuns, id -> name(menu, id), userIds, dolby);
    }

    /** HAL thread: for a surface without a read pass of its own (the signal card, the menu over the eye cover). */
    public static PictureNow read(PictureHal hal, HdmiGmpf hdmi, ColorGmpf color, ModelMenu menu, Set<Integer> userIds) throws Exception {
        int mode = hal.pictureMode();
        boolean game;
        try {
            game = HdmiSequences.gameHere(hdmi);
        } catch (Exception e) {
            game = false;
        }
        return of(menu, mode, game, userIds, game ? null : dolby(menu, color));
    }

    /**
     * HAL thread: Dolby Vision plays and the picture mode list is its Bright and Dark (stock PictureFactory.handleDolbyVideo:
     * the picture mode shown is the getDolbyVisionPicMode one, the normal modes are closed). One 78 read, false when it fails.
     */
    public static boolean dolbyPlays(ModelMenu menu, ColorGmpf color) {
        try {
            return menu.dolbyModes && color != null && DolbyScreen.shown(color.hdrType());
        } catch (Exception e) {
            return false;
        }
    }

    /** HAL thread: the Dolby Vision mode while it plays (75), null while it does not. */
    public static String dolby(ModelMenu menu, ColorGmpf color) throws Exception {
        if (!dolbyPlays(menu, color)) return null;
        String token = DolbyMode.token(color.dvMode());
        return token != null ? token : PictureNow.OTHER;
    }
}
