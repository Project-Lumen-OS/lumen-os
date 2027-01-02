// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.menu.ElderColorRule;

/**
 * The vendor calls of the stock's picture settings, one method for one call with the values of the stock. Their order is in {@link PicturePageSequences},
 * {@link PictureSequences} and {@link ProPictureSequences}. The client sends the calls of a row only where the model has it. Plain Java.
 */
public interface PictureHal extends ElderColorRule.Port {
    // ------------------------------------------------------------------ the first page: light, iris, picture mode, dynamic black and contrast

    /** GmTvManager picture items: stock XgimiService MtkVideo / XgimiVideo send (0, value); newsettings range 0..100. */
    int PICTURE_SOURCE = 0;
    enum Item { BRIGHTNESS, CONTRAST, SATURATION, SHARPNESS }
    int PICTURE_MIN = 0;
    int PICTURE_MAX = 100;
    /** DisplayManager 6 / 7: the light source level of stock brightness_adjustment_progress (1..10). */
    int LIGHT_MIN = 1;
    int LIGHT_MAX = 10;

    static boolean isLight(int level) { return level >= LIGHT_MIN && level <= LIGHT_MAX; }

    static boolean isPicture(int value) { return value >= PICTURE_MIN && value <= PICTURE_MAX; }

    /** What stock BrightnessManager.getLedLevel shows while the boost is on. */
    int LIGHT_BOOST = 11;
    /** DisplayManager 152 getLensDispMode(): 1 = brightness boost (stock BrightnessManager.isBoostMode). */
    int LENS_DISP_BOOST = 1;
    /** DisplayManager 151 setLensDispMode: 0 leaves the Boost (stock BrightnessCell.exitBoostMode). */
    int LENS_DISP_NORMAL = 0;
    /** DisplayManager 7 getDlpLumensLevel(). */
    int lightLevel() throws Exception;

    /**
     * DisplayManager 6 setDlpLumensLevel((byte) level), level LIGHT_MIN..LIGHT_MAX, or LIGHT_BOOST as the Boost step
     * (BoostRows) on a model with the Boost; anything else throws.
     */
    void lightLevelSet(int level) throws Exception;

    /** DisplayManager 152 getLensDispMode(). */
    int lensDispMode() throws Exception;

    /** DisplayManager 192 getVibrantHDRXCoeff(): the dynamic black level tuning as the vendor keeps it. */
    double blackTuning() throws Exception;

    /** DisplayManager 193 setVibrantHDRXCoeff(value), one of the slider only (DynamicBlack.isVendor). */
    boolean blackTuningSet(double value) throws Exception;

    int pictureGet(Item item) throws Exception;

    boolean pictureSet(Item item, int value) throws Exception;

    /** The levels of the dynamic black: 1 and 3 on its page (dynamic_black_level, XGIMI v1.3.38), all three in the row of four steps. */
    int DYNAMIC_BLACK_LOW = 1, DYNAMIC_BLACK_MEDIUM = 2, DYNAMIC_BLACK_HIGH = 3;

    /** DisplayManager 175 getDynamicBlackLevel (v1.3.38): stock shows high for 3, low for anything else. */
    int dynamicBlackLevel() throws Exception;

    /** DisplayManager 173 setDynamicBlackLevel(1 | 3) (v1.3.38): stock PictureViewModel.postArrowAbout. */
    boolean dynamicBlackLevelSet(int level) throws Exception;

    /** DisplayManager 174 getDynamicBlackType: stock shows the switch on only when it reads 1. */
    int dynamicBlack() throws Exception;

    /** DisplayManager 172 setDynamicBlackType(on ? 1 : 0): stock PictureViewModel, switch image_dynamic_black_bit_enhancement. */
    boolean dynamicBlackSet(boolean on) throws Exception;

    /** GmTvManager 114 getTvDynamicContrastEnable(0). */
    boolean dynamicContrast() throws Exception;

    /** GmTvManager 113 setTvDynamicContrastEnable(0, on): stock PictureViewModel, switch image_mode_custom_dynamic_contrast. */
    boolean dynamicContrastSet(boolean on) throws Exception;

    /** GmTvManager 34 getPictureMode(0) (stock XgimiService MtkVideo.getPictureMode). */
    int pictureMode() throws Exception;

    /** GmTvManager 33 setPictureMode(0, id), id one of the model's ModelMenu modes (stock MtkVideo.setPictureMode). */
    boolean pictureModeSet(int id) throws Exception;

