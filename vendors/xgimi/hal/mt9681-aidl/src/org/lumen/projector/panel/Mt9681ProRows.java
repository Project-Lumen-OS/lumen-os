// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.PictureHold;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GameHdr;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.PictureResets;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PictureHoldTable;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.picture.ProPictureSequences;
import org.lumen.projector.picture.VendorSideEffects;
import org.lumen.projector.source.HdmiSequences;

import static org.lumen.projector.panel.MenuTokens.*;

/**
 * The family's stock picture rows beyond the first page of the stock tree (ModelMenu rows): colour temperature, colour
 * optimisation, gamma and its manual value, HDR tone mapping, local contrast, noise reduction, the senior colour row
 * of the general page and the two resets, with the stock rules that refuse or hide them in a mode or for a content.
 */
final class Mt9681ProRows extends Mt9681Rows {
    Mt9681ProRows(RowsEnv env) {
        super(env);
        row(FeatureId.PICTURE_COLOR_TEMP, word -> env.menu.colorTemp(word) ? word : null)
                .reads(() -> word(ProPictureSequences.colorTempRead(picture, env.menu)))
                .refuses(word -> ProPictureSequences.colorTempAllowed(picture.pictureMode()) ? null : R_NOT_OFFICE)
                .sets(word -> ProPictureSequences.colorTempSet(picture, word, env.menu));
        reads(this::hideInHdr, FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_LOCAL_CONTRAST);
        toggle(FeatureId.PICTURE_COLOR_OPT)
                .reads(picture::colorOpt)
                .refuses(want -> ProPictureSequences.sdrRowsShown(picture.hdrType()) ? null : R_UNAVAILABLE)
                .sets(want -> ProPictureSequences.colorOptSet(picture, want));
        row(FeatureId.PICTURE_GAMMA, word -> ProPictureSequences.CURVES.number(word) == null ? null : word)
                .readsInto(b -> b.options(FeatureId.PICTURE_GAMMA, ProPictureSequences.gammaOptions(picture.hdrType())))
                .readsInto(this::readGamma)
                .refuses(word -> ProPictureSequences.gammaOptions(picture.hdrType()).contains(word) ? null : R_UNAVAILABLE)
                .sets(word -> ProPictureSequences.gammaSet(picture, word));
        choice(FeatureId.PICTURE_GAMMA_INDEX, ProPictureSequences.GAMMA_VALUES)
                .refuses(index -> ProPictureSequences.manual(picture.gamma()) ? null : R_GAMMA_MANUAL)
                .sets(index -> {
                    picture.gammaSet(index);
                    return picture.gamma();
                });
        toggle(FeatureId.PICTURE_HDR_MAPPING)
                .reads(() -> picture.hdrMapping() == PictureHal.ON)
                .refuses(want -> ProPictureSequences.hdrMappingAllowed(picture.hdrType(), picture.pictureMode()) ? null : R_HDR10)
                .sets(want -> {
                    boolean now = ProPictureSequences.hdrMappingSet(picture, want);
                    if (now == want) pickedInGame(want);
                    PictureHolds.after(aiField());                       // the vendor link tone mapping -> AI contrast
                    return now;
                });
        choice(FeatureId.PICTURE_LOCAL_CONTRAST, ProPictureSequences.LOCAL_CONTRAST)
                .reads(() -> word(ProPictureSequences.LOCAL_CONTRAST.word(picture.localContrast())))
                .refuses(level -> localContrastShown(picture.hdrType()) ? null : R_UNAVAILABLE)
                .sets(level -> {
                    picture.localContrastSet(level);
                    return picture.localContrast();
                })
                .then(() -> PictureHolds.chose(PictureHoldTable.local(picture)));
        choice(FeatureId.PICTURE_NOISE, ProPictureSequences.NOISE)
                .reads(() -> word(ProPictureSequences.NOISE.word(picture.noise())))
                .sets(level -> {
                    picture.noiseSet(level);
                    return picture.noise();
                });
        row(FeatureId.EYE_ELDER_COLOR, word -> word)
                .reads(() -> word(ProPictureSequences.elderRead(picture)))
                .refuses(word -> elderRefusal(picture.pictureMode()))
                .sets(word -> ProPictureSequences.elderSet(picture, word));
        action(FeatureId.PICTURE_RESET, () -> reset(PictureResets.Part.MODE, () -> ProPictureSequences.reset(picture)));
        action(FeatureId.PICTURE_RESET_ALL, () -> reset(PictureResets.Part.ALL, () -> ProPictureSequences.resetAll(picture)));
    }

