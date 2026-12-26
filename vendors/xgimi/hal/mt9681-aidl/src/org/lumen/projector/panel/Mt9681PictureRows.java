// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.PictureHold;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.IrisRule;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.display.Mt9681Stereo;
import org.lumen.projector.display.StereoRun;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.picture.ColorSequences;
import org.lumen.projector.picture.Mt9681PictureNow;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PictureHoldTable;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.picture.PictureItem;
import org.lumen.projector.picture.PicturePageHal;
import org.lumen.projector.picture.PicturePageSequences;
import org.lumen.projector.picture.PictureSequences;
import org.lumen.projector.picture.VendorSideEffects;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.*;

/**
 * Light level, iris, picture mode, dynamic contrast and black, picture.pq, the family rows over {@link PictureHal}
 * (motion compensation, colour gamut, AI contrast, super resolution, rainbow reduction) and 3D. Light, iris and dynamic
 * black only where this model's stock has them ({@code StockLight}), the Boost step and the dynamic black level tuning
 * where it has those too (refused in 3D and, switching on, during an IMAX video), the dynamic black refused in the
 * modes the vendor refuses it, the gamut in the office mode and under Boost, AI contrast gone while HDR plays (stock
 * rules, PictureSequences), the light level refused while the iris holds it ({@link IrisRule}, stock
 * DisplayMutexManager.setDlpLumenLevel) unless the user's option frees it at f/5.5 and f/7 ({@code IrisLight}), the
 * iris refused in the picture modes stock refuses it
 * ({@link PicturePageSequences#irisRefusal}). 3D in the modes of this model's stock tree, behind the stock refusal list, Off always
 * ({@link Mt9681Stereo}). While Dolby Vision plays the picture mode is its Bright or Dark (ColorHal 74 / 75) and the
 * normal modes are refused, as stock closes them.
 */
final class Mt9681PictureRows extends Mt9681Rows {
    private final StereoRun stereo;

    Mt9681PictureRows(RowsEnv env) {
        super(env);
        stereo = new StereoRun(new Mt9681Stereo(env.threeD, env.halThread, host, new Rows3d()));
    }

    boolean lamp() { return stock(FeatureId.LAMP); }

    boolean dynamicBlack() { return stock(FeatureId.PICTURE_DYNAMIC_BLACK); }

    /** The level row under the switch, which stand for the one row of four steps of this stock (ModelMenu.blackSteps). */
    private boolean blackSteps() { return dynamicBlack() && features.contains(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL) && env.menu.blackSteps(); }

    boolean iris() { return stock(FeatureId.PICTURE_IRIS); }

    /** The picture mode answer of the last read (34), null when it failed, and the Dolby Vision mode while it plays. HAL thread. */
    private Integer mode;
    private String dolby;

    /** HAL thread, after the rows of one read pass: the picture mode on screen. */
    PictureNow now(boolean gameRuns, Set<Integer> userIds) { return Mt9681PictureNow.of(env.menu, mode, gameRuns, userIds, dolby); }

    /** Why the picture mode of the last read keeps the iris row closed (PicturePageSequences.irisLock), null when open or unread. */
    private volatile String irisLock;

    /** The closed iris row of the last state read (HAL thread writes, main thread reads), or null. */
    String irisLock() { return irisLock; }

    /** The Boost step of the light slider (stock support_brightness_boost 2). */
    boolean boostRow() { return lamp() && stock(FeatureId.BOOST); }

    /**
     * The dynamic black level tuning right under the dynamic black (stock image_mode_vibrant_correct): this model's stock
     * dynamic black, whose switch is this page's row or, on a firmware with the dynamic black page, that page's
     * (FirmwareRows.offered: stock keeps the tuning on this page and its own switch on the page only).
     */
    boolean blackTuning() { return stockBlack() && stock(FeatureId.PICTURE_BLACK_TUNING); }

    private boolean stockBlack() { return env.light != null && env.light.has(FeatureId.PICTURE_DYNAMIC_BLACK); }

    /**
     * The option "Allow lowering brightness at F5.5 and F7" (IrisLight): with the light level and the iris of this
     * model's stock, where Mt9681Features offers it (an iris with f/5.5 and f/7 and a laser table read at both).
     */
    boolean irisLight() { return env.narrow != null && features.contains(FeatureId.PICTURE_IRIS_LIGHT) && lamp() && iris(); }

