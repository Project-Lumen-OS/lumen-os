// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.GamePictureOption;
import org.lumen.menu.IrisRule;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ThreeDMode;

import java.util.List;
import java.util.Locale;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.x50.projector.X50MenuTokens.*;

/**
 * Light level, iris, picture mode, dynamic contrast and black, picture.pq, the family rows over {@link PictureHal}
 * (motion compensation, colour gamut, AI contrast, super resolution, rainbow reduction) and 3D. Light, iris and dynamic
 * black only where this model's stock has them ({@link StockLight}), the Boost step and the dynamic black level tuning
 * where it has those too (refused in 3D and, switching on, during an IMAX video), the dynamic black refused in the
 * modes the vendor refuses it, the gamut in the office mode and under Boost, AI contrast gone while HDR plays (stock
 * rules, PictureSequences), the light level refused while the iris holds it ({@link IrisRule}, stock
 * DisplayMutexManager.setDlpLumenLevel) unless the user's option frees it at f/5.5 and f/7 ({@link IrisLight}), the
 * iris refused in the picture modes stock refuses it
 * ({@link Sequences#irisRefusal}). 3D in the modes of this model's stock tree, behind the stock refusal list, Off always
 * ({@link X50ThreeD}). While Dolby Vision plays the picture mode is its Bright or Dark (ColorHal 74 / 75) and the
 * normal modes are refused, as stock closes them.
 */
final class X50PictureRows extends X50Rows {
    private final X50ThreeD watch;

    X50PictureRows(X50RowsEnv env) {
        super(env);
        watch = new X50ThreeD(env.threeD, env.halThread, host, this::look3d);
    }

    boolean lamp() { return stock(FeatureId.LAMP); }

    boolean dynamicBlack() { return stock(FeatureId.PICTURE_DYNAMIC_BLACK); }

    boolean iris() { return stock(FeatureId.PICTURE_IRIS); }

    /** Why the picture mode of the last read keeps the iris row closed (Sequences.irisLock), null when open or unread. */
    private volatile String irisLock;

    /** The closed iris row of the last state read (HAL thread writes, main thread reads), or null. */
    String irisLock() { return irisLock; }

    /** The Boost step of the light slider (stock support_brightness_boost 2). */
    boolean boostRow() { return lamp() && stock(FeatureId.BOOST); }

    /**
     * The dynamic black level tuning right under the dynamic black (stock image_mode_vibrant_correct): this model's stock
     * dynamic black, whose switch is this page's row or, on a firmware with the dynamic black page, that page's
     * (X50FirmwareRows.offered: stock keeps the tuning on this page and its own switch on the page only).
     */
    boolean blackTuning() { return stockBlack() && stock(FeatureId.PICTURE_BLACK_TUNING); }

    private boolean stockBlack() { return env.light != null && env.light.has(FeatureId.PICTURE_DYNAMIC_BLACK); }

    /**
     * The option "Allow lowering brightness at F5.5 and F7" (IrisLight): with the light level and the iris of this
     * model's stock, where X50Features offers it (an iris with f/5.5 and f/7 and a laser table read at both).
     */
    boolean irisLight() { return features.contains(FeatureId.PICTURE_IRIS_LIGHT) && lamp() && iris(); }

    /** A light row of the profile that this model's stock has too (StockLight). */
    private boolean stock(FeatureId row) { return features.contains(row) && env.light != null && env.light.has(row); }

    private boolean boost() { return env.light != null && env.light.boost; }

    /** 3D: in this model's features (its stock tree has it, X50Features.featuresOf). */
    boolean threeD() { return features.contains(FeatureId.PICTURE_3D) && env.threeD != null; }

    private List<String> options3d() { return X50ThreeD.options(env.bootModel); }

