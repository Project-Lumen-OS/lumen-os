// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

/**
 * The vendor calls of the first page of the stock's picture settings: the light level with the Boost read and the iris, the picture mode, its four levels, the
 * dynamic black and the dynamic contrast. One method for one call with the values of the stock, and their order in {@link PicturePageSequences}. Plain Java.
 */
public interface PicturePageHal {
    /** GmTvManager picture items: stock XgimiService MtkVideo / XgimiVideo send (0, value); newsettings range 0..100. */
    int PICTURE_SOURCE = 0;
    int PICTURE_MIN = 0;
    int PICTURE_MAX = 100;
    /** DisplayManager 6 / 7: the light source level of stock brightness_adjustment_progress (1..10). */
    int LIGHT_MIN = 1;
    int LIGHT_MAX = 10;
    /** What stock BrightnessManager.getLedLevel shows while the boost is on. */
    int LIGHT_BOOST = 11;
    /** DisplayManager 152 getLensDispMode(): 1 = brightness boost (stock BrightnessManager.isBoostMode). */
    int LENS_DISP_BOOST = 1;
    /** DisplayManager 151 setLensDispMode: 0 leaves the Boost (stock BrightnessCell.exitBoostMode). */
    int LENS_DISP_NORMAL = 0;
    /**
     * The stock dynamic black level tuning (VibrantCorrectDialog): steps -40..40 of the two-way slider, the vendor
     * value is the step / 2000 (setVibrantHDRXCoeff -0.02..0.02), 0 in the middle.
     */
    int BLACK_TUNING_MIN = -40;
    int BLACK_TUNING_MAX = 40;
    double BLACK_TUNING_SCALE = 2000.0;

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

    /** DisplayManager 193 setVibrantHDRXCoeff(value), value within +-BLACK_TUNING_MAX / BLACK_TUNING_SCALE only. */
    boolean blackTuningSet(double value) throws Exception;

    int pictureGet(PictureItem item) throws Exception;

    boolean pictureSet(PictureItem item, int value) throws Exception;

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

    /** GmTvManager 199 SetIrisLevel(level), level one of PicturePageSequences.IRIS_LEVELS only (anything else throws). */
    void irisLevelSet(int level) throws Exception;
}