    /** A light row of the profile that this model's stock has too (StockLight). */
    private boolean stock(FeatureId row) { return features.contains(row) && env.light != null && env.light.has(row); }

    private boolean boost() { return env.light != null && env.light.boost; }

    /** 3D: in this model's features (its stock tree has it, ModelRows.of). */
    boolean threeD() { return features.contains(FeatureId.PICTURE_3D); }

    private List<String> options3d() { return ModelMenu.threeD(env.bootModel); }

    /**
     * 3D, the last Picture row: the mode read back (24 / 25), none outside this model's options. Then
     * the options Turn off DBLE in 3D, Turn off original frame rate in 3D and Turn off rainbow reduction in 3D under it
     * and their look at this 3D (a 3D pick reads back here too).
     */
    void readThreeD(MenuState.Builder b) {
        if (!threeD()) return;
        ThreeDMode m = Mt9681Stereo.read(env.threeD);
        if (m != null && options3d().contains(m.token)) b.put(FeatureId.PICTURE_3D, m.token);
        if (dbleOff3dRow()) b.on(FeatureId.PICTURE_DBLE_OFF_3D, PictureHolds.threeD().on());
        if (frameOff3dRow()) b.on(FeatureId.PICTURE_NATIVE_FPS_OFF_3D, PictureHolds.frame3d().on());
        if (rbeOff3dRow()) b.on(FeatureId.PICTURE_ANTI_RBE_OFF_3D, PictureHolds.rbe3d().on());
        stereo.seen(m);
    }

    /**
     * The motion compensation row offers the original frame: the model's stock row has it (ModelMenu.originalFrame), on
     * every firmware; the unit's stock feature real_cinema_mode only picks the sequence (PictureSequences.originalWrite).
     */
    private boolean originalFrame() { return env.menu.originalFrame(); }

    /** The option Turn off Original frame rate in 3D: this model's row (ModelRows.of), the motion row's calls. */
    private boolean frameOff3dRow() { return features.contains(FeatureId.PICTURE_NATIVE_FPS_OFF_3D); }

    /** The option Turn off DBLE in 3D: this model's row (the 3D row and a dynamic black switch, ModelRows.of). */
    private boolean dbleOff3dRow() { return features.contains(FeatureId.PICTURE_DBLE_OFF_3D); }

    /** The option Turn off rainbow reduction in 3D: this model's row (the 3D row and the rainbow reduction row, PictureHolds). */
    private boolean rbeOff3dRow() { return features.contains(FeatureId.PICTURE_ANTI_RBE_OFF_3D); }

    /**
     * HAL thread: the 3D read now for Turn off DBLE in 3D (PictureHoldTable.look: DBLE off when glasses 3D starts,
     * given back when it ends), then Turn off rainbow reduction in 3D (PictureHoldTable.lookRbe: the same, after DBLE)
     * and Turn off Original frame rate in 3D (PictureHoldTable.lookFrame: the original frame back when 3D is off); an
     * open menu reads again after a write.
     */
    private void look3d(ThreeDMode m) {
        int r = PictureHoldTable.look(m, page, env.pro, env.threeD);
        int a = PictureHoldTable.lookRbe(m, page, env.picture, env.pro, env.threeD);
        int f = PictureHoldTable.lookFrame(m, env.picture);
        if (r == PictureHold.WRITTEN || a == PictureHold.WRITTEN
                || f == PictureHold.WRITTEN) host.menuChanged();
    }

    /**
     * Turn off Original frame rate in 3D around a 3D pick: the vendor starts no 3D on the original frame's timing, so with
     * the option on the original frame goes off first (motion compensation Off), back when 3D is off.
     */
    private final class Rows3d implements Mt9681Stereo.Rows {
        private boolean frame() { return frameOff3dRow() && PictureHolds.frame3d().on(); }

        @Override public boolean clear() {
            return !frame() || PictureHolds.frame3d().before3d(PictureSequences.frame3d(env.picture)) != PictureHold.FAILED;
        }

        @Override public void back() { if (frame()) look3d(Mt9681Stereo.read(env.threeD)); }

        @Override public void look(ThreeDMode now) { look3d(now); }
    }

