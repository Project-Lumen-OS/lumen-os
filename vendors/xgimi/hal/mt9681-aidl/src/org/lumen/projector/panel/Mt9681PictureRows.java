// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PictureHoldTable;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.picture.PictureSequences;
import org.lumen.projector.picture.VendorSideEffects;

import java.util.Locale;

import static org.lumen.projector.panel.MenuTokens.*;

/**
 * The four sliders of the picture and the rows of the stock image page under them: motion compensation, colour gamut, AI contrast, super resolution and the rainbow
 * reduction with its mode; then Lumen's option Same contrast and DBLE everywhere.
 */
final class Mt9681PictureRows extends Mt9681Rows {
    Mt9681PictureRows(RowsEnv env) {
        super(env);
        for (PictureHal.Item item : PictureHal.Item.values()) {
            number(FeatureId.pq(item.name().toLowerCase(Locale.ROOT)), PictureHal::isPicture)
                    .reads(() -> {
                        int v = picture.pictureGet(item);
                        return PictureHal.isPicture(v) ? v : null;
                    })
                    .sets(v -> {
                        picture.pictureSet(item, v);
                        return picture.pictureGet(item);
                    });
        }
        choice(FeatureId.PICTURE_MEMC, PictureSequences.MEMC)
                .reads(() -> word(PictureSequences.MEMC.word(PictureSequences.memcRead(picture))))
                .refuses(level -> level == PictureSequences.MEMC_ORIGINAL ? originalRefusal() : null)
                .writes(level -> level == PictureSequences.MEMC_ORIGINAL ? original() : check(PictureSequences.memcSet(picture, level) == level));
        row(FeatureId.PICTURE_GAMUT, word -> env.menu.gamut(word) ? PictureSequences.GAMUT.number(word) : null)
                .reads(() -> {
                    String gamut = PictureSequences.GAMUT.word(PictureSequences.gamutRead(picture, host.hdmiPort()));
                    return env.menu.gamut(gamut) ? gamut : "";
                })
                .refuses(gamut -> !PictureSequences.gamutAllowed(picture.pictureMode()) ? R_NOT_OFFICE
                        : env.boost && PictureSequences.gamutBoostRefused(picture.lensDispMode()) ? R_NOT_BOOST : null)
                .sets(gamut -> PictureSequences.gamutSet(picture, gamut, host.hdmiPort()));
        toggle(FeatureId.PICTURE_AI_CONTRAST)
                .readsInto(b -> b.hideIf(FeatureId.PICTURE_AI_CONTRAST, !aiContrastShown()))
                .reads(() -> picture.aiContrast() == PictureHal.ON)
                .refuses(want -> aiContrastShown() ? null : R_UNAVAILABLE)
                .sets(want -> PictureSequences.aiContrastSet(picture, want))
                .then(() -> PictureHolds.chose(PictureHoldTable.ai(picture)));
        toggle(FeatureId.PICTURE_SUPER_RES)
                .reads(() -> PictureSequences.superResOn(picture.aisr()))
                .sets(want -> PictureSequences.superResSet(picture, want));
        toggle(FeatureId.PICTURE_ANTI_RBE).readsInto(this::readRainbow).sets(want -> {
            boolean now = PictureHoldTable.antiRbeWrite(picture, want);          // the colour temperature kept
            // the vendor link rainbow_reduction_status -> dynamic_black_sw: the user's option puts the held one back
            PictureHolds.after(PictureHoldTable.black(picture, env.threeD));
            return now;
        });
        choice(FeatureId.PICTURE_ANTI_RBE_MODE, PictureSequences.RAINBOW_MODES)
                .refuses(mode -> picture.antiRbe() != PictureHal.ON ? R_UNAVAILABLE               // stock: hidden while off
                        : mode == PictureHal.RBE_ENHANCED && !enhancedOpen() ? R_NOT_BOOST : null)
                .sets(mode -> PictureSequences.antiRbeModeSet(picture, mode));
        toggle(FeatureId.PICTURE_KEEP_CONTRAST)
                .reads(PictureHolds::on)
                .sends(want -> PictureHolds.hold().option(want, PictureHoldTable.table(picture, env.threeD)));
    }

    /**
     * The original frame is offered by the stock row of the model (ModelMenu.originalFrame), on every firmware: the unit's stock feature real_cinema_mode only picks the
     * sequence (PictureSequences.originalWrite). Its stock mutex refuses it beside Ultra 120 Hz and in 3D.
     */
    private String originalRefusal() {
        if (!env.menu.originalFrame()) return R_UNAVAILABLE;
        if (PictureSequences.highFrameRate(picture)) return R_ORIGINAL_120;
        return PictureSequences.in3d(picture) ? R_ORIGINAL_3D : null;
    }

    /** A refused timing step leaves the original frame on and shows the toast of the stock (PictureSequences.timingImaxNote: the IMAX note or the video note). */
    private Result original() throws Exception {
        boolean timed = PictureSequences.originalWrite(picture);
        if (PictureSequences.memcRead(picture) != PictureSequences.MEMC_ORIGINAL) return check(false);
        return timed ? check(true) : Result.done(env.now.get(), Note.toast(PictureSequences.timingImaxNote(picture) ? R_ORIGINAL_IMAX : R_ORIGINAL_VIDEO));
    }

    /**
     * The AI contrast row while HDR content plays: the stock of the TITANs keeps it there from v1.3.38 on (FirmwareRows.aiContrastInHdr), every other stock hides it
     * (PictureSequences.aiContrastShown). With the option Same contrast and DBLE everywhere on it stays for HDR10, where the option holds the user's value.
     */
    private boolean aiContrastShown() {
        int hdr;
        try {
            hdr = picture.hdrType();
        } catch (Exception e) {
            hdr = -1;
        }
        return env.aiContrastInHdr || PictureSequences.aiContrastShown(hdr) || PictureHolds.hdr10Shown(hdr);
    }

    /** The mode of it (stock PictureViewModel.refreshAntiRbeModeVisible) is shown and read only while it is on, and enhanced is grey unless it is open. */
    private void readRainbow(MenuState.Builder b) throws Exception {
        boolean on = picture.antiRbe() == PictureHal.ON;
        b.on(FeatureId.PICTURE_ANTI_RBE, on);
        if (!has(FeatureId.PICTURE_ANTI_RBE_MODE)) return;
        b.hideIf(FeatureId.PICTURE_ANTI_RBE_MODE, !on);
        if (!on) return;
        b.put(FeatureId.PICTURE_ANTI_RBE_MODE, word(PictureSequences.RAINBOW_MODES.word(picture.antiRbeMode())));
        b.greyIf(FeatureId.PICTURE_ANTI_RBE_MODE, PictureSequences.RAINBOW_MODES.word(PictureHal.RBE_ENHANCED), !enhancedOpen());
    }

    private boolean enhancedOpen() throws Exception { return env.boost && PictureSequences.antiRbeEnhancedOpen(picture.lensDispMode()); }

    /**
     * The sharpness sent again after a picture mode or style filter change (some modes come up with heavy
     * sharpening while the row still reads the stored value): the stored value, read back.
     */
    void resendSharpness() throws Exception {
        VendorSideEffects.resend(() -> picture.pictureGet(PictureHal.Item.SHARPNESS), v -> picture.pictureSet(PictureHal.Item.SHARPNESS, v),
                PictureHal.PICTURE_MIN, PictureHal.PICTURE_MAX);
    }
}
