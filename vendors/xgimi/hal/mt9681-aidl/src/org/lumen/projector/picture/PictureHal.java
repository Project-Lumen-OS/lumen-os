// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

/**
 * The X50 family's motion compensation, colour gamut, AI contrast, super resolution and rainbow reduction rows (stock
 * newsettings PictureViewModel / PictureRepository / PictureUtils of the X50 v1.2.64 and the RS30 v1.1.42,
 * stock analysis): one method per vendor call, the values and their order are
 * PictureSequences'. Gmpf sends them only where ModelMenu names the row (ModelMenu.extras) and refuses them elsewhere.
 */
public interface PictureHal {
    /** The window / source argument stock sends with every GmTvManager picture call here (eWindow 0). */
    int WINDOW = 0;
    /** GmTvManager 31 setMemcLevel(0, level): off 0, weak 1, medium 2, strong 3 (4, the original frame, is 160 instead). */
    int MEMC_OFF = 0;
    int MEMC_MAX = 3;
    /** GmTvManager 157 / DisplayManager 203: a switch is on only when the getter reads 1 (stock postValue(x == 1)). */
    int ON = 1;
    /** GmTvManager 121 getAisrType: off 0, and -1 the stock switch shows off too (PictureSequences.superResOn). */
    int AISR_OFF = 0;
    int AISR_NONE = -1;
    /**
     * DisplayManager 102 switchDispColorSpace: the stock picture_gamut_athenaultra values, in its list order (the X50
     * picture_gamut_diana map has the same values without Adobe RGB 7).
     */
    int GAMUT_NATIVE = 4;
    int GAMUT_BT2020 = 1;
    int GAMUT_P3 = 2;
    int GAMUT_BT709 = 3;
    int GAMUT_ADOBE = 7;
    /** DisplayManager 103 getDispColorSpace(source, ...): 0 = no HDMI input on screen, else its port 1..3. */
    int SOURCE_NONE = 0;
    int SOURCE_MAX = 3;
    /**
     * DisplayManager 103 getDispColorSpace(..., pictureMode): the mode GmTvManager 34 reads, one of the stock picture mode
     * ids (newsettings v1.1.42 res/raw/picture.json image_mode nodes 0..41, GmDisplayManager EN_PICTURE_MODE 0..31).
     */
    int PICTURE_MODE_MIN = 0;
    int PICTURE_MODE_MAX = 41;

    /** GmTvManager 32 getMemcLevel(0). */
    int memcLevel() throws Exception;

    /** GmTvManager 31 setMemcLevel(0, level), level MEMC_OFF..MEMC_MAX only. */
    boolean memcLevelSet(int level) throws Exception;

    /** GmTvManager 161 getFDBoostStatus(0): 1 = the original frame mode (stock motion compensation 4). */
    int fdBoost() throws Exception;

    /** GmTvManager 160 toggleFDBoost(0, 0): before every motion compensation level 0..3. */
    boolean fdBoostOff() throws Exception;

    /** GmTvManager 160 toggleFDBoost(0, 1): the original frame (motion compensation 4), behind its stock mutex. */
    boolean fdBoostOn() throws Exception;

    /**
     * This unit's original frame needs the stock timing step (RealCinema.timingStep of the boot model: its stock motion
     * row has the original frame and its feature real_cinema_mode is off, the TITAN v1.2.99). Read once, no vendor call.
     */
    boolean originalTimingStep();

    /**
     * DisplayManager 49 setOutputTiming(6) (PictureSequences.TIMING_DEFAULT), the stock timing step after 160(0, 1); only
     * where {@link #originalTimingStep} (Gmpf refuses it anywhere else). False = the vendor refused it.
     */
    boolean outputTimingDefault() throws Exception;

    /** GmTvManager 132 getImaxType(): read only after a refused timing step, for the stock toast. */
    int imaxType() throws Exception;

    /**
     * DisplayManager 57 getOutputTimingInfo: user_timing_idx (PictureSequences.TIMING_120 = Ultra 120 Hz), read as stock
     * isHighFrameRateOn reads it, whatever the boolean says; Gmpf has one read for this and ThreeDHal.userTiming.
     */
    int userTiming() throws Exception;

    /** DisplayManager 24 getCurrent3DFormat(): PictureSequences.FORMAT_2D outside 3D; one Gmpf read with ThreeDHal.format3d. */
    int format3d() throws Exception;

    /** GmTvManager 157 getAIContrastStatus(0). */
    int aiContrast() throws Exception;

    /** GmTvManager 156 toggleAIContrast(0, on ? 1 : 0). */
    boolean aiContrastSet(boolean on) throws Exception;

    /** DisplayManager 203 getRainbowReductionStatus(). */
    int antiRbe() throws Exception;

    /** DisplayManager 205 setRainbowReductionStatus(on ? 1 : 0). */
    boolean antiRbeSet(boolean on) throws Exception;

    /** Rainbow reduction mode standard (stock picture_anti_rbe_mode_standard "other": 0). */
    int RBE_STANDARD = 0;
    /** Rainbow reduction mode enhanced (stock picture_anti_rbe_mode_enhanced "other": 1). */
    int RBE_ENHANCED = 1;

    /** DisplayManager 204 getRainbowReductionLevel(): the mode, RBE_STANDARD or RBE_ENHANCED. */
    int antiRbeMode() throws Exception;

    /** DisplayManager 206 setRainbowReductionLevel(mode): RBE_STANDARD or RBE_ENHANCED only (anything else throws). */
    boolean antiRbeModeSet(int mode) throws Exception;

    /** DisplayManager 103 getDispColorSpace(source, pictureMode). */
    int gamut(int source, int pictureMode) throws Exception;

    /** DisplayManager 102 switchDispColorSpace(value), one of the five GAMUT_ values only (the model's own: ModelMenu). */
    int gamutSet(int value) throws Exception;

    /** GmTvManager 121 getAisrType() (the game menu reads the same call, core GameHal). */
    int aisr() throws Exception;

    /** GmTvManager 120 setAisrType(on ? 1 : 0). */
    boolean aisrSet(boolean on) throws Exception;

    /** GmTvManager 34 getPictureMode(0) (Hal.pictureMode, the argument of 103 and the office mode rule). */
    int pictureMode() throws Exception;
}