    /**
     * 3D, the last Picture row: the mode read back (24 / 25), none outside this model's options; starts the watch. Then
     * the options Turn off DBLE in 3D, Turn off original frame rate in 3D and Turn off rainbow reduction in 3D under it
     * and their look at this 3D (a 3D pick reads back here too).
     */
    void readThreeD(MenuState.Builder b) {
        if (!threeD()) return;
        ThreeDMode m = X50ThreeD.read(env.threeD);
        if (m != null && options3d().contains(m.token)) b.put(FeatureId.PICTURE_3D, m.token);
        watch.watchIfOn(m);
        if (dbleOff3dRow()) b.on(FeatureId.PICTURE_DBLE_OFF_3D, PictureHolds.threeD().on());
        if (frameOff3dRow()) b.on(FeatureId.PICTURE_NATIVE_FPS_OFF_3D, PictureHolds.frame3d().on());
        if (rbeOff3dRow()) b.on(FeatureId.PICTURE_ANTI_RBE_OFF_3D, PictureHolds.rbe3d().on());
        look3d(m);
    }

    /**
     * The motion compensation row offers the original frame: the model's stock row has it (ModelMenu.originalFrame), on
     * every firmware; the unit's stock feature real_cinema_mode only picks the sequence (PictureSequences.originalWrite).
     */
    private boolean originalFrame() { return env.menu.originalFrame(); }

    /** The option Turn off Original frame rate in 3D: this model's row (X50Features.featuresOf), the motion row's calls. */
    private boolean frameOff3dRow() { return features.contains(FeatureId.PICTURE_NATIVE_FPS_OFF_3D) && env.picture != null; }

    /**
     * The option Full frame to black (beta): this model's row (a stock frame capture service, mt9681.menu.json) while
     * its Lumen Store module is installed (X50BlackFrame.served).
     */
    private boolean blackFrameRow() { return features.contains(FeatureId.PICTURE_BLACK_FRAME) && X50BlackFrame.served(); }

    /**
     * The option Dynamic laser (beta): this model's row (the frame capture and the runtime light, mt9681.menu.json) while
     * its Lumen Store module is installed (X50DynamicLight.served).
     */
    private boolean dynamicLightRow() { return features.contains(FeatureId.PICTURE_DYNAMIC_LIGHT) && X50DynamicLight.served(); }

    /** The option Turn off DBLE in 3D: this model's row (the 3D row and a dynamic black switch, X50Features.featuresOf). */
    private boolean dbleOff3dRow() { return features.contains(FeatureId.PICTURE_DBLE_OFF_3D) && env.pro != null; }

    /** The option Turn off rainbow reduction in 3D: this model's row (the 3D row and the rainbow reduction row, PictureHolds). */
    private boolean rbeOff3dRow() { return features.contains(FeatureId.PICTURE_ANTI_RBE_OFF_3D) && env.picture != null; }

    /**
     * HAL thread: the 3D read now for Turn off DBLE in 3D (PictureHoldTable.look: DBLE off when glasses 3D starts,
     * given back when it ends), then Turn off rainbow reduction in 3D (PictureHoldTable.lookRbe: the same, after DBLE)
     * and Turn off Original frame rate in 3D (PictureHoldTable.lookFrame: the original frame back when 3D is off); an
     * open menu reads again after a write.
     */
    private void look3d(ThreeDMode m) {
        if (env.threeD == null) return;
        int r = env.pro == null ? org.lumen.aipq.PictureHold.SKIPPED : PictureHoldTable.look(m, hal, env.pro, env.threeD);
        int a = PictureHoldTable.lookRbe(m, hal, env.picture, env.pro, env.threeD);
        int f = PictureHoldTable.lookFrame(m, env.picture);
        if (r == org.lumen.aipq.PictureHold.WRITTEN || a == org.lumen.aipq.PictureHold.WRITTEN
                || f == org.lumen.aipq.PictureHold.WRITTEN) host.menuChanged();
    }

