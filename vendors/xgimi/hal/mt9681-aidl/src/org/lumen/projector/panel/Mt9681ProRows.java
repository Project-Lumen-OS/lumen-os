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
import org.lumen.projector.picture.ProPictureHal;
import org.lumen.projector.picture.ProPictureSequences;
import org.lumen.projector.picture.VendorSideEffects;
import org.lumen.projector.source.HdmiSequences;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.*;

/**
 * The family's stock picture rows beyond the first page of the stock tree (ModelMenu rows): colour temperature, colour
 * optimisation, gamma and its manual value, HDR tone mapping, local contrast, noise reduction, the senior colour row
 * of the general page and the two resets, with the stock rules that refuse or hide them in a mode or for a content.
 */
final class Mt9681ProRows extends Mt9681Rows {
    Mt9681ProRows(RowsEnv env) { super(env); }

    /** Is {@code f} one of this model's rows, with a client to send it? */
    boolean has(FeatureId f) { return features.contains(f) && env.menu.has(f); }

    /** The rows in the stock order of the professional page, then the senior colour row. */
    public void readRows(MenuState.Builder b) {
        ProPictureHal p = env.pro;
        if (has(FeatureId.PICTURE_COLOR_TEMP)) {
            read(b, x -> x.put(FeatureId.PICTURE_COLOR_TEMP, word(ProPictureSequences.colorTempRead(p, env.menu))));
        }
        if (has(FeatureId.PICTURE_COLOR_OPT) || has(FeatureId.PICTURE_LOCAL_CONTRAST)) {
            read(b, x -> {
                int t = p.hdrType();
                if (!ProPictureSequences.sdrRowsShown(t)) {
                    x.hide(FeatureId.PICTURE_COLOR_OPT);
                    if (!PictureHolds.hdr10Shown(t)) x.hide(FeatureId.PICTURE_LOCAL_CONTRAST);   // the user's option
                }
            });
        }
        if (has(FeatureId.PICTURE_COLOR_OPT)) read(b, x -> x.on(FeatureId.PICTURE_COLOR_OPT, p.colorOpt()));
        if (has(FeatureId.PICTURE_GAMMA)) {
            read(b, x -> x.options(FeatureId.PICTURE_GAMMA, ProPictureSequences.gammaOptions(p.hdrType())));
            read(b, x -> {
                int level = p.gamma();
                x.put(FeatureId.PICTURE_GAMMA, word(ProPictureSequences.gammaToken(level)));
                if (!has(FeatureId.PICTURE_GAMMA_INDEX)) return;
                String index = ProPictureSequences.gammaIndexToken(level);
                x.put(FeatureId.PICTURE_GAMMA_INDEX, index).hideIf(FeatureId.PICTURE_GAMMA_INDEX, index == null);   // only the manual curve has one
            });
        }
        if (has(FeatureId.PICTURE_HDR_MAPPING)) read(b, x -> x.on(FeatureId.PICTURE_HDR_MAPPING, p.hdrMapping() == ProPictureHal.ON));
        if (has(FeatureId.PICTURE_LOCAL_CONTRAST)) {
            read(b, x -> x.put(FeatureId.PICTURE_LOCAL_CONTRAST, word(ProPictureSequences.at(ProPictureSequences.LOCAL_CONTRAST_TOKENS, p.localContrast()))));
        }
        if (has(FeatureId.PICTURE_NOISE)) read(b, x -> x.put(FeatureId.PICTURE_NOISE, word(ProPictureSequences.at(ProPictureSequences.NOISE_TOKENS, p.noise()))));
        if (has(FeatureId.EYE_ELDER_COLOR)) read(b, x -> x.put(FeatureId.EYE_ELDER_COLOR, word(ProPictureSequences.elderRead(p))));
    }

    /**
     * Runs the game mode switch keeping the HDR dynamic tone mapping as it was (the vendor drops it on
     * every game mode change): only where the row is there and the content lets it be written (HDR10, not IMAX), the
     * stock 174 / 175 pair, read back. Elsewhere the switch runs alone, and so it does once the user picked an HDR
     * setting in a game (core GameHdr): the game mode then gets that pick back after the vendor's start (core GameKeep)
     * and the picture modes keep their own value, as the vendor stores it per mode.
     */
    void keepHdrMapping(VendorSideEffects.Action gameSwitch) throws Exception {
        ProPictureHal p = env.pro;
        if (GameHdr.picked() || !has(FeatureId.PICTURE_HDR_MAPPING)
                || !ProPictureSequences.hdrMappingAllowed(p.hdrType(), page.pictureMode())) {
            gameSwitch.run();
            return;
        }
        VendorSideEffects.across(p::hdrMapping, v -> {
            ProPictureSequences.hdrMappingSet(p, v == ProPictureHal.ON);
            PictureHolds.after(aiField());                               // the vendor link tone mapping -> AI contrast
        }, gameSwitch);
    }

