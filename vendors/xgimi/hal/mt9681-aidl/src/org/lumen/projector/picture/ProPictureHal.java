// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.menu.ElderColorRule;

/**
 * The X50 family's stock picture rows beyond the light level and the picture sliders (newsettings v1.1.42
 * PictureViewModel / PictureRepository / BrightnessRepository / MoreManager, stock analysis): one
 * method per vendor call, the values and their order are ProPictureSequences'. Gmpf sends them only where ModelMenu
 * names the row and refuses them elsewhere. Every GmTvManager call here takes the window 0 first, as stock sends it.
 */
public interface ProPictureHal extends ElderColorRule.Port {
    /** The window argument of the GmTvManager picture calls (stock eWindow 0). */
    int WINDOW = 0;
    /** A getter that reports a switch on reads 1 (stock postValue(x == 1)). */
    int ON = 1;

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
}