    /**
     * Light level and Boost (one 152 read: the Boost is on or off only when it answered), iris, picture mode, dynamic
     * contrast, dynamic black and its level tuning (gone while the dynamic black type reads 0, stock PictureFactory
     * bindPicture vibrant_correct), in the stock read order.
     */
    void readLightAndModes(MenuState.Builder b) {
        if (lamp()) {
            read(b, x -> {
                int v = Sequences.lightRead(hal, boost());
                if (boostRow()) x.on(FeatureId.BOOST, v == Hal.LIGHT_BOOST);
                if (v >= Hal.LIGHT_MIN && v <= Hal.LIGHT_MAX) x.number(FeatureId.LAMP, v);
            });
        }
        if (iris()) read(b, x -> {
            int v = hal.irisLevel();
            x.put(FeatureId.PICTURE_IRIS, irisToken(v));
            // the option on at f/5.5 or f/7: the user's narrow level (the stored level read above is not what the light
            // does) and the top level there, never above the stock light (IrisLight.top)
            if (irisLight() && IrisLight.on() && IrisLight.free(hal, v)) {
                x.number(FeatureId.LAMP, IrisLight.shown(v));
                x.top(FeatureId.LAMP, IrisLight.top(v));
            }
        });
        if (irisLight()) b.on(FeatureId.PICTURE_IRIS_LIGHT, IrisLight.on());
        irisLock = null;
        read(b, x -> {
            int mode = hal.pictureMode();
            if (iris()) irisLock = Sequences.irisLock(mode, env.light);
            x.put(FeatureId.PICTURE_MODE, dolbyPlays() ? ColorSequences.dvPictureToken(env.color.dvMode()) : env.menu.pictureToken(mode));
        });
        read(b, x -> x.on(FeatureId.PICTURE_DYNAMIC_CONTRAST, hal.dynamicContrast()));
        if (dynamicBlack() || blackTuning()) {
            read(b, x -> {
                int type = hal.dynamicBlack();
                if (dynamicBlack()) x.on(FeatureId.PICTURE_DYNAMIC_BLACK, Sequences.dynamicBlackOn(type));
                if (blackTuning()) {
                    if (type == 0) x.hide(FeatureId.PICTURE_BLACK_TUNING);
                    else x.number(FeatureId.PICTURE_BLACK_TUNING, Sequences.blackTuningRead(hal));
                }
            });
        }
    }

