// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import java.util.List;

import org.lumen.control.Words;
import org.lumen.menu.ElderColorRule;
import org.lumen.projector.model.ModelMenu;

/**
 * The family's stock picture rows over {@link PictureHal} (plain Java, host-tested): each write as stock sends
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

    /** The 3DNR level (image_mode_noise_reduct 0..4). */
    public static final Words NOISE = Words.counted("off", "low", "medium", "high", "auto");
    /** The UCD level (image_mode_part_constrast_ratio 0..3). */
    public static final Words LOCAL_CONTRAST = Words.counted("off", "low", "medium", "high");

    private static final String BT1886 = "bt1886", ST2084 = "st2084", HLG = "hlg", MANUAL = "manual";
    /** The gamma levels of the curves (image_mode_gamma), and what stock PICTURE_IMAGE_MODE_GAMMA_NEW sends for the manual one: 4, which is 2.2. */
    public static final Words CURVES = Words.of(BT1886, 10, ST2084, 11, HLG, 12, MANUAL, 4);
    /** The gamma levels 0..8 of the manual curve (image_mode_custom_gamma_athenaultra 1.8 .. 2.6). */
    public static final Words GAMMA_VALUES = Words.counted("g1_8", "g1_9", "g2_0", "g2_1", "g2_2", "g2_3", "g2_4", "g2_5", "g2_6");

    /** getHdrType values (stock PictureUtils / PictureManager): SDR, HDR10, HLG. */
    static final int HDR_SDR = 0, HDR_HDR10 = 1, HDR_HLG = 4;
    /** Picture mode ids of the stock rules: office (6, 25), performance, IMAX enhanced, professional colour accuracy. */
    static final int MODE_OFFICE = ElderColorRule.MODE_OFFICE, MODE_OFFICE_2 = ElderColorRule.MODE_OFFICE_2,
            MODE_PERFORMANCE = ElderColorRule.MODE_PERFORMANCE, MODE_IMAX = 2, MODE_COLOR_ACCURACY = ElderColorRule.MODE_COLOR_ACCURACY;

    // ------------------------------------------------------------------ colour temperature

    /** Stock SettingMutexManager image_mode_office_mutex_color_temp: no colour temperature in an office mode. */
    public static boolean colorTempAllowed(int pictureMode) {
        return pictureMode != MODE_OFFICE && pictureMode != MODE_OFFICE_2;
    }

    /** The colour temperature of the light-source mode on this model, null when its tree does not name the mode. */
    public static String colorTempRead(PictureHal h, ModelMenu own) throws Exception { return own.colorTempToken(h.lightMode()); }

    /** Stock BrightnessRepository.choiceLedMode: setDlpLumensMode only when the mode differs, then the read. */
    public static String colorTempSet(PictureHal h, String token, ModelMenu own) throws Exception {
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
        if (hdrType < HDR_SDR) return List.of(MANUAL);
        return List.of(hdrType == HDR_SDR ? BT1886 : hdrType == HDR_HLG ? HLG : ST2084, MANUAL);
    }

    /** A level 0..8 is the manual curve. */
    public static boolean manual(int level) { return GAMMA_VALUES.word(level) != null; }

    /** Stock getGammaNew: the curve of a level, null for a level that is none. */
    public static String gammaToken(int level) { return manual(level) ? MANUAL : CURVES.word(level); }

    /** Stock GAMMA_NEW: setTvGammaLevel(0, level), manual not while the gamma is manual already, so the chosen value stays; then the read. */
    public static String gammaSet(PictureHal h, String curve) throws Exception {
        if (!MANUAL.equals(curve) || !manual(h.gamma())) h.gammaSet(CURVES.number(curve));
        return gammaToken(h.gamma());
    }

    // ------------------------------------------------------------------ levels and switches

    /** Stock PictureFactory: colour optimisation and local contrast are hidden while HDR content plays (isPlayingHdr). */
    public static boolean sdrRowsShown(int hdrType) {
        return hdrType <= HDR_SDR;
    }

    /** Stock COLOR_OPTIMIZATION: setHsyPictureModeEnable(0, on), then the read. */
    public static boolean colorOptSet(PictureHal h, boolean on) throws Exception {
        h.colorOptSet(on);
        return h.colorOpt();
    }

    /** Stock SettingMutexManager: the tone mapping only with HDR10 content and outside the IMAX mode. */
    public static boolean hdrMappingAllowed(int hdrType, int pictureMode) {
        return hdrType == HDR_HDR10 && pictureMode != MODE_IMAX;
    }

    /** Stock PictureRepository.setHdrMapping: ToggleHDRDyToneMapping(0, on ? 1 : 0), then on = status 1. */
    public static boolean hdrMappingSet(PictureHal h, boolean on) throws Exception {
        h.hdrMappingSet(on);
        return h.hdrMapping() == PictureHal.ON;
    }

    // ------------------------------------------------------------------ senior colour

    /** The shared senior colour rule (ElderColorRule): the stock mutex, read and write. */
    public static boolean elderAllowed(int pictureMode) {
        return ElderColorRule.allowed(pictureMode);
    }

    public static String elderRead(PictureHal h) throws Exception {
        return ElderColorRule.read(h);
    }

    public static String elderSet(PictureHal h, String token) throws Exception {
        return ElderColorRule.set(h, token);
    }

    // ------------------------------------------------------------------ resets

    /** Stock PICTURE_IMAGE_MODE_RESET: ResetPictureToDefault(0, 0, 1) then (0, 0, 2) (basic, then professional). */
    public static boolean reset(PictureHal h) throws Exception {
        boolean basic = h.pictureReset(0, 1);
        return h.pictureReset(0, 2) && basic;
    }

    /** Stock PICTURE_IMAGE_MODE_RESET_ALL after its question: ResetPictureToDefault(0, -8, 0). */
    public static boolean resetAll(PictureHal h) throws Exception {
        return h.pictureReset(-8, 0);
    }
}