    /**
     * Light level and Boost (one 152 read: the Boost is on or off only when it answered), iris, picture mode (its row
     * comes last: {@link #now}), dynamic contrast, dynamic black and its level tuning (gone while the dynamic black type reads 0, stock PictureFactory
     * bindPicture vibrant_correct), in the stock read order.
     */
    void readLightAndModes(MenuState.Builder b) {
        if (lamp()) {
            read(b, x -> {
                int v = PicturePageSequences.lightRead(page, boost());
                if (boostRow()) x.on(FeatureId.BOOST, v == PicturePageHal.LIGHT_BOOST);
                if (v >= PicturePageHal.LIGHT_MIN && v <= PicturePageHal.LIGHT_MAX) x.number(FeatureId.LAMP, v);
            });
        }
        if (iris()) read(b, x -> {
            int v = page.irisLevel();
            x.put(FeatureId.PICTURE_IRIS, irisToken(v));
            // the option on at f/5.5 or f/7: the user's narrow level (the stored level read above is not what the light
            // does) and the top level there, never above the stock light (IrisLight.top)
            if (irisLight() && env.narrow.on() && env.narrow.free(page, v)) {
                x.number(FeatureId.LAMP, env.narrow.shown(v));
                x.top(FeatureId.LAMP, env.narrow.top(v));
            }
        });
        if (irisLight()) b.on(FeatureId.PICTURE_IRIS_LIGHT, env.narrow.on());
        irisLock = null;
        mode = null;
        dolby = null;
        read(b, x -> {
            int m = page.pictureMode();
            if (iris()) irisLock = PicturePageSequences.irisLock(m, env.light);
            dolby = Mt9681PictureNow.dolby(env.menu, env.color);
            mode = m;
        });
        read(b, x -> x.on(FeatureId.PICTURE_DYNAMIC_CONTRAST, page.dynamicContrast()));
        if (dynamicBlack() || blackTuning()) {
            read(b, x -> {
                int type = page.dynamicBlack();
                if (dynamicBlack()) x.on(FeatureId.PICTURE_DYNAMIC_BLACK, PicturePageSequences.dynamicBlackOn(type));
                if (blackSteps()) {
                    if (!PicturePageSequences.dynamicBlackOn(type)) x.hide(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL);
                    else x.put(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, MenuTokens.blackStep(page.dynamicBlackLevel()));
                }
                if (blackTuning()) {
                    if (type == 0) x.hide(FeatureId.PICTURE_BLACK_TUNING);
                    else x.number(FeatureId.PICTURE_BLACK_TUNING, PicturePageSequences.blackTuningRead(page));
                }
            });
        }
    }

    /** This model's picture mode list has the Dolby Vision modes (ModelMenu.dolbyModes), with a client to send them. */
    private boolean dolbyModes() { return env.menu.dolbyModes; }

    private boolean dolbyPlays() { return Mt9681PictureNow.dolbyPlays(env.menu, env.color); }

    /** Stock image_mode_picture_dolby_bright / _soft: setDolbyVisionPicMode(other), the 75 read back. */
    private Result dolbyModeSet(int mode) throws Exception {
        if (!dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());
        return check(ColorSequences.dvModeSet(env.color, mode) == mode);
    }

    /** Is {@code f} one of this model's rows, with a client to send it? */
    boolean extra(FeatureId f) { return features.contains(f) && env.menu.has(f); }

