// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The vendor calls of the stock 3D of the X50 family (X50 Ultra, Ultra Max, RS30, TITAN), implemented by {@link Gmpf},
 * faked by test/threed. Plain Java, no Android type. Stock caller of each: newsettings PictureRepository.setImage3D
 * (the refusal list), PictureManager.set3dMode / get3dMode, through GmDisplayManager and the gmuiapi V3DisplayManager;
 * every one is a row of devices/g0111/research/allowed_lumenprojector.tsv with its argument range.
 */
interface ThreeDHal {
    /** DisplayManager 22 / 23 argument and 24 answer: stock tree node "other" values. */
    int FORMAT_OFF = 1, FORMAT_SBS = 2, FORMAT_TB = 3, FORMAT_FRAME_PACKING = 4;
    /** getOutputTimingInfo user_timing_idx of the projector's high frame rate output (stock isHighFrameRateOn). */
    int TIMING_HIGH_FPS = 4;
    /** getHdmiInfo u32FrameRate (1/100 Hz) above which stock says the HDMI signal is 120 Hz (isHDMI120Hz). */
    int HDMI_120_CENTI = 9500;
    /** getHdrType of an SDR signal. */
    int HDR_SDR = 0;

    /** DisplayManager 22 enable3D(format): 1 off, 2 side by side, 3 top and bottom, 4 frame packing. */
    boolean enable3d(int format) throws Exception;

    /** DisplayManager 23 enable3DTo2D(format): 2 side by side or 3 top and bottom, one eye's picture. */
    boolean enable3dTo2d(int format) throws Exception;

    /** DisplayManager 24 getCurrent3DFormat. */
    int format3d() throws Exception;

    /** DisplayManager 25 is3DTo2DEnabled. */
    boolean to2d() throws Exception;

    /** DisplayManager 10 isVideoPlaying (the hardware video path). */
    boolean videoPlaying() throws Exception;

    /** DisplayManager 48 is3DFormatSupported(0): stock isSupport3DIn4K. */
    boolean format3dSupported() throws Exception;

    /** DisplayManager 57 getOutputTimingInfo: user_timing_idx. */
    int userTiming() throws Exception;

    /** GmTvManager 78 getHdrType of the signal on screen (0 SDR). */
    int hdrType() throws Exception;

    /** GmTvManager 38 getHdmiInfo: u32FrameRate in 1/100 Hz (HDMI inputs only). */
    int hdmiFrameRate() throws Exception;

    /** GmTvManager 4 getCurrentInputSource. */
    int currentInputSource() throws Exception;

    /** GmTvManager 34 getPictureMode(0). */
    int pictureMode() throws Exception;

    /** DisplayManager 148 getGameModeProp: {state, type, option}; state 0 = game mode runs. */
    int[] gameProp() throws Exception;
}
