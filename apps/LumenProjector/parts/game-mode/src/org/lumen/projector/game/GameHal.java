// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * The vendor's calls of the game mode and the game menu, one to one, on the HAL thread. One adapter per interface to the
 * hardware: GmpfGameHal (HIDL and AIDL gmpf), Gmpf (MT9681), Play6GameHal. What a family has beside the first calls is in its
 * {@link GameSteps}; a call that it does not have is never made, and throws. The order of the calls is in
 * {@link GameSwitch} and {@link GameWrites}.
 */
public interface GameHal {
    // ------------------------------------------------------------------ every projector with a game mode
    /** getCurrentInputSource: the HDMI port on the window (1 ..), 0 for the apps. */
    int currentInputSource() throws Exception;

    /** getGameModeOption: the speed of the input on the window, GameState.BASIC .. TOP. */
    int gameOption() throws Exception;

    boolean gameOptionSet(int option) throws Exception;

    /** getGameModeProp {state, type, option}, for {@link GameState} alone. */
    int[] gameProp() throws Exception;

    /**
     * getGameModeProp for the speed that getGameModeOption reads; null when the two do not fit, because they are of different inputs or
     * moments, or when there is no speed.
     */
    default GameState gameNow() throws Exception {
        int option = gameOption();
        return option < 0 ? null : GameState.of(gameProp(), option);
    }

    /** setGameModeState: the game mode runs or not. */
    boolean gameStateSet(boolean on) throws Exception;

    /** setGameModeType: Auto, else Manual. */
    boolean gameTypeSet(boolean auto) throws Exception;

    /** The row Game mode of the stock does not take Auto now. */
    default boolean refusesAuto() throws Exception { return false; }

    // ------------------------------------------------------------------ before Lumen starts the game mode by itself
    /** The link of the input on the window; null: not looked at on this family. */
    default GameLink link() throws Exception { return null; }

    /** 3D is on, also as 2D: the vendor has no game mode then. */
    default boolean stereo() throws Exception { return false; }

    /** getOutputTimingInfo: Ultra 120 Hz is on. The vendor turns it off with a game mode; null: this family has none. */
    default Boolean ultra120() throws Exception { return null; }

    /** setOutputTiming: Ultra 120 Hz on. */
    default boolean ultra120On() throws Exception { throw none("setOutputTiming"); }

    // ------------------------------------------------------------------ the speed
    /** setIChipReset: the picture back to its full frame, which top speed needs. */
    default void cornerReset() throws Exception { throw none("setIChipReset"); }

    /** The keystone is the full frame; null: this family cannot tell. */
    default Boolean fullFrame() throws Exception { return null; }

    // ------------------------------------------------------------------ the signal
    /** getAllmEnableState: the game mode follows the signal of the source, else the device; false while the type is not Auto. */
    default boolean allm() throws Exception { throw none("getAllmEnableState"); }

    default boolean allmSet(boolean on) throws Exception { throw none("setAllmEnable"); }

    /** getAllmStatus: the source on {@code port} asks for the game mode now. */
    default boolean allmStatus(int port) throws Exception { throw none("getAllmStatus"); }

    /** {width, height, 1/100 Hz} of the HDMI picture, null without a plausible one. */
    default int[] signal() throws Exception { return null; }

    /** getHdrType: 0 SDR, 1 HDR10, 2 Dolby Vision, 4 HLG, 5 HDR10+, 6 HDR Vivid. */
    default int hdrType() throws Exception { throw none("getHdrType"); }

    /** getDispOutputFps: the frame rate of the panel while VRR runs. */
    default int outputFps() throws Exception { throw none("getDispOutputFps"); }

    // ------------------------------------------------------------------ the items, port 1 ..
    /** getVRREnableState: 0, 1; -1 is off. */
    default int vrr(int port) throws Exception { throw none("getVRREnableState"); }

    default int vrrSet(boolean on, int port) throws Exception { throw none("setVRRModeEnable"); }

