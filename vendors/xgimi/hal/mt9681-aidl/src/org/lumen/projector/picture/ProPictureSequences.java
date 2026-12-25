// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.lumen.menu.ElderColorRule;
import org.lumen.projector.model.ModelMenu;

import static org.lumen.menu.utils.MenuValues.indexOf;

/**
 * The X50 family's stock picture rows over {@link ProPictureHal} (plain Java, host-tested): each write as stock sends
 * it, then the stock read for the row, and the stock rules that refuse a row in a mode or for a content. The menu
 * tokens of each row (devices/&lt;c&gt;/menu.json) map to the stock values here and nowhere else.
 */
public final class ProPictureSequences {
    private ProPictureSequences() {}

    /**
     * The light-source modes that a colour temperature of any stock tree of the family has (the 4_color_temp nodes), the only ones Gmpf
     * sends. Which of them a model has, and their names, are its own ({@link ModelMenu#colorTempToken}): 17 is balanced on one tree,
     * warm on another and fresh on a third.
     */
    public static final List<Integer> COLOR_TEMP_MODES = List.of(0, 16, 24, 17);

    /** picture.noise tokens, index = the 3DNR level (image_mode_noise_reduct 0..4). */
    public static final String[] NOISE_TOKENS = {"off", "low", "medium", "high", "auto"};
    /** picture.local_contrast tokens, index = the UCD level (image_mode_part_constrast_ratio 0..3). */
    public static final String[] LOCAL_CONTRAST_TOKENS = {"off", "low", "medium", "high"};
    /** eye.elder_color tokens: the shared senior colour rule's. */
    static final String[] ELDER_TOKENS = ElderColorRule.TOKENS;

    /** picture.gamma tokens and their gamma levels (image_mode_gamma map 10, 11, 12; manual is 100 there). */
    static final String GAMMA_BT1886 = "bt1886", GAMMA_ST2084 = "st2084", GAMMA_HLG = "hlg", GAMMA_MANUAL = "manual";
    static final int LEVEL_BT1886 = 10, LEVEL_ST2084 = 11, LEVEL_HLG = 12;
    /** Stock PICTURE_IMAGE_MODE_GAMMA_NEW sends 4 (2.2) for the manual choice. */
    static final int LEVEL_MANUAL_DEFAULT = 4;
    /** picture.gamma_index tokens, index = the gamma level 0..8 (image_mode_custom_gamma_athenaultra 1.8 .. 2.6). */
    static final String[] GAMMA_INDEX_TOKENS = {"g1_8", "g1_9", "g2_0", "g2_1", "g2_2", "g2_3", "g2_4", "g2_5", "g2_6"};

    /** getHdrType values (stock PictureUtils / PictureManager): SDR, HDR10, HLG. */
    static final int HDR_SDR = 0, HDR_HDR10 = 1, HDR_HLG = 4;
    /** Picture mode ids of the stock rules: office (6, 25), performance, IMAX enhanced, professional colour accuracy. */
    static final int MODE_OFFICE = ElderColorRule.MODE_OFFICE, MODE_OFFICE_X50 = ElderColorRule.MODE_OFFICE_X50,
            MODE_PERFORMANCE = ElderColorRule.MODE_PERFORMANCE, MODE_IMAX = 2, MODE_COLOR_ACCURACY = ElderColorRule.MODE_COLOR_ACCURACY;

    /** The token at {@code index}, null outside the list. */
    public static String at(String[] tokens, int index) {
        return index >= 0 && index < tokens.length ? tokens[index] : null;
    }

    // ------------------------------------------------------------------ colour temperature

    /** Stock SettingMutexManager image_mode_office_mutex_color_temp: no colour temperature in an office mode. */
    public static boolean colorTempAllowed(int pictureMode) {
        return pictureMode != MODE_OFFICE && pictureMode != MODE_OFFICE_X50;
    }

    /** The colour temperature of the light-source mode on this model, null when its tree does not name the mode. */
    public static String colorTempRead(ProPictureHal h, ModelMenu own) throws Exception { return own.colorTempToken(h.lightMode()); }

    /** Stock BrightnessRepository.choiceLedMode: setDlpLumensMode only when the mode differs, then the read. */
    public static String colorTempSet(ProPictureHal h, String token, ModelMenu own) throws Exception {
        Integer mode = own.colorTempWire(token);
        if (mode == null) throw new IllegalArgumentException("colour temperature " + token);
        if (h.lightMode() != mode) h.lightModeSet(mode);
        return colorTempRead(h, own);
    }

    // ------------------------------------------------------------------ gamma

    /**
     * Stock PictureViewModel.freshGammaValue: the curve of the content on screen (BT.1886 for SDR, HLG for HLG,
     * ST 2084 for any other HDR kind) and manual. Nothing read: manual only.
     */
    public static List<String> gammaOptions(int hdrType) {
        if (hdrType < HDR_SDR) return Collections.singletonList(GAMMA_MANUAL);
        if (hdrType == HDR_SDR) return Arrays.asList(GAMMA_BT1886, GAMMA_MANUAL);
        if (hdrType == HDR_HLG) return Arrays.asList(GAMMA_HLG, GAMMA_MANUAL);
        return Arrays.asList(GAMMA_ST2084, GAMMA_MANUAL);
    }

