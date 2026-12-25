// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.ThreeDOriginalFrame;
import org.lumen.projector.hal.Hal;

/**
 * The X50 family's motion compensation, colour gamut, AI contrast, super resolution and rainbow reduction rows (first
 * ported for the RS30 Ultra Max, the same nodes, calls and code in the X50 and Titan newsettings), the stock sequences
 * over {@link PictureHal} (plain Java, host-tested): each write as stock PictureViewModel.postAction sends it, then the
 * stock read for the row. The menu tokens of each row (devices/&lt;c&gt;/menu.json) map to the stock values here and
 * nowhere else; which gamut values a model offers is ModelMenu's.
 */
public final class PictureSequences {
    private PictureSequences() {}

    /** picture.memc tokens in the stock list order, index = level (image_mode_motion_compensation_v4 0..4). */
    static final String[] MEMC_TOKENS = {"off", "low", "medium", "high", "original"};
    /** Motion compensation 4: the original frame (toggleFDBoost on, no setMemcLevel). */
    public static final int MEMC_ORIGINAL = 4;
    /** DisplayManager 57 user_timing_idx of Ultra 120 Hz (gmuiapi isHighFrameRateOn), DisplayManager 24 outside 3D. */
    static final int TIMING_120 = 4, FORMAT_2D = 1;
    /**
     * DisplayManager 49 setOutputTiming value of the stock timing step: the one the stock Ultra 120 Hz switch writes for
     * off (PictureViewModel openOrClosePrefect120Hz: 4 on, 6 off).
     */
    public static final int TIMING_DEFAULT = 6;
    /** GmTvManager 132 getImaxType value after which stock shows the IMAX note (video_not_imax), any other the video note. */
    static final int IMAX_NOTE = 0;

    /**
     * picture.gamut tokens in the stock list order (picture_gamut_athenaultra map order) and their values; the X50 and
     * Titan picture_gamut_diana map is the same list without Adobe RGB (ModelMenu gamuts).
     */
    public static final String[] GAMUT_TOKENS = {"native", "bt2020", "adobe", "p3", "bt709"};
    public static final int[] GAMUT_VALUES = {PictureHal.GAMUT_NATIVE, PictureHal.GAMUT_BT2020, PictureHal.GAMUT_ADOBE,
            PictureHal.GAMUT_P3, PictureHal.GAMUT_BT709};

    /** The office picture mode: stock SettingMutexManager refuses the gamut there (office_mode_dont_support_color_space). */
    static final int OFFICE_MODE = 25;

    /** The token of a value, null when the value is none of {@code values}. */
    public static String token(String[] tokens, int[] values, int value) {
        for (int i = 0; i < values.length; i++) if (values[i] == value) return tokens[i];
        return null;
    }

    /** The value of a token, -1 when the token is none of {@code tokens}. */
    public static int value(String[] tokens, int[] values, String token) {
        for (int i = 0; i < tokens.length; i++) if (tokens[i].equals(token)) return values[i];
        return -1;
    }

    /** The motion compensation token of a level, null outside 0..4. */
    public static String memcToken(int level) {
        return level >= PictureHal.MEMC_OFF && level < MEMC_TOKENS.length ? MEMC_TOKENS[level] : null;
    }

    /** The level of a motion compensation token, -1 when unknown. */
    public static int memcLevel(String token) {
        for (int i = 0; i < MEMC_TOKENS.length; i++) if (MEMC_TOKENS[i].equals(token)) return i;
        return -1;
    }

    /**
     * Stock PictureUtils.getMfcLevel: 4 (the original frame) while 161 reads the FD boost on, else 32. -1 = none of
     * the five levels (the row then marks none).
     */
    public static int memcRead(PictureHal h) throws Exception {
        if (h.fdBoost() == PictureHal.ON) return MEMC_ORIGINAL;
        int v = h.memcLevel();
        return v >= PictureHal.MEMC_OFF && v <= PictureHal.MEMC_MAX ? v : -1;
    }

    /**
     * Stock PictureViewModel MOTION_COMPENSATION_ACTION_V4 for a level other than 4: toggleFDBoost(0, 0), then
     * setMfcLevel(level) (XgimiService MtkVideo: GmTvManager setMemcLevel(0, level)); then the stock read.
     */
    public static int memcSet(PictureHal h, int level) throws Exception {
        if (level < PictureHal.MEMC_OFF || level > PictureHal.MEMC_MAX) throw new IllegalArgumentException("memc " + level);
        h.fdBoostOff();
        h.memcLevelSet(level);
        return memcRead(h);
    }