    /** The content kind (GmTvManager 78) for the HDR rules, -1 when there is no client or the read failed. */
    private int hdrType() {
        try {
            return env.pro.hdrType();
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
    }

    /**
     * The AI contrast row while HDR content plays: the stock of the TITANs keeps it there from v1.3.38 on
     * (FirmwareRows.aiContrastInHdr), every other stock hides it (PictureSequences.aiContrastShown); with the user's
     * option Same contrast and DBLE everywhere on it stays for HDR10, where the option holds the user's value (PictureHolds).
     */
    private boolean aiContrastShown(int hdrType) {
        return env.aiContrastInHdr || PictureSequences.aiContrastShown(hdrType) || PictureHolds.hdr10Shown(hdrType);
    }

    /** The option Same contrast and DBLE everywhere: this model's row, with the content kind read to gate it. */
    private boolean keepRow() {
        return features.contains(FeatureId.PICTURE_KEEP_CONTRAST);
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
        return PictureSequences.antiRbeEnhancedOpen(boostRead(), boostRead() ? page.lensDispMode() : PicturePageHal.LENS_DISP_NORMAL);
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
                if (boostRead() && PictureSequences.gamutBoostRefused(page.lensDispMode())) return Result.refused(R_NOT_BOOST, readNow());
                return check(PictureSequences.gamutSet(p, v, host.hdmiPort()) == v);
            }
            case PICTURE_AI_CONTRAST: {
                if (!extra(feature)) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                if (!aiContrastShown(hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                boolean done = PictureSequences.aiContrastSet(p, want) == want;
                if (done) PictureHolds.chose(PictureHoldTable.ai(p, env.pro));   // the held value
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
                boolean on = PictureHoldTable.antiRbeWrite(page, p, env.pro, want);   // the colour temperature kept
                // the vendor link rainbow_reduction_status -> dynamic_black_sw: the user's option puts the held one back
                PictureHolds.after(PictureHoldTable.black(page, env.pro, env.threeD));
                return check(on == want);
            }
            case PICTURE_KEEP_CONTRAST: {
                if (!keepRow()) return Result.refused(R_UNAVAILABLE, readNow());
                return check(PictureHolds.hold().option(onOff(value), PictureHoldTable.table(page, p, env.pro, env.threeD)));
            }
            case PICTURE_DBLE_OFF_3D: {
                if (!dbleOff3dRow() || !threeD()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                boolean done = PictureHolds.threeD().option(want);
                if (done && want) look3d(Mt9681Stereo.read(env.threeD));     // 3D on already: DBLE off now
                return check(done);
            }
            case PICTURE_ANTI_RBE_OFF_3D: {                               // Lumen option, off = stock (ThreeDBlack.antiRbe)
                if (!rbeOff3dRow() || !threeD()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                boolean done = PictureHolds.rbe3d().option(want);
                if (done && want) look3d(Mt9681Stereo.read(env.threeD));     // 3D on already: the rainbow reduction off now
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
     * The sharpness sent again after a picture mode or style filter change (some modes come up with heavy
     * sharpening while the row still reads the stored value): the stored value, read back. False when not sent.
     */
    boolean resendSharpness() throws Exception {
        if (!features.contains(FeatureId.PICTURE_PQ)) return false;
        return VendorSideEffects.resend(() -> page.pictureGet(PictureItem.SHARPNESS), x -> page.pictureSet(PictureItem.SHARPNESS, x),
                PicturePageHal.PICTURE_MIN, PicturePageHal.PICTURE_MAX);
    }

    void readPq(MenuState.Builder b) {
        for (PictureItem p : PictureItem.values()) {
            read(b, x -> {
                int v = page.pictureGet(p);
                if (v >= PicturePageHal.PICTURE_MIN && v <= PicturePageHal.PICTURE_MAX) x.number(FeatureId.pq(p.name().toLowerCase(Locale.ROOT)), v);
            });
        }
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        PictureItem item = pqItem(feature);
        if (item != null) {
            if (!features.contains(FeatureId.PICTURE_PQ)) return Result.refused(R_UNAVAILABLE, readNow());
            int v = Integer.parseInt(value.trim());
            if (v < PicturePageHal.PICTURE_MIN || v > PicturePageHal.PICTURE_MAX) throw new IllegalArgumentException(feature + " " + v);
            page.pictureSet(item, v);
            return check(page.pictureGet(item) == v);
        }
        switch (feature) {
            case LAMP: {
                if (!lamp()) return Result.refused(R_UNAVAILABLE, readNow());
                int v = Integer.parseInt(value.trim());
                if (v < PicturePageHal.LIGHT_MIN || v > PicturePageHal.LIGHT_MAX) throw new IllegalArgumentException("lamp " + v);
                int irisNow = iris() ? page.irisLevel() : -1;
                boolean free = irisLight() && env.narrow.on() && env.narrow.free(page, irisNow);   // the user's option
                String held = iris() && !free ? IrisRule.heldNote(irisToken(irisNow)) : null;
                if (held != null) return Result.refused(held, readNow());
                if (free) v = Math.min(v, env.narrow.top(irisNow));              // never above the stock light there
                int back = free ? env.narrow.lightSend(page, v, boost()) : PicturePageSequences.lightSend(page, v, boost());
                if (back == PicturePageHal.LIGHT_BOOST) return Result.refused(R_BOOST, readNow());
                return check(back == v);
            }
            case PICTURE_BLACK_TUNING: {                                  // stock VibrantCorrectDialog
                if (!blackTuning()) return Result.refused(R_UNAVAILABLE, readNow());
                int v = Integer.parseInt(value.trim());
                if (v < PicturePageHal.BLACK_TUNING_MIN || v > PicturePageHal.BLACK_TUNING_MAX) throw new IllegalArgumentException("black tuning " + v);
                if (page.dynamicBlack() == 0) return Result.refused(R_UNAVAILABLE, readNow());   // stock: no row then
                Integer back = PicturePageSequences.blackTuningSend(page, v);
                return check(back != null && back == v);
            }
            case PICTURE_IRIS: {
                if (!iris()) return Result.refused(R_UNAVAILABLE, readNow());
                int v = irisValue(value);
                // only this model's own stock iris values (a single iris never gets f/3.0, a dual one never f/3.5)
                if (v < 0 || !env.light.irisTokens().contains(value)) {
                    throw new IllegalArgumentException("iris " + value);
                }
                String no = PicturePageSequences.irisRefusal(page.pictureMode(), v, env.light);
                if (no != null) return Result.refused(no, readNow());
                return check((irisLight() ? env.narrow.irisSend(page, v, boost()) : PicturePageSequences.irisSend(page, v)) == v);
            }
            case PICTURE_IRIS_LIGHT: {
                if (!irisLight()) return Result.refused(R_UNAVAILABLE, readNow());
                return check(env.narrow.optionSet(page, onOff(value), boost()));
            }
            case PICTURE_MODE: {
                if (CustomModes.value(value) != null) return null;         // a user mode: Mt9681CustomRows
                int dv = dolbyModes() ? ColorSequences.dvPictureMode(value) : -1;
                if (dv >= 0) return dolbyModeSet(dv);
                int id = env.menu.pictureId(value);
                if (id < 0) throw new IllegalArgumentException("picture mode " + value);
                if (dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());   // stock: closed with Dolby Vision
                boolean done = PicturePageSequences.pictureModeChoose(page, env.menu, id, host::pause) == id;
                return check(done);
            }
            case PICTURE_DYNAMIC_CONTRAST: {
                boolean want = onOff(value);
                boolean done = PicturePageSequences.dynamicContrastSet(page, want) == want;
                if (done) PictureHolds.chose(PictureHoldTable.dynamic(page, env.pro));
                return check(done);
            }
            case PICTURE_3D: {                                            // stock PictureRepository.setImage3D
                if (!threeD()) return Result.refused(R_UNAVAILABLE, readNow());
                ThreeDMode m = ThreeDMode.of(value);
                if (m == null || !options3d().contains(m.token)) throw new IllegalArgumentException("3d " + value);
                String no = stereo.set(m);
                if (no == null) return Result.done(null);                 // read back later
                if (StereoRun.NOT_TAKEN.equals(no)) return Result.failed(null);
                return Result.refusedWith(Note.titledBy(Mt9681Stereo.TITLE, no), readNow());
            }
            case PICTURE_DYNAMIC_BLACK_LEVEL: {                           // stock image_mode_set_dynamic_state: 173, then 172(1)
                if (!blackSteps()) return Result.refused(R_UNAVAILABLE, readNow());
                int level = MenuTokens.blackStep(value);
                if (level < 0) throw new IllegalArgumentException("dynamic black level " + value);
                int mode = page.pictureMode();
                if (!PicturePageSequences.dynamicBlackAllowed(mode)) return Result.refused(dynamicBlackBlocked(mode), readNow());
                page.dynamicBlackLevelSet(level);
                boolean done = PicturePageSequences.dynamicBlackUserSet(page, true) && page.dynamicBlackLevel() == level;
                if (done) PictureHolds.chose(PictureHoldTable.black(page, env.pro, env.threeD));
                return check(done);
            }
            case PICTURE_DYNAMIC_BLACK: {
                if (!dynamicBlack()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean want = onOff(value);
                int mode = page.pictureMode();
                if (!PicturePageSequences.dynamicBlackAllowed(mode)) return Result.refused(dynamicBlackBlocked(mode), readNow());
                // its Off leaves level 0 behind on a stock with four steps, which goes from there to low
                if (want && blackSteps() && page.dynamicBlackLevel() < PicturePageHal.DYNAMIC_BLACK_LOW) page.dynamicBlackLevelSet(PicturePageHal.DYNAMIC_BLACK_LOW);
                boolean done = PicturePageSequences.dynamicBlackUserSet(page, want) == want;
                if (done) PictureHolds.chose(PictureHoldTable.black(page, env.pro, env.threeD));
                return check(done);
            }
            default:
                return setExtra(feature, value);
        }
    }
}