    /** getGamePictureMode: 0 .. 4; -1 is standard. */
    default int gamePicture(int port) throws Exception { throw none("getGamePictureMode"); }

    default int gamePictureSet(int style, int port) throws Exception { throw none("setGamePictureMode"); }

    default boolean darkBoost(int style, int port) throws Exception { throw none("getDarkBoostState"); }

    default int darkBoostSet(boolean on, int style, int port) throws Exception { throw none("setDarkBoostOnoff"); }

    /** getAisrType: super resolution, 0 or 1. */
    default int aisr() throws Exception { throw none("getAisrType"); }

    default boolean aisrSet(boolean on) throws Exception { throw none("setAisrType"); }

    /** getGamingSoundEffectMode: 190 .. 194; 0 is off. */
    default int gameSound() throws Exception { throw none("getGamingSoundEffectMode"); }

    default boolean gameSoundSet(int mode) throws Exception { throw none("setGamingSoundEffectMode"); }

    /** GetHDRDyToneMappingStatus: 1 on, 0 off. */
    default int hdrMapping() throws Exception { throw none("GetHDRDyToneMappingStatus"); }

    default boolean hdrMappingSet(boolean on) throws Exception { throw none("ToggleHDRDyToneMapping"); }

    default boolean hgig() throws Exception { throw none("getHGiGMode"); }

    default boolean hgigSet(boolean on) throws Exception { throw none("setHGiGMode"); }

    /** getDispColorSpace of the HDMI port with the picture mode on the screen; -1 for a picture mode that no stock list has. */
    default int colorSpace(int port) throws Exception { throw none("getDispColorSpace"); }

    default int gamutSet(int value) throws Exception { throw none("switchDispColorSpace"); }

    default boolean freeSync() throws Exception { throw none("getAmdFreeSyncState"); }

    default boolean freeSyncSet(boolean on) throws Exception { throw none("setAmdFreeSyncState"); }

    /** getAspectRatio: 0 4:3, 1 16:9, 2 auto, 4 original, 5 21:9, 6 32:9. */
    default int aspect() throws Exception { throw none("getAspectRatio"); }

    /** setAspectRatio with a value of the game menu. */
    default boolean aspectGameSet(int value) throws Exception { throw none("setAspectRatio"); }

    // ------------------------------------------------------------------ what a style moves beside the picture
    /** getTvDynamicContrastEnable: the user's switch as the vendor keeps it, whatever the hardware does. */
    default boolean dynamicContrast() throws Exception { throw none("getTvDynamicContrastEnable"); }

    default boolean dynamicContrastSet(boolean on) throws Exception { throw none("setTvDynamicContrastEnable"); }

    /** getAIContrastStatus and toggleAIContrast, which the vendor moves with its tone mapping: 1 on. */
    default int aiContrast() throws Exception { throw none("getAIContrastStatus"); }

    default boolean aiContrastSet(boolean on) throws Exception { throw none("toggleAIContrast"); }

    /** The values of the picture settings that a style and a reset move behind their rows. */
    default PictureValues picture() throws Exception { throw none("getBrightness"); }

    // ------------------------------------------------------------------ the screen shift
    /** getDisplayArea {left, top, width, height} in lines of the panel, null when the vendor says no. */
    default int[] displayArea() throws Exception { throw none("getDisplayArea"); }

    default boolean displayAreaSet(int left, int top, int width, int height) throws Exception { throw none("setDisplayArea"); }

    /** restoreWinByAspRatio: the frame of an aspect ratio back. */
    default boolean restoreWin(int aspect) throws Exception { throw none("restoreWinByAspRatio"); }

    /** getOutputTimingInfo: the lines of the panel. */
    default int panelHeight() throws Exception { throw none("getOutputTimingInfo"); }

    static UnsupportedOperationException none(String call) {
        return new UnsupportedOperationException(call + " is no call of this projector: nothing sent");
    }
}
