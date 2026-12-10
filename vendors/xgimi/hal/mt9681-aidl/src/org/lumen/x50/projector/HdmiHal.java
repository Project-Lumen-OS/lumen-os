// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hdmi.EdidModes;

/**
 * The HDMI and sound calls of the X50 vendor HAL (implemented by {@link Gmpf}, faked by test/HdmiAudioTest). Plain Java,
 * no Android type. Every method is one stock X50 call with stock values; the stock caller of each is in
 * devices/g0111/research/allowed_lumenprojector.tsv (rows marked x50-hdmi) and the design notes.
 */
interface HdmiHal {
    /**
     * GmTvManager 3 switchInputSource / 4 getCurrentInputSource: stock xhplayer TV.inputToInt maps the inputs
     * HDMI1..3TVINPUTSERVICE to 1..3 and TV.switchToMM sends 0 (the media / Android picture).
     */
    int SOURCE_MEDIA = 0;
    int SOURCE_HDMI1 = 1;
    int SOURCE_HDMI3 = 3;

    /**
     * GmAudioManager 2 setAudioOutput, EN_XGIMI_AUDIO_PATH as the stock libxgimiaudiopolicy.so sends it (stock
     * newsettings VoiceEnum: INTERNAL_SPEAKER 0, ARC 2, BLUETOOTH 3, HEADSET 4, USB 6) and 100 = the switch start.
     * Never 1 (SPDIF: the X50 has no optical jack, feature support_spdif=false).
     */
    int PATH_SPEAKER = 0;
    /** The optical jack (stock threadInit for a SPDIF sink; only models whose audio.ini has spdif_jack_type 1). */
    int PATH_SPDIF = 1;
    int PATH_ARC = 2;
    int PATH_BT = 3;
    int PATH_WIRED = 4;
    int PATH_USB = 6;
    int PATH_SWITCHING = 100;

    /**
     * GmTvManager 39 / 40 get / setEdidVersion, the stock HDMI mode row (lumen-hdmi EdidModes): Compatible 0, Enhanced 1.
     * Model data: feature.xml edid_2_version_val=1 on G0111 and G0100 (v1.2.64 / v1.2.54), H0062, H0063 and G0155.
     */
    EdidModes EDID = EdidModes.of(EdidModes.FEATURE_HDMI_20);

    /** GmTvManager 63 setHdmiRange: stock SignalEnum COLOR_RANGE_AUTO 0, FULL 1, LIMITED 2. */
    int RANGE_AUTO = 0;
    int RANGE_LIMITED = 2;

    /**
     * DisplayManager 76 setGameModeOption / 77 getGameModeOption, stock GmDisplayManager GAME_MODE_OPTION_*: 0 basic,
     * 1 basic + high frame rate, 2 top speed + high frame rate, 3 top speed (newsettings PictureViewModel
     * isHighFrameRate = option 1 or 2; switchGameModeSpeed sends 2 from 1, 3 from 0).
     */
    int GAME_OPTION_BASIC = 0;
    int GAME_OPTION_BASIC_HFR = 1;
    int GAME_OPTION_TOP_HFR = 2;
    int GAME_OPTION_TOP = 3;
    int GAME_OPTION_MAX = 3;

    /** DisplayManager 147 setGameModeType: 0 manual, 1 auto (stock gmuiapi DisplayManager.setGameMode). */
    int GAME_TYPE_MANUAL = 0;
    int GAME_TYPE_AUTO = 1;

    /** GmTvManager 79 getEARCStatus: vendor EN_CEC_EarcStatus, 3 = eARC linked (stock XRMService "== 3"). */
    int EARC_LINKED = 3;

    /**
     * GmTvManager 35 setAspectRatio / 36 getAspectRatio: the values stock sends from the HDMI aspect ratio row (newsettings
     * PictureRepository.setImageRatio -> GmDisplayManager.setVideoRatioCommon -> XgimiService MtkVideo.setZoomMode ->
     * GmTvManager.setAspectRatio; GMPF2 map getVideoRatioFromCommonVal): 4:3 0, 16:9 1, auto 2, original size 4.
     */
    int ASPECT_4_3 = 0;
    int ASPECT_16_9 = 1;
    int ASPECT_AUTO = 2;
    int ASPECT_ORIGINAL = 4;

    boolean switchInputSource(int source) throws Exception;

    int currentInputSource() throws Exception;

    void audioOutput(int path) throws Exception;

    int audioOutputRead() throws Exception;

    int edidVersion() throws Exception;

    boolean edidVersionSet(int v) throws Exception;

    int hdmiRange() throws Exception;

    boolean hdmiRangeSet(int r) throws Exception;

    boolean earc() throws Exception;

    boolean earcSet(boolean on) throws Exception;

    int earcStatus() throws Exception;

    boolean allm() throws Exception;

    boolean allmSet(boolean on) throws Exception;

    int gameOption() throws Exception;

    boolean gameOptionSet(int option) throws Exception;

    /** DisplayManager 146 setGameModeState: true sends 0 (on), false sends 1 (off). */
    boolean gameStateSet(boolean on) throws Exception;

    boolean gameTypeSet(int type) throws Exception;

    /** DisplayManager 148 getGameModeProp: {state, type, gameModeOpt}. */
    int[] gameProp() throws Exception;

    /** GmTvManager 36 getAspectRatio() (XgimiService MtkVideo.getVideoArcType). */
    int aspect() throws Exception;

    /** GmTvManager 35 setAspectRatio(value), one of the four ASPECT_ values only. */
    boolean aspectSet(int value) throws Exception;
}