    /** Colour optimisation and local contrast are rows of an SDR picture. The user's option keeps the second one in HDR10. */
    private void hideInHdr(MenuState.Builder b) throws Exception {
        int hdr = picture.hdrType();
        b.hideIf(FeatureId.PICTURE_COLOR_OPT, !ProPictureSequences.sdrRowsShown(hdr));
        b.hideIf(FeatureId.PICTURE_LOCAL_CONTRAST, !localContrastShown(hdr));
    }

    private static boolean localContrastShown(int hdr) { return ProPictureSequences.sdrRowsShown(hdr) || PictureHolds.hdr10Shown(hdr); }

    /** Only the manual curve has a value of its own. */
    private void readGamma(MenuState.Builder b) throws Exception {
        int level = picture.gamma();
        b.put(FeatureId.PICTURE_GAMMA, word(ProPictureSequences.gammaToken(level)));
        String index = ProPictureSequences.GAMMA_VALUES.word(level);
        b.put(FeatureId.PICTURE_GAMMA_INDEX, index).hideIf(FeatureId.PICTURE_GAMMA_INDEX, index == null);
    }

    private static String elderRefusal(int pictureMode) {
        if (ProPictureSequences.elderAllowed(pictureMode)) return null;
        return ProPictureSequences.colorTempAllowed(pictureMode) ? R_UNAVAILABLE : R_NOT_OFFICE;
    }

    /**
     * Runs the game mode switch keeping the HDR dynamic tone mapping as it was (the vendor drops it on
     * every game mode change): only where the row is there and the content lets it be written (HDR10, not IMAX), the
     * stock 174 / 175 pair, read back. Elsewhere the switch runs alone, and so it does once the user picked an HDR
     * setting in a game (core GameHdr): the game mode then gets that pick back after the vendor's start (core GameKeep)
     * and the picture modes keep their own value, as the vendor stores it per mode.
     */
    void keepHdrMapping(VendorSideEffects.Action gameSwitch) throws Exception {
        if (GameHdr.picked() || !has(FeatureId.PICTURE_HDR_MAPPING)
                || !ProPictureSequences.hdrMappingAllowed(picture.hdrType(), picture.pictureMode())) {
            gameSwitch.run();
            return;
        }
        VendorSideEffects.across(picture::hdrMapping, v -> {
            ProPictureSequences.hdrMappingSet(picture, v == PictureHal.ON);
            PictureHolds.after(aiField());                               // the vendor link tone mapping -> AI contrast
        }, gameSwitch);
    }

    /** The AI contrast of the user's option Same contrast and DBLE everywhere (PictureHolds), null without its row. */
    private PictureHold.Field aiField() { return has(FeatureId.PICTURE_AI_CONTRAST) ? PictureHoldTable.ai(picture) : null; }

    /**
     * In game mode (148 read now) the tone mapping, which is written with HDR10 only, is the game mode's HDR pick
     * (core GameHdr), the value every later game mode start gets back. A failed game state read keeps nothing.
     */
    private void pickedInGame(boolean on) {
        try {
            GameHdr.chose(GameState.running(env.hdmi.gameProp()), GameHdr.HDR10, on ? GameHdr.MAPPING : GameHdr.OFF);
        } catch (Exception e) {
            // no pick: the vendor's value stays as stock
        }
    }

    /**
     * The settings trees of the family (dianapro, dianamax, dianahy, athena35ultramax): one image_mode_setting page, the
     * same bytecode in the X50 v1.2.64, the RS30 v1.1.42 and the Titan v1.2.99 newsettings. The vendor runs its own Game
     * picture in game mode.
     */
    static final PictureSettingsRule.Layout PICTURE_PAGES = PictureSettingsRule.ONE_PAGE.withGamePicture();

    /**
     * The stock rule of the picture settings page (shared PictureSettingsRule) before a write of one of its rows, read
     * in the stock order: refused while the game mode is on (148 state 0), else in the AI or performance picture mode
     * unless Dolby Vision plays (34, then 78 only in those modes). Null when {@code f} is not on the page or it opens.
     */
    Result pageRule(FeatureId f) throws Exception {
        String why = PictureSettingsRule.check(PICTURE_PAGES, f, () -> HdmiSequences.gameHere(env.hdmi), picture::pictureMode, picture::hdrType);
        return why == null ? null : refused(why);
    }

    /** The same three reads with every state read (148, then 34, then 78 only in AI or Performance), null when one fails. */
    PictureSettingsRule.Reads readPage() {
        try {
            return PictureSettingsRule.Reads.read(() -> HdmiSequences.gameHere(env.hdmi), picture::pictureMode, picture::hdrType);
        } catch (Exception e) {
            return null;
        }
    }
}