    /**
     * Stock mutex originalFrameMode (newsettings assets common.json of the folder platform): refused with Ultra 120 Hz on
     * (isHighFrameRateOn: DisplayManager 57 user_timing_idx 4). A failed read counts as off, as stock's simpleCatch.
     */
    public static boolean highFrameRate(PictureHal h) {
        try {
            return h.userTiming() == TIMING_120;
        } catch (Exception e) {
            return false;
        }
    }

    /** The same mutex: refused in 3D (is3dMode: DisplayManager 24 not 2D). A failed read counts as 2D, as stock. */
    public static boolean in3d(PictureHal h) {
        try {
            return h.format3d() != FORMAT_2D;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Stock MOTION_COMPENSATION_ACTION_V4 for 4 once the mutex passed (newsettings PictureViewModel postArrowAbout, the
     * same on v1.2.99 and v1.3.38; the working notes P3): toggleFDBoost(0, 1) first (the
     * originalFrameMode mutex runs it at once on the caller's thread), then, only where the unit's original frame needs
     * the timing step (PictureHal.originalTimingStep: feature real_cinema_mode off, the TITAN v1.2.99),
     * setOutputTiming(6). No delay and no other call; on G0111, G0100, G0155 and the TITAN v1.3.38 (real_cinema_mode 1)
     * 160 alone. Returns false when the timing step was refused or failed (stock's simpleCatch false): the original
     * frame stays on, as stock posts 4 whatever it answers.
     */
    public static boolean originalWrite(PictureHal h) throws Exception {
        h.fdBoostOn();
        if (!h.originalTimingStep()) return true;
        try {
            return h.outputTimingDefault();
        } catch (RuntimeException e) {
            throw e;                                                        // a guard, never a vendor answer
        } catch (Exception e) {
            return false;
        }
    }

    /** {@link #originalWrite}, then the stock read: the original frame given back or kept by Lumen's own options. */
    public static int originalSet(PictureHal h) throws Exception {
        originalWrite(h);
        return memcRead(h);
    }

    /**
     * The stock toast after a refused timing step (PictureViewModel postArrowAbout.2): getImaxType() == 0 the IMAX note,
     * any other value the video note; a failed read is -1 (GmDisplayManager.getImaxType), the video note.
     */
    public static boolean timingImaxNote(PictureHal h) {
        try {
            return h.imaxType() == IMAX_NOTE;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * The original frame of Turn off Original frame rate in 3D (org.lumen.aipq.ThreeDOriginalFrame): the motion
     * compensation row as stock reads it ({@link #memcRead}, 4 the original frame), switched to Off with the row's own
     * stock calls ({@link #memcSet} 0: toggleFDBoost(0, 0), setMemcLevel(0, 0)) and given back with the original frame's
     * ({@link #originalSet}: toggleFDBoost(0, 1), and setOutputTiming(6) where the unit needs the timing step) unless
     * stock refuses it, Ultra 120 Hz on ({@link #highFrameRate}).
     */
    public static ThreeDOriginalFrame.Frame frame3d(PictureHal h) {
        return new ThreeDOriginalFrame.Frame(() -> memcRead(h), v -> {
            if (v == MEMC_ORIGINAL) originalSet(h);
            else memcSet(h, v);
        }, PictureHal.MEMC_OFF, MEMC_ORIGINAL, () -> highFrameRate(h));
    }

    /** Stock PICTURE_IMAGE_AI_CONTRAST: toggleAIContrast(0, on ? 1 : 0), then on = getAIContrastStatus(0) == 1. */
    public static boolean aiContrastSet(PictureHal h, boolean on) throws Exception {
        h.aiContrastSet(on);
        return h.aiContrast() == PictureHal.ON;
    }

    /** Stock PictureRepository.setAntiRbe: setRainbowReductionStatus(on ? 1 : 0), then the status read (on = 1). */
    public static boolean antiRbeSet(PictureHal h, boolean on) throws Exception {
        h.antiRbeSet(on);
        return h.antiRbe() == PictureHal.ON;
    }

    /** The mode tokens of the rainbow reduction (PictureHal.RBE_STANDARD, RBE_ENHANCED). */
    public static final String[] RBE_TOKENS = {"standard", "enhanced"};
    public static final int[] RBE_VALUES = {PictureHal.RBE_STANDARD, PictureHal.RBE_ENHANCED};

    /**
     * Stock PictureRepository.setAntiRbeMode (TITAN 1.2.99 and 1.3.38 newsettings): setRainbowReductionLevel(mode),
     * then the mode read back (getAntiRbeMode: 204, 0 when the read fails).
     */
    public static int antiRbeModeSet(PictureHal h, int mode) throws Exception {
        h.antiRbeModeSet(mode);
        return h.antiRbeMode();
    }

    /**
     * Stock PictureRepository.isColorSegment3 (PictureViewModel antiRbeModeEnhancedEnabled): the enhanced mode is open
     * only on a model with the Boost brightness (FeatureUtils.getSupportBrightnessBoost) while Boost is off
     * (PictureManager.isBoostMode: DisplayManager 152 reads 1). The tree's note: in the five segment colour wheel
     * (Boost) the enhanced option is greyed. {@code lensDispMode}: the 152 read.
     */
    public static boolean antiRbeEnhancedOpen(boolean boostModel, int lensDispMode) {
        return boostModel && lensDispMode != Hal.LENS_DISP_BOOST;
    }

    /**
     * Stock PictureFactory PICTURE_IMAGE_SUPER_RESOLUTION_SWITCH (X50 v1.2.64 and RS30 v1.1.42): the switch is off
     * when getAisrType() reads 0 or -1, on for any other value.
     */
    public static boolean superResOn(int aisrType) {
        return aisrType != PictureHal.AISR_OFF && aisrType != PictureHal.AISR_NONE;
    }

    /** Stock PictureRepository.enableSuperResolution: setAisrType(on ? 1 : 0), then the read ({@link #superResOn}). */
    public static boolean superResSet(PictureHal h, boolean on) throws Exception {
        h.aisrSet(on);
        return superResOn(h.aisr());
    }

    /**
     * Stock PictureFactory PICTURE_IMAGE_AI_CONTRAST: the row is gone while HDR content plays (isPlayingHdr), on the
     * X50 and the RS30 alike; Lumen reads it as getHdrType != 0 (ProPictureSequences.sdrRowsShown). The TITANs keep it
     * from v1.3.38 on (FirmwareRows.aiContrastInHdr).
     */
    public static boolean aiContrastShown(int hdrType) {
        return ProPictureSequences.sdrRowsShown(hdrType);
    }

    /** The source argument of 103: the HDMI port on screen (1..3), else 0 (stock PictureManager.getDispColorSpace). */
    static int gamutSource(int hdmiPort) {
        return hdmiPort >= 1 && hdmiPort <= PictureHal.SOURCE_MAX ? hdmiPort : PictureHal.SOURCE_NONE;
    }

    /**
     * Stock PictureManager.getDispColorSpace: getDispColorSpace(source, getPictureMode()). -1 without 103 when 34 reads
     * no stock picture mode id.
     */
    public static int gamutRead(PictureHal h, int hdmiPort) throws Exception {
        int mode = h.pictureMode();
        if (mode < PictureHal.PICTURE_MODE_MIN || mode > PictureHal.PICTURE_MODE_MAX) return -1;
        return h.gamut(gamutSource(hdmiPort), mode);
    }

    /** Whether the gamut can change in this picture mode (stock SettingMutexManager: not in the office mode). */
    public static boolean gamutAllowed(int pictureMode) {
        return pictureMode != OFFICE_MODE;
    }

    /**
     * Stock SettingMutexManager picture_gamut_diana / _athenaultra after the office rule: refused while Boost is on
     * (BrightnessManager.isBoostMode, DisplayManager 152 reads 1) unless the feature support_colorspace_boost is true.
     * That key is true on the RS30 (which has no Boost either) and absent on the X50 and Titan, so the rule is read only
     * on a model with the Boost step that may send 152 (Mt9681PictureRows.boostRead). {@code lensDispMode}: the 152 read.
     */
    public static boolean gamutBoostRefused(int lensDispMode) {
        return lensDispMode == Hal.LENS_DISP_BOOST;
    }

    /**
     * Stock PictureViewModel PICTURE_IMAGE_MODE_PICTURE_GAMUT: switchDispColorSpace(value) for one of the five stock
     * values, then the row reads 103 again. Returns the read-back value.
     */
    public static int gamutSet(PictureHal h, int value, int hdmiPort) throws Exception {
        if (token(GAMUT_TOKENS, GAMUT_VALUES, value) == null) throw new IllegalArgumentException("gamut " + value);
        h.gamutSet(value);
        return gamutRead(h, hdmiPort);
    }
}