    /**
     * Stock BrightnessCell.startBoostMode / exitBoostMode refusals, in its order: 3D on (PictureManager.get3dMode() != 1,
     * three_d_not_image_mode), then, switching on only, an IMAX video (isImaxVideoPlaying, imax_enhanced_dont_support).
     * A failed read skips its rule, as the 3D refusal list does.
     */
    private String boostRefusal(boolean on) {
        ThreeDMode m = env.threeD == null ? null : X50ThreeD.read(env.threeD);
        if (m != null && m.on()) return R_BOOST_3D;
        if (!on) return null;
        try {
            return hal.imaxVideoPlaying() ? R_BOOST_IMAX : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** This model's picture mode list has the Dolby Vision modes (ModelMenu.dolbyModes), with a client to send them. */
    private boolean dolbyModes() { return env.menu.dolbyModes && env.color != null; }

    /**
     * Dolby Vision plays and the picture mode list is its Bright and Dark (stock PictureFactory.handleDolbyVideo: the
     * picture mode shown is the getDolbyVisionPicMode one, the normal modes are closed). One 78 read, false when it fails.
     */
    private boolean dolbyPlays() {
        try {
            return dolbyModes() && ColorSequences.dvShown(env.color.hdrType());
        } catch (Exception e) {
            return false;
        }
    }

    /** Stock image_mode_picture_dolby_bright / _soft: setDolbyVisionPicMode(other), the 75 read back. */
    private Result dolbyModeSet(int mode) throws Exception {
        if (!dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());
        return check(ColorSequences.dvModeSet(env.color, mode) == mode);
    }

    /** Is {@code f} one of this model's rows, with a client to send it? */
    boolean extra(FeatureId f) { return features.contains(f) && env.menu.has(f) && env.picture != null; }

    /** The content kind (GmTvManager 78) for the HDR rules, -1 when there is no client or the read failed. */
    private int hdrType() {
        try {
            return env.pro == null ? -1 : env.pro.hdrType();
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Can the gamut rule read Boost (152)? Only on a model whose stock reads it before the light level (StockLight.boost:
     * the X50 Ultra, Ultra Max and the TITANs); the RS30 has no Boost and never reads 152.
     */
    private boolean boostRead() { return boost(); }

    /** The gamut token of a stock value, null when the value is not one of this model's gamuts. */
    private String gamutToken(int value) {
        String t = PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, value);
        return t != null && env.menu.gamut(t) ? t : null;
    }

    /** The family rows in the stock image page order (MEMC, gamut, AI contrast, super resolution; then rainbow reduction). */
    void readExtras(MenuState.Builder b) {
        PictureHal p = env.picture;
        if (extra(FeatureId.PICTURE_MEMC)) {
            read(b, x -> x.put(FeatureId.PICTURE_MEMC, PictureSequences.memcToken(PictureSequences.memcRead(p))));
        }
        if (extra(FeatureId.PICTURE_GAMUT)) {
            read(b, x -> x.put(FeatureId.PICTURE_GAMUT, gamutToken(PictureSequences.gamutRead(p, host.hdmiPort()))));
        }
        if (extra(FeatureId.PICTURE_AI_CONTRAST)) {
            read(b, x -> x.hideIf(FeatureId.PICTURE_AI_CONTRAST, !aiContrastShown(hdrType())));
            read(b, x -> x.on(FeatureId.PICTURE_AI_CONTRAST, p.aiContrast() == PictureHal.ON));
        }
        if (extra(FeatureId.PICTURE_SUPER_RES)) read(b, x -> x.on(FeatureId.PICTURE_SUPER_RES, PictureSequences.superResOn(p.aisr())));
        if (extra(FeatureId.PICTURE_ANTI_RBE)) read(b, x -> {
            boolean on = p.antiRbe() == PictureHal.ON;
            x.on(FeatureId.PICTURE_ANTI_RBE, on);
            if (extra(FeatureId.PICTURE_ANTI_RBE_MODE)) readRbeMode(x, on);
        });
        if (keepRow()) b.on(FeatureId.PICTURE_KEEP_CONTRAST, PictureHolds.on());
        if (blackFrameRow()) b.on(FeatureId.PICTURE_BLACK_FRAME, X50BlackFrame.on());
        if (dynamicLightRow()) b.put(FeatureId.PICTURE_DYNAMIC_LIGHT, X50DynamicLight.token());
    }

    /**
     * The AI contrast row while HDR content plays: stock hides it (PictureSequences.aiContrastShown); with the user's
     * option Same contrast and DBLE everywhere on it stays for HDR10, where the option holds the user's value (PictureHolds).
     */
    private boolean aiContrastShown(int hdrType) {
        return PictureSequences.aiContrastShown(hdrType) || PictureHolds.hdr10Shown(hdrType);
    }

    /** The option Same contrast and DBLE everywhere: this model's row, with the content kind read to gate it. */
    private boolean keepRow() {
        return features.contains(FeatureId.PICTURE_KEEP_CONTRAST) && env.pro != null;
    }

    /**
     * The rainbow reduction mode (stock PictureViewModel.refreshAntiRbeModeVisible): shown only while rainbow reduction
     * is on ({@code on}: the 203 read of the switch row), then the mode read (204); enhanced greyed unless
     * PictureSequences.antiRbeEnhancedOpen (152 read only on a model with the Boost step).
     */
    private void readRbeMode(MenuState.Builder x, boolean on) throws Exception {
        x.hideIf(FeatureId.PICTURE_ANTI_RBE_MODE, !on);
        if (!on) return;
        x.put(FeatureId.PICTURE_ANTI_RBE_MODE, PictureSequences.token(PictureSequences.RBE_TOKENS, PictureSequences.RBE_VALUES,
                env.picture.antiRbeMode()));
        x.greyIf(FeatureId.PICTURE_ANTI_RBE_MODE, "enhanced", !enhancedOpen());
    }

    /** PictureSequences.antiRbeEnhancedOpen on this model now (HAL thread). */
    private boolean enhancedOpen() throws Exception {
        return PictureSequences.antiRbeEnhancedOpen(boostRead(), boostRead() ? hal.lensDispMode() : Hal.LENS_DISP_NORMAL);
    }

    /**
     * The original frame once its stock mutex passed (PictureSequences.originalWrite: 160(0, 1), then the stock timing
     * step where this unit needs it), read back. A refused timing step leaves the original frame on and shows the stock
     * toast (PictureSequences.timingImaxNote: the IMAX note or the video note).
     */
    private Result original(PictureHal p) throws Exception {
        boolean timed = PictureSequences.originalWrite(p);
        if (PictureSequences.memcRead(p) != PictureSequences.MEMC_ORIGINAL) return Result.failed(readNow());
        if (timed) return Result.done(readNow());
        return Result.done(readNow(), Note.toast(PictureSequences.timingImaxNote(p) ? R_ORIGINAL_IMAX : R_ORIGINAL_VIDEO));
    }

    /** Writes one of the model's own rows, or null when {@code feature} is none of them. */
    private Result setExtra(FeatureId feature, String value) throws Exception {
        PictureHal p = env.picture;
        switch (feature) {
            case PICTURE_MEMC: {
                if (!extra(feature)) return Result.refused(R_UNAVAILABLE, readNow());
                int level = PictureSequences.memcLevel(value);
                if (level < 0) throw new IllegalArgumentException("memc " + value);
                if (level != PictureSequences.MEMC_ORIGINAL) return check(PictureSequences.memcSet(p, level) == level);
                if (!originalFrame()) return Result.refused(R_UNAVAILABLE, readNow());   // not offered on this unit
                if (PictureSequences.highFrameRate(p)) return Result.refused(R_ORIGINAL_120, readNow());
                if (PictureSequences.in3d(p)) return Result.refused(R_ORIGINAL_3D, readNow());
                return original(p);
            }
            case PICTURE_GAMUT: {
                if (!extra(feature)) return Result.refused(R_UNAVAILABLE, readNow());
                int v = PictureSequences.value(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, value);
                if (v < 0 || !env.menu.gamut(value)) throw new IllegalArgumentException("gamut " + value);
                if (!PictureSequences.gamutAllowed(p.pictureMode())) return Result.refused(R_NOT_OFFICE, readNow());
                if (boostRead() && PictureSequences.gamutBoostRefused(hal.lensDispMode())) return Result.refused(R_NOT_BOOST, readNow());
                return check(PictureSequences.gamutSet(p, v, host.hdmiPort()) == v);
            }
            case PICTURE_AI_CONTRAST: {
                if (!extra(feature)) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                if (!aiContrastShown(hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                boolean done = PictureSequences.aiContrastSet(p, want) == want;
                if (done && env.pro != null) PictureHolds.chose(PictureHoldTable.ai(p, env.pro));   // the held value
                return check(done);
            }
            case PICTURE_SUPER_RES: {
                if (!extra(feature)) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                return check(PictureSequences.superResSet(p, want) == want);
            }
            case PICTURE_ANTI_RBE: {
                if (!extra(feature)) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                boolean on = PictureHoldTable.antiRbeWrite(hal, p, env.pro, want);   // the colour temperature kept
                // the vendor link rainbow_reduction_status -> dynamic_black_sw: the user's option puts the held one back
                PictureHolds.after(PictureHoldTable.black(hal, env.pro, env.threeD));
                return check(on == want);
            }
            case PICTURE_BLACK_FRAME: {                                    // Lumen option, off = stock (BlackFrame)
                if (!blackFrameRow()) return Result.refused(R_UNAVAILABLE, readNow());
                return check(X50BlackFrame.option(onOff(value)));
            }
            case PICTURE_DYNAMIC_LIGHT: {                                  // Lumen option, off = stock (DynamicLight)
                if (!dynamicLightRow()) return Result.refused(R_UNAVAILABLE, readNow());
                int v = X50DynamicLight.choice(value);
                if (v < 0) throw new IllegalArgumentException("dynamic laser " + value);
                return check(X50DynamicLight.option(v));
            }
            case PICTURE_KEEP_CONTRAST: {
                if (!keepRow()) return Result.refused(R_UNAVAILABLE, readNow());
                return check(PictureHolds.hold().option(onOff(value), PictureHoldTable.table(hal, p, env.pro, env.threeD)));
            }
            case PICTURE_DBLE_OFF_3D: {
                if (!dbleOff3dRow() || !threeD()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                boolean done = PictureHolds.threeD().option(want);
                if (done && want) look3d(X50ThreeD.read(env.threeD));     // 3D on already: DBLE off now
                return check(done);
            }
            case PICTURE_ANTI_RBE_OFF_3D: {                               // Lumen option, off = stock (ThreeDBlack.antiRbe)
                if (!rbeOff3dRow() || !threeD()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                boolean done = PictureHolds.rbe3d().option(want);
                if (done && want) look3d(X50ThreeD.read(env.threeD));     // 3D on already: the rainbow reduction off now
                return check(done);
            }
            case PICTURE_NATIVE_FPS_OFF_3D: {                             // Lumen option, off = stock (ThreeDOriginalFrame)
                if (!frameOff3dRow() || !threeD()) return Result.refused(R_UNAVAILABLE, readNow());
                return check(PictureHolds.frame3d().option(onOff(value)));
            }
            case PICTURE_ANTI_RBE_MODE: {
                if (!extra(feature)) return Result.refused(R_UNAVAILABLE, readNow());
                int mode = PictureSequences.value(PictureSequences.RBE_TOKENS, PictureSequences.RBE_VALUES, value);
                if (mode < 0) throw new IllegalArgumentException("rainbow reduction mode " + value);
                if (p.antiRbe() != PictureHal.ON) return Result.refused(R_UNAVAILABLE, readNow());   // stock: hidden while off
                if (mode == PictureHal.RBE_ENHANCED && !enhancedOpen()) return Result.refused(R_NOT_BOOST, readNow());
                return check(PictureSequences.antiRbeModeSet(p, mode) == mode);
            }
            default:
                return null;
        }
    }

    /**
     * The sharpness sent again after a picture mode or style filter change (TITAN testers: some modes come up with heavy
     * sharpening while the row still reads the stored value): the stored value, read back. False when not sent.
     */
    boolean resendSharpness() throws Exception {
        if (!features.contains(FeatureId.PICTURE_PQ)) return false;
        return Keep.resend(() -> hal.pictureGet(PictureItem.SHARPNESS), x -> hal.pictureSet(PictureItem.SHARPNESS, x),
                Hal.PICTURE_MIN, Hal.PICTURE_MAX);
    }

    void readPq(MenuState.Builder b) {
        for (PictureItem p : PictureItem.values()) {
            read(b, x -> {
                int v = hal.pictureGet(p);
                if (v >= Hal.PICTURE_MIN && v <= Hal.PICTURE_MAX) x.number(FeatureId.pq(p.name().toLowerCase(Locale.ROOT)), v);
            });
        }
    }

    @Override Result set(FeatureId feature, String value) throws Exception {
        PictureItem item = pqItem(feature);
        if (item != null) {
            if (!features.contains(FeatureId.PICTURE_PQ)) return Result.refused(R_UNAVAILABLE, readNow());
            int v = Integer.parseInt(value.trim());
            if (v < Hal.PICTURE_MIN || v > Hal.PICTURE_MAX) throw new IllegalArgumentException(feature + " " + v);
            hal.pictureSet(item, v);
            return check(hal.pictureGet(item) == v);
        }
        switch (feature) {
            case LAMP: {
                if (!lamp()) return Result.refused(R_UNAVAILABLE, readNow());
                int v = Integer.parseInt(value.trim());
                if (v < Hal.LIGHT_MIN || v > Hal.LIGHT_MAX) throw new IllegalArgumentException("lamp " + v);
                int irisNow = iris() ? hal.irisLevel() : -1;
                boolean free = irisLight() && IrisLight.on() && IrisLight.free(hal, irisNow);   // the user's option
                String held = iris() && !free ? IrisRule.heldNote(irisToken(irisNow)) : null;
                if (held != null) return Result.refused(held, readNow());
                if (free) v = Math.min(v, IrisLight.top(irisNow));              // never above the stock light there
                int back = free ? IrisLight.lightSend(hal, v, boost()) : Sequences.lightSend(hal, v, boost());
                if (back == Hal.LIGHT_BOOST) return Result.refused(R_BOOST, readNow());
                return check(back == v);
            }
            case BOOST: {                                                 // stock BrightnessCell, version 2
                if (!boostRow()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                String refusal = boostRefusal(want);
                if (refusal != null) return Result.refused(refusal, readNow());
                return check(Sequences.boostSet(hal, want, host::pause) == want);
            }
            case PICTURE_BLACK_TUNING: {                                  // stock VibrantCorrectDialog
                if (!blackTuning()) return Result.refused(R_UNAVAILABLE, readNow());
                int v = Integer.parseInt(value.trim());
                if (v < Hal.BLACK_TUNING_MIN || v > Hal.BLACK_TUNING_MAX) throw new IllegalArgumentException("black tuning " + v);
                if (hal.dynamicBlack() == 0) return Result.refused(R_UNAVAILABLE, readNow());   // stock: no row then
                Integer back = Sequences.blackTuningSend(hal, v);
                return check(back != null && back == v);
            }
            case PICTURE_IRIS: {
                if (!iris()) return Result.refused(R_UNAVAILABLE, readNow());
                int v = irisValue(value);
                // only this model's own stock iris values (a single iris never gets f/3.0, a dual one never f/3.5)
                if (v < 0 || !env.light.irisTokens().contains(value)) {
                    throw new IllegalArgumentException("iris " + value);
                }
                String no = Sequences.irisRefusal(hal.pictureMode(), v, env.light);
                if (no != null) return Result.refused(no, readNow());
                return check((irisLight() ? IrisLight.irisSend(hal, v, boost()) : Sequences.irisSend(hal, v)) == v);
            }
            case PICTURE_IRIS_LIGHT: {
                if (!irisLight()) return Result.refused(R_UNAVAILABLE, readNow());
                return check(IrisLight.optionSet(hal, onOff(value), boost()));
            }
            case PICTURE_MODE: {
                if (CustomModes.value(value) != null) return null;         // a user mode: X50CustomRows
                int dv = dolbyModes() ? ColorSequences.dvPictureMode(value) : -1;
                if (dv >= 0) return dolbyModeSet(dv);
                int id = env.menu.pictureId(value);
                if (id < 0) throw new IllegalArgumentException("picture mode " + value);
                if (dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());   // stock: closed with Dolby Vision
                boolean done = Sequences.pictureModeChoose(hal, env.menu, id, host::pause) == id;
                // the Lumen option Allow picture mode in game mode: the pick of the game mode, latency settings off
                if (done && GamePictureOption.on()) {
                    X50GamePicture.picked(X50GamePicture.vendor(hal, env.hdmi, env.picture, env.pro, env.menu, host::pause,
                            features), id);
                }
                return check(done);
            }
            case PICTURE_DYNAMIC_CONTRAST: {
                boolean want = onOff(value);
                boolean done = Sequences.dynamicContrastSet(hal, want) == want;
                if (done && env.pro != null) PictureHolds.chose(PictureHoldTable.dynamic(hal, env.pro));
                return check(done);
            }
            case PICTURE_3D: {                                            // stock PictureRepository.setImage3D
                if (!threeD()) return Result.refused(R_UNAVAILABLE, readNow());
                ThreeDMode m = ThreeDMode.of(value);
                if (m == null || !options3d().contains(m.token)) throw new IllegalArgumentException("3d " + value);
                String no = X50ThreeD.refusal(m, m == ThreeDMode.OFF ? null : X50ThreeD.readIn(env.threeD));
                if (no != null) return Result.refusedWith(Note.titledBy(X50ThreeD.TITLE, no), readNow());
                // Turn off Original frame rate in 3D: the vendor starts no 3D on the original frame's timing, so with the
                // option on the original frame goes off first (motion compensation Off), back when 3D is off
                boolean frame = m != ThreeDMode.OFF && frameOff3dRow() && PictureHolds.frame3d().on();
                if (frame && PictureHolds.frame3d().before3d(PictureSequences.frame3d(env.picture))
                        == org.lumen.aipq.PictureHold.FAILED) {
                    return Result.failed(null);
                }
                boolean sent = X50ThreeD.send(env.threeD, m);
                if (!sent && frame) look3d(X50ThreeD.read(env.threeD));   // no 3D: the original frame back at once
                return sent ? Result.done(null) : Result.failed(null);   // read back later
            }
            case PICTURE_DYNAMIC_BLACK: {
                if (!dynamicBlack()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                int mode = hal.pictureMode();
                if (!Sequences.dynamicBlackAllowed(mode)) return Result.refused(Menu.dynamicBlackBlockedKey(mode), readNow());
                boolean done = Sequences.dynamicBlackSet(hal, want) == want;
                if (done) PictureHolds.chose(PictureHoldTable.black(hal, env.pro, env.threeD));
                return check(done);
            }
            default:
                return setExtra(feature, value);
        }
    }
}