    /** The AI contrast of the user's option Same contrast and DBLE everywhere (PictureHolds), null without its row. */
    private PictureHold.Field aiField() {
        PictureHal ai = env.picture;
        return ai == null || !features.contains(FeatureId.PICTURE_AI_CONTRAST) ? null
                : PictureHoldTable.ai(ai, env.pro);
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        switch (feature) {
            case PICTURE_COLOR_TEMP: case PICTURE_COLOR_OPT: case PICTURE_GAMMA: case PICTURE_GAMMA_INDEX:
            case PICTURE_HDR_MAPPING: case PICTURE_LOCAL_CONTRAST: case PICTURE_NOISE: case EYE_ELDER_COLOR:
                return has(feature) ? write(feature, value) : Result.refused(R_UNAVAILABLE, readNow());
            default:
                return null;
        }
    }

    private Result write(FeatureId feature, String value) throws Exception {
        ProPictureHal p = env.pro;
        switch (feature) {
            case PICTURE_COLOR_TEMP: {
                if (!env.menu.colorTemp(value)) throw new IllegalArgumentException("colour temperature " + value);
                int mode = page.pictureMode();
                if (!ProPictureSequences.colorTempAllowed(mode)) return Result.refused(R_NOT_OFFICE, readNow());
                return check(value.equals(ProPictureSequences.colorTempSet(p, value, env.menu)));
            }
            case PICTURE_COLOR_OPT: {
                boolean want = onOff(value);
                if (!ProPictureSequences.sdrRowsShown(p.hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                return check(ProPictureSequences.colorOptSet(p, want) == want);
            }
            case PICTURE_GAMMA: {
                String back = ProPictureSequences.gammaSet(p, value);
                if (back == null) return Result.refused(R_UNAVAILABLE, readNow());
                return check(value.equals(back));
            }
            case PICTURE_GAMMA_INDEX: {
                String back = ProPictureSequences.gammaIndexSet(p, value);
                if (back == null) return Result.refused(R_GAMMA_MANUAL, readNow());
                return check(value.equals(back));
            }
            case PICTURE_HDR_MAPPING: {
                boolean want = onOff(value);
                int type = p.hdrType();
                if (!ProPictureSequences.hdrMappingAllowed(type, page.pictureMode())) return Result.refused(R_HDR10, readNow());
                boolean done = ProPictureSequences.hdrMappingSet(p, want) == want;
                if (done) pickedInGame(type, want);
                PictureHolds.after(aiField());                           // the vendor link tone mapping -> AI contrast
                return check(done);
            }
            case PICTURE_LOCAL_CONTRAST: {
                int t = p.hdrType();
                if (!ProPictureSequences.sdrRowsShown(t) && !PictureHolds.hdr10Shown(t)) return Result.refused(R_UNAVAILABLE, readNow());
                boolean done = value.equals(ProPictureSequences.localContrastSet(p, value));
                if (done) PictureHolds.chose(PictureHoldTable.local(p));      // the held value of the user's option
                return check(done);
            }
            case PICTURE_NOISE:
                return check(value.equals(ProPictureSequences.noiseSet(p, value)));
            default: {                                                    // EYE_ELDER_COLOR
                int mode = page.pictureMode();
                if (!ProPictureSequences.elderAllowed(mode)) {
                    return Result.refused(ProPictureSequences.colorTempAllowed(mode) ? R_UNAVAILABLE : R_NOT_OFFICE, readNow());
                }
                return check(value.equals(ProPictureSequences.elderSet(p, value)));
            }
        }
    }

    /**
     * The tone mapping row written and read back: in game mode (148 read now) with HDR10 it is the game mode's HDR pick
     * (core GameHdr), the value every later game mode start gets back. A failed game state read keeps nothing.
     */
    private void pickedInGame(int hdrType, boolean on) {
        try {
            GameHdr.chose(GameState.running(hdmi.gameProp()), hdrType, on ? GameHdr.MAPPING : GameHdr.OFF);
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
        String why = PictureSettingsRule.check(PICTURE_PAGES, f, () -> HdmiSequences.gameHere(hdmi),
                page::pictureMode, env.pro::hdrType);
        return why == null ? null : Result.refused(why, readNow());
    }

    /** The same three reads with every state read (148, then 34, then 78 only in AI or Performance), null when one fails. */
    PictureSettingsRule.Reads readPage() {
        try {
            return PictureSettingsRule.Reads.read(() -> HdmiSequences.gameHere(hdmi), page::pictureMode,
                    env.pro::hdrType);
        } catch (Exception e) {
            return null;
        }
    }

    /** The resets (picture.reset this mode, picture.reset_all after the stock question), or null for another action. */
    @Override public Result run(FeatureId action) throws Exception {
        if (FeatureId.PICTURE_RESET != action && FeatureId.PICTURE_RESET_ALL != action) return null;
        if (!has(action)) return Result.refused(R_UNAVAILABLE, readNow());
        return FeatureId.PICTURE_RESET == action ? reset(PictureResets.Part.MODE, () -> ProPictureSequences.reset(env.pro))
                : reset(PictureResets.Part.ALL, () -> ProPictureSequences.resetAll(env.pro));
    }
}
