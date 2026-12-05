// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The X50 family's stock colour and screen pages (rs30-parity-picture2, newsettings v1.1.42 PictureViewModel,
 * ~/lumen-build-tmp/rs30-parity/picture2/SPEC.md): the 2-point and 11-point white balance, the colour correction, the HDR
 * and Dolby Vision screen, the auto mode switch and the style filter's original cube. One method per vendor call; the
 * values, their order and the stock rules are ColorSequences', the parcel layouts GmpfParcels'. Gmpf sends them only
 * where ModelMenu names the row. Every GmTvManager call that takes a window gets 0, as stock sends it.
 */
interface ColorHal {
    /** The window argument of the GmTvManager calls here (stock eWindow 0). */
    int WINDOW = 0;

    /** GmTvManager 18 / 20 / 22 / 24 / 26 / 28 getColorTemp{Red,Green,Blue}{Gain,Offset}(0), item = ColorSequences.WB2_ROWS index. */
    int wb2(int item) throws Exception;

    /** GmTvManager 17 / 19 / 21 / 23 / 25 / 27 setColorTemp...(0, value), value 0..100. */
    boolean wb2Set(int item, int value) throws Exception;

    /** GmTvManager 166 getOneOfMultiPointWB(level): {red, green, blue} of that grey level, null when not filled. */
    int[] wbPoint(int level) throws Exception;

    /** GmTvManager 165 setOneOfMultiPointWB(level, {level, red, green, blue}). */
    boolean wbPointSet(int level, int red, int green, int blue) throws Exception;

    /** GmTvManager 118 getHsyColorModel(0, type): the seven colours' values of one type, null when not filled. */
    byte[] hsy(int type) throws Exception;

    /** GmTvManager 117 setHsyColorModel(0, type, values), seven values 0..100. */
    boolean hsySet(int type, byte[] values) throws Exception;

    /** GmTvManager 164 ResetPictureToDefault(0, 0, paramClass): one of ColorSequences.RESET_* only. */
    boolean colorReset(int paramClass) throws Exception;

    /** GmTvManager 78 getHdrType(): the content kind (ProPictureSequences.HDR_*, ColorSequences.HDR_DOLBY). */
    int hdrType() throws Exception;

    /** GmTvManager 186 GetScreenMetaData: {gain, size} the HDR tone mapping assumes, null when not filled. */
    int[] screen() throws Exception;

    /** GmTvManager 185 SetScreenMetaData(0, 0, gain, size, 0, 0, 54 zero bytes). */
    int screenSet(int gain, int size) throws Exception;

    /** GmTvManager 76 getDolbyVisionTmaxSize(). */
    int dvSize() throws Exception;

    /** GmTvManager 77 getDolbyVisionTmaxGain(). */
    int dvGain() throws Exception;

    /** GmTvManager 73 setDolbyVisionTmax(gain, size). */
    boolean dvSet(int gain, int size) throws Exception;

    /** GmTvManager 75 getDolbyVisionPicMode(): ColorSequences.DV_MODE_* (0 Dolby Vision Bright, 1 Dolby Vision Dark). */
    int dvMode() throws Exception;

    /** GmTvManager 74 setDolbyVisionPicMode(mode): ColorSequences.DV_MODE_* only. */
    boolean dvModeSet(int mode) throws Exception;

    /** GmTvManager 163 getExtDecInfo("function&amp;auto_switcher"): 1 while the auto mode switch is on. */
    int autoSwitch() throws Exception;

    /** GmTvManager 162 toggleAutoMode(0, on). */
    boolean autoSwitchSet(boolean on) throws Exception;

    /** GmTvManager 155 getCustomized3DLut(): the cube file in use. */
    String lut() throws Exception;

    /** GmTvManager 154 setCustomized3DLut(the model's own original cube, ColorSequences.lutOriginal), nothing else. */
    boolean lutOriginalSet() throws Exception;
}