    /** Stock getGammaNew: a level 0..8 is the manual curve, 10..12 a named one; anything else none. */
    public static String gammaToken(int level) {
        if (manual(level)) return GAMMA_MANUAL;
        switch (level) {
            case LEVEL_BT1886: return GAMMA_BT1886;
            case LEVEL_ST2084: return GAMMA_ST2084;
            case LEVEL_HLG: return GAMMA_HLG;
            default: return null;
        }
    }

    static boolean manual(int level) { return level >= 0 && level < GAMMA_INDEX_TOKENS.length; }

    /** The level stock sends for a gamma token: 10..12, or 4 for manual. -1 when unknown. */
    static int gammaLevel(String token) {
        switch (token) {
            case GAMMA_BT1886: return LEVEL_BT1886;
            case GAMMA_ST2084: return LEVEL_ST2084;
            case GAMMA_HLG: return LEVEL_HLG;
            case GAMMA_MANUAL: return LEVEL_MANUAL_DEFAULT;
            default: return -1;
        }
    }

    /**
     * Stock GAMMA_NEW: setTvGammaLevel(0, level) for a curve the content offers (manual = 4, not sent while the gamma
     * is manual already, so the chosen value stays), then the read. Null: the content does not offer {@code token}.
     */
    public static String gammaSet(ProPictureHal h, String token) throws Exception {
        if (gammaLevel(token) < 0) throw new IllegalArgumentException("gamma " + token);
        if (!gammaOptions(h.hdrType()).contains(token)) return null;
        if (!(GAMMA_MANUAL.equals(token) && manual(h.gamma()))) h.gammaSet(gammaLevel(token));
        return gammaToken(h.gamma());
    }

    /** The gamma value token of a level, null when the gamma is not manual. */
    public static String gammaIndexToken(int level) { return manual(level) ? GAMMA_INDEX_TOKENS[level] : null; }

    /**
     * Stock custom gamma row: refused unless the gamma is manual (SettingMutexManager gamma_mutex), else
     * setTvGammaLevel(0, index). Null when refused.
     */
    public static String gammaIndexSet(ProPictureHal h, String token) throws Exception {
        int level = indexOf(GAMMA_INDEX_TOKENS, token);
        if (level < 0) throw new IllegalArgumentException("gamma value " + token);
        if (!manual(h.gamma())) return null;
        h.gammaSet(level);
        return gammaIndexToken(h.gamma());
    }

    // ------------------------------------------------------------------ levels and switches

    /** Stock setNoiseReductionMode: set3DNR(0, level), then the read. */
    public static String noiseSet(ProPictureHal h, String token) throws Exception {
        int level = indexOf(NOISE_TOKENS, token);
        if (level < 0) throw new IllegalArgumentException("noise " + token);
        h.noiseSet(level);
        return at(NOISE_TOKENS, h.noise());
    }

    /** Stock PART_CONSTRAST_RATIO: setUcdLevel(0, level), then the read. */
    public static String localContrastSet(ProPictureHal h, String token) throws Exception {
        int level = indexOf(LOCAL_CONTRAST_TOKENS, token);
        if (level < 0) throw new IllegalArgumentException("local contrast " + token);
        h.localContrastSet(level);
        return at(LOCAL_CONTRAST_TOKENS, h.localContrast());
    }

    /** Stock PictureFactory: colour optimisation and local contrast are hidden while HDR content plays (isPlayingHdr). */
    public static boolean sdrRowsShown(int hdrType) {
        return hdrType <= HDR_SDR;
    }

    /** Stock COLOR_OPTIMIZATION: setHsyPictureModeEnable(0, on), then the read. */
    public static boolean colorOptSet(ProPictureHal h, boolean on) throws Exception {
        h.colorOptSet(on);
        return h.colorOpt();
    }

    /** Stock SettingMutexManager: the tone mapping only with HDR10 content and outside the IMAX mode. */
    public static boolean hdrMappingAllowed(int hdrType, int pictureMode) {
        return hdrType == HDR_HDR10 && pictureMode != MODE_IMAX;
    }

    /** Stock PictureRepository.setHdrMapping: ToggleHDRDyToneMapping(0, on ? 1 : 0), then on = status 1. */
    public static boolean hdrMappingSet(ProPictureHal h, boolean on) throws Exception {
        h.hdrMappingSet(on);
        return h.hdrMapping() == ProPictureHal.ON;
    }

    // ------------------------------------------------------------------ senior colour

    /** The shared senior colour rule (ElderColorRule): the stock mutex, read and write. */
    public static boolean elderAllowed(int pictureMode) {
        return ElderColorRule.allowed(pictureMode);
    }

    public static String elderRead(ProPictureHal h) throws Exception {
        return ElderColorRule.read(h);
    }

    public static String elderSet(ProPictureHal h, String token) throws Exception {
        return ElderColorRule.set(h, token);
    }

    // ------------------------------------------------------------------ resets

    /** Stock PICTURE_IMAGE_MODE_RESET: ResetPictureToDefault(0, 0, 1) then (0, 0, 2) (basic, then professional). */
    public static boolean reset(ProPictureHal h) throws Exception {
        boolean basic = h.pictureReset(0, 1);
        return h.pictureReset(0, 2) && basic;
    }

    /** Stock PICTURE_IMAGE_MODE_RESET_ALL after its question: ResetPictureToDefault(0, -8, 0). */
    public static boolean resetAll(ProPictureHal h) throws Exception {
        return h.pictureReset(-8, 0);
    }
}