    /**
     * No vendor call here: right after this app's own 33, the stock AI picture quality takes the vendor event of that
     * write at once (Gmpf: AiScenes, the AI scene 16 over AI 10; host fakes record it).
     */
    default void pictureModeWritten(int id) { }

    /** GmTvManager 200 GetIrisLevel() (vendor GetApertureFNum). */
    int irisLevel() throws Exception;

    /** GmTvManager 199 SetIrisLevel(level), level one of MenuTokens.IRIS only (anything else throws). */
    void irisLevelSet(int level) throws Exception;

    // ------------------------------------------------------------------ motion, gamut, AI contrast, super resolution, rainbow reduction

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
     * DisplayManager 103 getDispColorSpace(..., pictureMode): the mode GmTvManager 34 reads, as the stock passes it on: one of the
     * stock picture mode ids (newsettings v1.1.42 res/raw/picture.json image_mode nodes 0..41, GmDisplayManager EN_PICTURE_MODE
     * 0..31) or a mode that the user has made, which gets an id of 51..60 from the vendor (libxgimi, TITAN v1.3.38).
     */
    int PICTURE_MODE_MIN = 0;
    int PICTURE_MODE_MAX = 60;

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
     * isHighFrameRateOn reads it, whatever the boolean says; one read, Gmpf.userTiming, for this and for 3D.
     */
    int userTiming() throws Exception;

    /** DisplayManager 24 getCurrent3DFormat(): PictureSequences.FORMAT_2D outside 3D; one read, Gmpf.format3d, for this and for 3D. */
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

    // ------------------------------------------------------------------ the professional page

    /** DisplayManager 5 getDlpLumensMode(): the light-source mode the colour temperature row shows. */
    int lightMode() throws Exception;

    /** DisplayManager 4 setDlpLumensMode((byte) mode), one of ProPictureSequences.COLOR_TEMP_MODES only. */
    void lightModeSet(int mode) throws Exception;

    /** GmTvManager 30 get3DNR(0): the noise reduction level. */
    int noise() throws Exception;

    /** GmTvManager 29 set3DNR(0, level), level 0..4. */
    boolean noiseSet(int level) throws Exception;

    /** GmTvManager 49 getUcdLevel(0): the local contrast level. */
    int localContrast() throws Exception;

    /** GmTvManager 45 setUcdLevel(0, level), level 0..3. */
    boolean localContrastSet(int level) throws Exception;

    /** GmTvManager 78 getHdrType(): the kind of content on screen (ProPictureSequences.HDR_*). */
    int hdrType() throws Exception;

    /** GmTvManager 163 getExtDecInfo("format&isimax"): 1 while IMAX Enhanced content plays (stock isPlayingImaxEnhanced). */
    int imaxContent() throws Exception;

    /** GmTvManager 116 getTvGammaLevel(0). */
    int gamma() throws Exception;

    /** GmTvManager 115 setTvGammaLevel(0, level), level 0..8 or 10..12. */
    boolean gammaSet(int level) throws Exception;

    /** GmTvManager 112 getHsyPictureModeEnable(0). */
    boolean colorOpt() throws Exception;

    /** GmTvManager 119 setHsyPictureModeEnable(0, on). */
    boolean colorOptSet(boolean on) throws Exception;

    /** GmTvManager 175 GetHDRDyToneMappingStatus(0). */
    int hdrMapping() throws Exception;

    /** GmTvManager 174 ToggleHDRDyToneMapping(0, on ? 1 : 0). */
    boolean hdrMappingSet(boolean on) throws Exception;

    /** GmTvManager 164 ResetPictureToDefault(0, mode, paramClass): (0, 1), (0, 2) or (-8, 0) only. */
    boolean pictureReset(int mode, int paramClass) throws Exception;

    // ------------------------------------------------------------------ the user's own picture modes (stock CustomizeDataManager)

    /** CreateNewCustomImageMode(-1): a user mode from the mode in use, its id (-1 = none). */
    int customCreate() throws Exception;

    /** DeleteCustomImageMode(id): 1 = deleted. */
    int customDelete(int id) throws Exception;

    /** GetCustomImageModeMapping(id): the stock mode the user mode is based on. */
    int customBase(int id) throws Exception;

    /** SwitchCustomImageModeMapping(id, base). */
    int customBaseSet(int id, int base) throws Exception;

    /** setPictureMode(0, id) of a user mode (never a stock id of this model). */
    boolean customSelect(int id) throws Exception;
}
