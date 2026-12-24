// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * X50 ONLY: the vendor calls of the stock X50 game menu (xhplayer GameModeApi / OtherViewModel / FpsCell), implemented
 * by {@link Gmpf}, faked by test/GameTest. Plain Java, no Android type. Public because the shared game menu's adapter
 * (org.lumen.projector.panel.X50GameIo, in the module's package) drives it through {@link GameSequences} on the lumen-hal
 * thread ({@link GameBridge}). Stock caller of every method, with file and line: stock analysis;
 * each is a row of devices/g0111/research/allowed_lumenprojector.tsv with its argument range.
 */
public interface GameHal {
    /** The stock "src" argument: xhplayer TV.inputToInt maps HDMI1..3TVINPUTSERVICE to 1..3 (the X50 has three). */
    int SOURCE_MIN = 1;
    int SOURCE_MAX = 3;
    /** GmTvManager 147 / 148 game picture: stock PICTURE_MODE balance 0, FPS 1, RPG 2, RTS 3, sport 4. */
    int PICTURE_MIN = 0;
    int PICTURE_MAX = 4;
    /**
     * GmAudioManager 75 / 76 game sound: stock GAME_SOUND_EFFECT off 190, surround 191, story 192, clarity 193, balance
     * 194 (the getter's 0 reads as off). Lumen sends all five, as the stock X50 menu (BaseConfigKt GAME_SOUND_EFFECT,
     * OtherFactory -> OtherViewModel.setGameSoundEffect), the X50 profiles' game_menu.sound.
     */
    int SOUND_OFF = 190;
    int SOUND_SEND_MAX = 194;
    int SOUND_READ_MAX = 194;
    /** GmTvManager 120 / 121 AISR (game super resolution): stock setAisrType(isOpen ? 1 : 0), on = getAisrType() == 1. */
    int AISR_OFF = 0;
    int AISR_ON = 1;

    /** GmTvManager 4 getCurrentInputSource: the input on screen (HDMI 1..3). */
    int currentInputSource() throws Exception;

    /** DisplayManager 77 getGameModeOption: 0 basic, 1 basic + HFR, 2 top speed + HFR, 3 top speed. */
    int gameOption() throws Exception;

    /** DisplayManager 76 setGameModeOption (0..3). */
    boolean gameOptionSet(int option) throws Exception;

    /** DisplayManager 148 getGameModeProp: {state, type, option}; state 0 = game mode runs. */
    int[] gameProp() throws Exception;

    /** GmTvManager 146 getVRREnableState(src): 0 / 1, -1 read as 0 (stock getVrrState). */
    int vrr(int source) throws Exception;

    /** GmTvManager 145 setVRRModeEnable(on ? 1 : 0, src). */
    int vrrSet(boolean on, int source) throws Exception;

    /** GmTvManager 148 getGamePictureMode(src): 0..4, -1 read as 0 (stock getPictureMode). */
    int gamePicture(int source) throws Exception;

    /** GmTvManager 147 setGamePictureMode(mode 0..4, src). */
    int gamePictureSet(int mode, int source) throws Exception;

    /** GmTvManager 114 getTvDynamicContrastEnable: the user's switch as the vendor keeps it, whatever the hardware does. */
    boolean dynamicContrast() throws Exception;

    /** GmTvManager 113 setTvDynamicContrastEnable(on). */
    boolean dynamicContrastSet(boolean on) throws Exception;

    /** GmTvManager 150 getDarkBoostState(game picture, src). */
    boolean darkBoost(int picture, int source) throws Exception;

    /** GmTvManager 149 setDarkBoostOnoff(on, game picture, src). */
    int darkBoostSet(boolean on, int picture, int source) throws Exception;

    /** GmTvManager 121 getAisrType. */
    int aisr() throws Exception;

    /** GmTvManager 120 setAisrType(on ? 1 : 0). */
    boolean aisrSet(boolean on) throws Exception;

    /** GmAudioManager 76 getGamingSoundEffectMode. */
    int gameSound() throws Exception;

    /** GmAudioManager 75 setGamingSoundEffectMode (190..194). */
    boolean gameSoundSet(int mode) throws Exception;

    /**
     * GmTvManager 122 getVideoInfo(out stVideoInfo): {ok (1 / 0), width, height, frameRate (1/100 Hz), bHdmiOrDvi,
     * videoType}, null when the vendor returned no struct.
     */
    int[] videoInfo() throws Exception;

    /** DisplayManager 179 getDispOutputFps: the output frame rate while VRR runs (stock FpsCell). */
    int outputFps() throws Exception;

    // ---- HDR item (stock xhplayer HDR_SETTINGS of the X50 list getDianaConfigListV2, OtherViewModel.setHdrMode /
    //      getCurrentHdrMode; offered by MutexManager only while PictureUtils.isPlayingHDR10: getHdrType() == 1)

    /** GmTvManager 78 getHdrType: SDR 0, HDR10 1, Dolby Vision 2, HLG 4, HDR10+ 5, HDR Vivid 6. */
    int hdrType() throws Exception;

    /** GmTvManager 175 GetHDRDyToneMappingStatus(0): 1 = dynamic tone mapping on. */
    int hdrMapping() throws Exception;

    /** GmTvManager 157 getAIContrastStatus(0): 1 = on (the user's option Same contrast and DBLE everywhere, PictureHolds). */
    int aiContrast() throws Exception;

    /** GmTvManager 156 toggleAIContrast(0, on ? 1 : 0). */
    boolean aiContrastSet(boolean on) throws Exception;

    /** GmTvManager 174 ToggleHDRDyToneMapping(0, on ? 1 : 0). */
    boolean hdrMappingSet(boolean on) throws Exception;

    /** GmTvManager 192 getHGiGMode. */
    boolean hgig() throws Exception;

    /** GmTvManager 191 setHGiGMode(on). */
    boolean hgigSet(boolean on) throws Exception;

    // ---- colour space item (stock xhplayer COLOR_SPACE_V2 / COLOR_SPACE, OtherViewModel.setColorSpace /
    //      getDisplayColorSpace: the picture page's gamut calls, PictureHal)

    /** GmTvManager 34 the picture mode id (stock GmDisplayManager.getPictureMode). */
    int pictureMode() throws Exception;

    /** DisplayManager 103 getDispColorSpace(source 0..3, picture mode): the PictureHal.GAMUT_ value. */
    int gamut(int source, int pictureMode) throws Exception;

    /** DisplayManager 102 switchDispColorSpace(value), a PictureHal.GAMUT_ value. */
    int gamutSet(int value) throws Exception;

    // ---- AMD FreeSync Premium item (stock xhplayer AMD_FREE_SYNC_PREMIUM, OtherViewModel.setAmdFreeSync)

    /** GmTvManager 173 getAmdFreeSyncState. */
    boolean freeSync() throws Exception;

    /** GmTvManager 172 setAmdFreeSyncState(on). */
    boolean freeSyncSet(boolean on) throws Exception;

    // ---- aspect ratio item (stock xhplayer PICTURE_ASPECT_RATIO: GmDisplayManager.setVideoRatioCommon ->
    //      MstPictureManager.setZoomMode(getVideoRatioFromCommonVal) = TV 35 on GMPF2: auto 2, 16:9 1, 21:9 5, 32:9 6)

    /** GmTvManager 36 getAspectRatio. */
    int aspect() throws Exception;

    /** GmTvManager 35 setAspectRatio(value) for the game menu: auto 2, 16:9 1, 21:9 5, 32:9 6 only. */
    boolean aspectGameSet(int value) throws Exception;

    // ---- screen shift item (stock xhplayer SCREEN_OFFSET: ScreenOffsetDialog over the 21:9 / 32:9 picture)
    /** GmTvManager 151 getDisplayArea: {left, top, width, height} in panel pixels, null when it answered false. */
    int[] displayArea() throws Exception;

    /** GmTvManager 41 setDisplayArea(left, top, width, height). */
    boolean displayAreaSet(int left, int top, int width, int height) throws Exception;

    /** GmTvManager 171 restoreWinByAspRatio(the 36 value): the frame of the aspect ratio back. */
    boolean restoreWin(int ratio) throws Exception;

    /** DisplayManager 57 getOutputTimingInfo disp_height: the panel lines (stock vOffset = 1080f / it). */
    int panelHeight() throws Exception;
}
