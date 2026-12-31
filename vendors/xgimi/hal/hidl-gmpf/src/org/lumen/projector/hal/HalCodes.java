// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Made of vendors/xgimi/hal/hidl-gmpf/calls.tsv by ./gradlew generateHalCodes. Do not edit it: a new call is a new line there.
package org.lumen.projector.hal;

import java.util.List;

/** Every call that this app can send, by its number on the firmware of its projector. One that the firmware does not have is null, see the column firmwares. */
final class HalCodes {
    private HalCodes() {}

    /** The SHA-256 of the stock library that the numbers are from, and those of the other firmwares that we have read (StockLibrary). */
    static final String LIBRARY = "8171dc93c01ba176e9b31eea6e93fb6dd34cc454ca330333efce93f78692b571";
    static final String[] OTHER_LIBRARIES = {
            "e2eb296e2597e45fc1bae5c9e8982bfe2c3fb6fd6c5bea28bfb097013a3c25de",
            "842a571006eb593feb2c628ba4140a7c73f0d4cc6b136db1f3dbba7085caacab",
            "635b586c08c7716bc0a74a3d9aab0c775704e13e2d505e522c08c29934f37017",
            "4bcb67c88f184110c2285d0e3a2a45318391e89754f46b404dc754132ab4be83",
            "7092e3d0c67ee0fd95fdfb5558b36173620df68b83aac7b76be400c3f26f6bc7"
    };

    // IGmpf
    static final HidlCode GMPF_GET_SOUND_PROCESS_TYPE = new HidlCode(26, "getSoundProcessType", null);
    static final HidlCode GMPF_SET_SOUND_PROCESS_TYPE = new HidlCode(27, "setSoundProcessType", null);
    static final HidlCode GMPF_GET_VOLUME_BALANCE_ENABLE = new HidlCode(41, "getVolumeBalanceEnable", null);
    static final HidlCode GMPF_SET_VOLUME_BALANCE_ENABLE = new HidlCode(42, "setVolumeBalanceEnable", null);
    static final HidlCode GMPF_GET_DTS_EFFECTS_ENABLE = new HidlCode(43, "getDtsEffectsEnable", null);
    static final HidlCode GMPF_SET_DTS_EFFECTS_ENABLE = new HidlCode(44, "setDtsEffectsEnable", null);
    static final HidlCode GMPF_SET_PEQ = new HidlCode(50, "SetPEQ", null);
    static final HidlCode GMPF_SET_PEQ_ENABLE = new HidlCode(51, "SetPEQEnable", null);
    static final HidlCode GMPF_SET_AUDIO_OUTPUT = new HidlCode(59, "setAudioOutput", null);
    static final HidlCode GMPF_GET_AUDIO_OUTPUT = new HidlCode(60, "getAudioOutput", null);
    static final HidlCode GMPF_SET_SOUND_EFFECT = new HidlCode(61, "setSoundeffect", null);
    static final HidlCode GMPF_GET_SOUND_EFFECT = new HidlCode(62, "getSoundeffect", null);
    static final HidlCode GMPF_SET_AUTO_SOUND_EFFECT = new HidlCode(63, "setAutoSoundeffect", null);
    static final HidlCode GMPF_SET_AUTO_COLOR_CALIBRATION = new HidlCode(99, "setAutoColorCalibration", null);
    static final HidlCode GMPF_SET_AUTO_COLOR_DEFAULT = new HidlCode(100, "setAutoColorDefault", null);
    static final HidlCode GMPF_START_AUTO_COLOR = new HidlCode(106, "startAutoColor", null);
    static final HidlCode GMPF_GET_DISP_COLOR_SPACE = new HidlCode(111, "getDispColorSpace", null);
    static final HidlCode GMPF_SWITCH_DISP_COLOR_SPACE = new HidlCode(112, "switchDispColorSpace", null);
    static final HidlCode GMPF_UI_HEART_BEAT_DO = new HidlCode(114, "uiHeartBeatDo", null);
    static final HidlCode GMPF_UI_HEART_BEAT_SET = new HidlCode(115, "uiHeartBeatSet", null);
    static final HidlCode GMPF_GET_CURRENT_ZOOM_STEP2 = new HidlCode(116, "getCurrentZoomStep2", null);
    static final HidlCode GMPF_GET_ZOOM_STEP_RANGE = new HidlCode(117, "getZoomStepRange", null);
    static final HidlCode GMPF_SET_DIGITAL_ZOOM_STEP = new HidlCode(118, "setDigitalZoomStep", null);
    static final HidlCode GMPF_SET_OPTICAL_ZOOM_STEP = new HidlCode(119, "setOpticalZoomStep", null);
    static final HidlCode GMPF_ZOOM_FINISH = new HidlCode(120, "zoomFinish", null);
    static final HidlCode GMPF_ZOOM_START = new HidlCode(121, "zoomStart", null);
    static final HidlCode GMPF_SWITCH_KEYSTONE_MODE = new HidlCode(129, "switchKeystoneMode", null);
    static final HidlCode GMPF_GET_CURRENT_KEYSTONE_MODE = new HidlCode(130, "getCurrentKeystoneMode", null);
    static final HidlCode GMPF_TRANSLATION_KST = new HidlCode(141, "translationKst", null);
    static final HidlCode GMPF_UI_AK_DISPLAY = new HidlCode(146, "uiAkDisplay", null);
    static final HidlCode GMPF_GET_HUMAN_DETECT_SCREEN_ON_OFF = new HidlCode(147, "getHumanDetectScreenOnOff", null);
    static final HidlCode GMPF_SET_HUMAN_DETECT_SCREEN_ON_OFF = new HidlCode(148, "setHumanDetectScreenOnOff", null);
    static final HidlCode GMPF_CHECK_TRAPEZOID_COORDINATE = new HidlCode(150, "checkTrapezoidCoordinate", null);
    static final HidlCode GMPF_GET_HUMAN_DETECT_ON_OFF = new HidlCode(151, "getHumanDetectOnOff", null);
    static final HidlCode GMPF_SET_HUMAN_DETECT_ON_OFF = new HidlCode(152, "setHumanDetectOnOff", null);
    static final HidlCode GMPF_ZOOM_CONTROL = new HidlCode(153, "zoomControl", "5|11|12|13,10");
    static final HidlCode GMPF_GET_OUTPUT_TIMING_INFO = new HidlCode(157, "getOutputTimingInfo", null);
    static final HidlCode GMPF_GENERATE_LOGO_BY_TRAPEZOID = new HidlCode(158, "generateLogoByTrapezoid", null);
    static final HidlCode GMPF_SET_OUTPUT_TIMING = new HidlCode(161, "setOutputTiming", null);
    static final HidlCode GMPF_SET_PROJECTOR_PUT_MODE = new HidlCode(172, "setProjectorPutMode", null);
    static final HidlCode GMPF_GET_PROJECTOR_PUT_MODE = new HidlCode(173, "getProjectorPutMode", null);
    static final HidlCode GMPF_SET_DLP_LUMENS_MODE = new HidlCode(174, "setDlpLumensMode", null);
    static final HidlCode GMPF_GET_DLP_LUMENS_MODE = new HidlCode(175, "getDlpLumensMode", null);
    static final HidlCode GMPF_SET_DLP_LUMENS_LEVEL = new HidlCode(176, "setDlpLumensLevel", null);
    static final HidlCode GMPF_GET_DLP_LUMENS_LEVEL = new HidlCode(177, "getDlpLumensLevel", null);
    static final HidlCode GMPF_IS_VIDEO_PLAYING = new HidlCode(180, "isVideoPlaying", null);
    static final HidlCode GMPF_CORRECT_KEYSTONE = new HidlCode(181, "correctKeystone", null);
    static final HidlCode GMPF_CORRECT_KEYSTONE_FULL_PIONT = new HidlCode(185, "correctKeystoneFullPiont", null);
    static final HidlCode GMPF_GET_CORRECT_KEYSTONE_FULL_PIONT = new HidlCode(186, "getCorrectKeystoneFullPiont", null);
    static final HidlCode GMPF_ENABLE_3D = new HidlCode(190, "enable3D", null);
    static final HidlCode GMPF_ENABLE_3D_TO_2D = new HidlCode(191, "enable3DTo2D", null);
    static final HidlCode GMPF_GET_CURRENT_3D_FORMAT = new HidlCode(192, "getCurrent3DFormat", null);
    static final HidlCode GMPF_IS_3D_TO_2D_ENABLED = new HidlCode(193, "is3DTo2DEnabled", null);
    static final HidlCode GMPF_SET_SCREEN_ON_OFF = new HidlCode(195, "setScreenOnOff", null);
    static final HidlCode GMPF_GET_SCREEN_ON_OFF = new HidlCode(196, "getScreenOnOff", null);
    static final HidlCode GMPF_CORRECT_KEYSTONE_RESET = new HidlCode(207, "correctKeystoneReset", null);
    static final HidlCode GMPF_GET_BOOT_REASON = new HidlCode(230, "getBootReason", null);
    static final HidlCode GMPF_GO_TO_BOOT_COMPLETED = new HidlCode(237, "goToBootCompleted", null);
    static final HidlCode GMPF_GO_TO_SLEEP = new HidlCode(241, "goToSleep", "0..1,0..1");
    static final HidlCode GMPF_NEW_AUTO_KST = new HidlCode(272, "newAutoKst", null);
    static final HidlCode GMPF_GET_TOF_DISTANCE = new HidlCode(279, "getTofDistance", null);
    static final HidlCode GMPF_GET_PROJ_CURTAIN_ADP = new HidlCode(289, "getProjCurtainAdp", null);
    static final HidlCode GMPF_SET_PROJ_CURTAIN_ADP = new HidlCode(290, "setProjCurtainAdp", null);
    static final HidlCode GMPF_GET_PROJ_SCREEN_ADP = new HidlCode(291, "getProjScreenAdp", null);
    static final HidlCode GMPF_SET_PROJ_SCREEN_ADP = new HidlCode(292, "setProjScreenAdp", null);
    static final HidlCode GMPF_CONNECT_PROJECTOR_FOCUS_MANAGER = new HidlCode(298, "connectProjectorFocusManager", null);
    static final HidlCode GMPF_MANUAL_FOCUS = new HidlCode(300, "manualFocus", "0|1|2|17");
    static final HidlCode GMPF_POWER_ON_AF_ENABLE = new HidlCode(302, "powerOnAFEnable", null);
    static final HidlCode GMPF_IS_POWER_ON_AF_ENABLED = new HidlCode(303, "isPowerOnAFEnabled", null);
    static final HidlCode GMPF_SET_PROJECTOR_FOCUS_LISTENER = new HidlCode(306, "setProjectorFocusListener", null);
    static final HidlCode GMPF_SET_AUDIO_LISTENER = new HidlCode(67, "setAudioListener", null);
    static final HidlCode GMPF_SET_GM_TV_LISTENER = new HidlCode(702, "setGmTvListener", null);
    static final HidlCode GMPF_CONNECT_TEMPERATURE_MANAGER = new HidlCode(432, "connectTemperatureManager", null);
    static final HidlCode GMPF_SET_TEMPERATURE_LISTENER = new HidlCode(440, "setTemperatureListener", null);
    static final HidlCode GMPF_SEND_FOCUS_STATUS = new HidlCode(307, "sendFocusStatus", null);
    static final HidlCode GMPF_AUTO_KST = new HidlCode(326, "autoKst", null);
    static final HidlCode GMPF_GET_SYSTEM_UI_STATE = new HidlCode(390, "getSystemUIState", null);
    static final HidlCode GMPF_SET_SYSTEM_UI_STATE = new HidlCode(391, "setSystemUIState", null);
    static final HidlCode GMPF_GET_BOOT_ANIM_STATE = new HidlCode(394, "getBootAnimState", null);
    static final HidlCode GMPF_SET_BOOT_ANIM_STATE = new HidlCode(395, "setBootAnimState", null);
    static final HidlCode GMPF_ENABLE_POWER_ON_MUSIC = new HidlCode(419, "enablePowerOnMusic", null);
    static final HidlCode GMPF_IS_POWER_ON_MUSIC_ENABLED = new HidlCode(420, "isPowerOnMusicEnabled", null);
    static final HidlCode GMPF_GET_SYSTEM_TEMPERATURE = new HidlCode(438, "getSystemTemperature", null);
    static final HidlCode GMPF_GET_TEMPERATURE_FROM_SENSOR = new HidlCode(439, "getTemperatureFromSensor", null);
    static final HidlCode GMPF_SET_POWER_ON_MODE = new HidlCode(543, "setPowerOnMode", null);
    static final HidlCode GMPF_GET_POWER_ON_MODE = new HidlCode(544, "getPowerOnMode", null);
    static final HidlCode GMPF_SAVE_POWER_ON_AK_FLAG = new HidlCode(552, "savePowerOnAKFlag", null);
    static final HidlCode GMPF_GET_POWER_ON_AK_FLAG = new HidlCode(553, "getPowerOnAKFlag", null);
    static final HidlCode GMPF_TEMPORARY_SWITCH_TRIGGER = new HidlCode(573, "temporarySwitchTrigger", null);
    static final HidlCode GMPF_GET_AUTO_REVERSE = new HidlCode(579, "getAutoReverse", null);
    static final HidlCode GMPF_SET_AUTO_REVERSE = new HidlCode(580, "setAutoReverse", null);
    static final HidlCode GMPF_GET_MOTION_DETECTION = new HidlCode(584, "getMotionDetection", null);
    static final HidlCode GMPF_SET_ACC_TRIGGER_AK = new HidlCode(585, "setAccTriggerAK", null);
    static final HidlCode GMPF_GET_ACC_TRIGGER_AK = new HidlCode(586, "getAccTriggerAK", null);
    static final HidlCode GMPF_SET_ANG_TRIGGER_AF = new HidlCode(587, "setAngTriggerAF", null);
    static final HidlCode GMPF_GET_ANG_TRIGGER_AF = new HidlCode(588, "getAngTriggerAF", null);
    static final HidlCode GMPF_GET_SIGNAL_STATUS = new HidlCode(592, "getSignalStatus", null);
    static final HidlCode GMPF_GET_EARC_STATUS = new HidlCode(619, "getEARCStatus", null);
    static final HidlCode GMPF_GET_HDR_TYPE = new HidlCode(620, "getHdrType", null);
    static final HidlCode GMPF_GET_DOLBY_VISION_TMAX_GAIN = new HidlCode(621, "getDolbyVisionTmaxGain", null);
    static final HidlCode GMPF_GET_DOLBY_VISION_TMAX_SIZE = new HidlCode(622, "getDolbyVisionTmaxSize", null);
    static final HidlCode GMPF_GET_DOLBY_VISION_PIC_MODE = new HidlCode(623, "getDolbyVisionPicMode", null);
    static final HidlCode GMPF_SET_DOLBY_VISION_PIC_MODE = new HidlCode(624, "setDolbyVisionPicMode", "0..1");
    static final HidlCode GMPF_SET_DOLBY_VISION_TMAX = new HidlCode(625, "setDolbyVisionTmax", "5..20,80|88|90|100|110|120|130|140|150|160|170|180|190|200|250|300");
    static final HidlCode GMPF_GET_EARC_ENABLE_STATE = new HidlCode(632, "getEARCEnableState", null);
    static final HidlCode GMPF_SET_EARC_ENABLE = new HidlCode(633, "setEARCEnable", null);
    static final HidlCode GMPF_GET_HDMI_RANGE = new HidlCode(634, "getHdmiRange", null);
    static final HidlCode GMPF_SET_HDMI_RANGE = new HidlCode(635, "setHdmiRange", null);
    static final HidlCode GMPF_GET_WAKE_UP_SOURCE = new HidlCode(639, "getWakeUpSource", null);
    static final HidlCode GMPF_GET_CEC_WAKE_UP_STATE = new HidlCode(645, "getCecWakeUpState", null);
    static final HidlCode GMPF_SET_CEC_WAKE_UP = new HidlCode(646, "setCecWakeUp", null);
    static final HidlCode GMPF_GET_GAME_MODE_OPTION = new HidlCode(647, "getGameModeOption", null);
    static final HidlCode GMPF_SET_GAME_MODE_OPTION = new HidlCode(648, "setGameModeOption", null);
    static final HidlCode GMPF_GET_UCD_LEVEL = new HidlCode(651, "getUcdLevel", null);
    static final HidlCode GMPF_SET_UCD_LEVEL = new HidlCode(655, "setUcdLevel", null);
    static final HidlCode GMPF_SET_EDID_VERSION = new HidlCode(660, "setEdidVersion", null);
    static final HidlCode GMPF_GET_EDID_VERSION = new HidlCode(661, "getEdidVersion", null);
    static final HidlCode GMPF_GET_HDMI_INFO = new HidlCode(662, "getHdmiInfo", null);
    static final HidlCode GMPF_GET_ASPECT_RATIO = new HidlCode(664, "getAspectRatio", null);
    static final HidlCode GMPF_SET_ASPECT_RATIO = new HidlCode(665, "setAspectRatio", null);
    static final HidlCode GMPF_GET_PICTURE_MODE = new HidlCode(666, "getPictureMode", null);
    static final HidlCode GMPF_SET_PICTURE_MODE = new HidlCode(667, "setPictureMode", null);
    static final HidlCode GMPF_GET_MEMC_LEVEL = new HidlCode(668, "getMemcLevel", null);
    static final HidlCode GMPF_SET_MEMC_LEVEL = new HidlCode(669, "setMemcLevel", null);
    static final HidlCode GMPF_GET_3DNR = new HidlCode(670, "get3DNR", null);
    static final HidlCode GMPF_SET_3DNR = new HidlCode(671, "set3DNR", null);
    static final HidlCode GMPF_GET_COLOR_TEMP_BLUE_OFFSET = new HidlCode(672, "getColorTempBlueOffset", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_BLUE_OFFSET = new HidlCode(673, "setColorTempBlueOffset", null);
    static final HidlCode GMPF_GET_COLOR_TEMP_GREEN_OFFSET = new HidlCode(674, "getColorTempGreenOffset", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_GREEN_OFFSET = new HidlCode(675, "setColorTempGreenOffset", null);
    static final HidlCode GMPF_GET_COLOR_TEMP_RED_OFFSET = new HidlCode(676, "getColorTempRedOffset", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_RED_OFFSET = new HidlCode(677, "setColorTempRedOffset", null);
    static final HidlCode GMPF_GET_COLOR_TEMP_BLUE_GAIN = new HidlCode(678, "getColorTempBlueGain", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_BLUE_GAIN = new HidlCode(679, "setColorTempBlueGain", null);
    static final HidlCode GMPF_GET_COLOR_TEMP_GREEN_GAIN = new HidlCode(680, "getColorTempGreenGain", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_GREEN_GAIN = new HidlCode(681, "setColorTempGreenGain", null);
    static final HidlCode GMPF_GET_COLOR_TEMP_RED_GAIN = new HidlCode(682, "getColorTempRedGain", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_RED_GAIN = new HidlCode(683, "setColorTempRedGain", null);
    static final HidlCode GMPF_GET_SHARPNESS = new HidlCode(688, "getSharpness", null);
    static final HidlCode GMPF_SET_SHARPNESS = new HidlCode(689, "setSharpness", null);
    static final HidlCode GMPF_GET_SATURATION = new HidlCode(690, "getSaturation", null);
    static final HidlCode GMPF_SET_SATURATION = new HidlCode(691, "setSaturation", null);
    static final HidlCode GMPF_GET_BRIGHTNESS = new HidlCode(692, "getBrightness", null);
    static final HidlCode GMPF_SET_BRIGHTNESS = new HidlCode(693, "setBrightness", null);
    static final HidlCode GMPF_GET_CONTRAST = new HidlCode(694, "getContrast", null);
    static final HidlCode GMPF_SET_CONTRAST = new HidlCode(695, "setContrast", null);
    static final HidlCode GMPF_GET_CURRENT_INPUT_SOURCE = new HidlCode(696, "getCurrentInputSource", null);
    static final HidlCode GMPF_SWITCH_INPUT_SOURCE_WITH_CALLING_PID = new HidlCode(698, "switchInputSourceWithCallingPid", null);

    // IGmpf2
    static final HidlCode GMPF2_GET_GAMING_SOUND_EFFECT_MODE = new HidlCode(1, "getGamingSoundEffectMode", null);
    static final HidlCode GMPF2_SET_GAMING_SOUND_EFFECT_MODE = new HidlCode(2, "setGamingSoundEffectMode", null);
    static final HidlCode GMPF2_GET_CURRENT_ZOOM_LIMIT_STEP = new HidlCode(13, "GetCurrentZoomLimitStep", null);
    static final HidlCode GMPF2_SET_OPTICAL_ZOOM_LIMIT_STEP = new HidlCode(14, "SetOpticalZoomLimitStep", null);
    static final HidlCode GMPF2_SET_KST_PREPARE = new HidlCode(18, "setKstPrepare", null);
    static final HidlCode GMPF2_GET_LIGHT_USAGE_INFO = new HidlCode(27, "getLightUsageInfo", null);
    static final HidlCode GMPF2_GET_DYNAMIC_BLACK_TYPE = new HidlCode(29, "getDynamicBlackType", null);
    static final HidlCode GMPF2_SET_DYNAMIC_BLACK_TYPE = new HidlCode(31, "setDynamicBlackType", null);
    static final HidlCode GMPF2_SET_SCREEN_ON_OFF_WITH_ACTION = new HidlCode(35, "setScreenOnOffWithAction", null);
    static final HidlCode GMPF2_DO_KEYSTONE_RATIO = new HidlCode(46, "doKeystoneRatio", null);
    static final HidlCode GMPF2_GET_LENS_DISP_MODE = new HidlCode(51, "getLensDispMode", null);
    static final HidlCode GMPF2_SET_LENS_DISP_MODE = new HidlCode(52, "setLensDispMode", null);
    static final HidlCode GMPF2_SET_AE_ON_OFF = new HidlCode(53, "setAEOnOff", null);
    static final HidlCode GMPF2_GET_GAME_MODE_PROP = new HidlCode(55, "getGameModeProp", null);
    static final HidlCode GMPF2_SET_GAME_MODE_TYPE = new HidlCode(56, "setGameModeType", null);
    static final HidlCode GMPF2_SET_GAME_MODE_STATE = new HidlCode(57, "setGameModeState", null);
    static final HidlCode GMPF2_GET_POWER_ON_AF_USE_DISTANCE = new HidlCode(90, "getPowerOnAFUseDistance", null);
    static final HidlCode GMPF2_SET_POWER_ON_AF_USE_DISTANCE = new HidlCode(91, "setPowerOnAFUseDistance", null);
    static final HidlCode GMPF2_GET_MACHINE_USAGE_TIME = new HidlCode(108, "getMachineUsageTime", null);
    static final HidlCode GMPF2_GET_HIGH_ALTITUDE_MODE = new HidlCode(116, "getHighAltitudeMode", null);
    static final HidlCode GMPF2_SET_HIGH_ALTITUDE_MODE = new HidlCode(117, "setHighAltitudeMode", null);
    static final HidlCode GMPF2_SET_PUSH_PULL_SCREEN_STATE = new HidlCode(194, "setPushPullScreenState", null);
    static final HidlCode GMPF2_GET_SCREEN_ROTATION_INFO = new HidlCode(199, "getScreenRotationInfo", null);
    static final HidlCode GMPF2_SET_PUSH_PULL_SCREEN_ON_OFF = new HidlCode(201, "setPushPullScreenOnOff", null);
    static final HidlCode GMPF2_SET_SCREEN_ROTATION = new HidlCode(207, "setScreenRotation", null);
    static final HidlCode GMPF2_GET_MOTION_ATTITUDE = new HidlCode(262, "getMotionAttitude", null);
    static final HidlCode GMPF2_SET_MOTION_A_CAL_ENABLE = new HidlCode(263, "setMotionACalEnable", null);
    static final HidlCode GMPF2_GET_HDR_DY_TONE_MAPPING_STATUS = new HidlCode(269, "GetHDRDyToneMappingStatus", null);
    static final HidlCode GMPF2_TOGGLE_HDR_DY_TONE_MAPPING = new HidlCode(270, "ToggleHDRDyToneMapping", null);
    static final HidlCode GMPF2_GET_AMD_FREE_SYNC_STATE = new HidlCode(271, "getAmdFreeSyncState", null);
    static final HidlCode GMPF2_RESET_PICTURE_TO_DEFAULT = new HidlCode(278, "ResetPictureToDefault", null);
    static final HidlCode GMPF2_GET_EXT_DEC_INFO = new HidlCode(279, "getExtDecInfo", null);
    static final HidlCode GMPF2_TOGGLE_AUTO_MODE = new HidlCode(280, "toggleAutoMode", "0,0..1");
    static final HidlCode GMPF2_GET_ONE_OF_MULTI_POINT_WB = new HidlCode(281, "getOneOfMultiPointWB", null);
    static final HidlCode GMPF2_SET_ONE_OF_MULTI_POINT_WB = new HidlCode(282, "setOneOfMultiPointWB", null);
    static final HidlCode GMPF2_GET_FD_BOOST_STATUS = new HidlCode(283, "getFDBoostStatus", null);
    static final HidlCode GMPF2_TOGGLE_FD_BOOST = new HidlCode(284, "toggleFDBoost", null);
    static final HidlCode GMPF2_GET_AI_CONTRAST_STATUS = new HidlCode(287, "getAIContrastStatus", null);
    static final HidlCode GMPF2_TOGGLE_AI_CONTRAST = new HidlCode(288, "toggleAIContrast", null);
    static final HidlCode GMPF2_GET_CUSTOMIZED_3D_LUT = new HidlCode(289, "getCustomized3DLut", null);
    static final HidlCode GMPF2_SET_CUSTOMIZED_3D_LUT = new HidlCode(290, "setCustomized3DLut", null);
    static final HidlCode GMPF2_GET_DARK_BOOST_STATE = new HidlCode(296, "getDarkBoostState", null);
    static final HidlCode GMPF2_SET_DARK_BOOST_ONOFF = new HidlCode(297, "setDarkBoostOnoff", null);
    static final HidlCode GMPF2_GET_GAME_PICTURE_MODE = new HidlCode(298, "getGamePictureMode", null);
    static final HidlCode GMPF2_SET_GAME_PICTURE_MODE = new HidlCode(299, "setGamePictureMode", null);
    static final HidlCode GMPF2_GET_VRR_ENABLE_STATE = new HidlCode(300, "getVRREnableState", null);
    static final HidlCode GMPF2_SET_VRR_MODE_ENABLE = new HidlCode(301, "setVRRModeEnable", null);
    static final HidlCode GMPF2_GET_ALLM_STATUS = new HidlCode(310, "getAllmStatus", null);
    static final HidlCode GMPF2_GET_ALLM_ENABLE_STATE = new HidlCode(311, "getAllmEnableState", null);
    static final HidlCode GMPF2_SET_ALLM_ENABLE = new HidlCode(312, "setAllmEnable", null);
    static final HidlCode GMPF2_GET_AISR_TYPE = new HidlCode(321, "getAisrType", null);
    static final HidlCode GMPF2_SET_AISR_TYPE = new HidlCode(322, "setAisrType", null);
    static final HidlCode GMPF2_SET_HSY_PICTURE_MODE_ENABLE = new HidlCode(323, "setHsyPictureModeEnable", null);
    static final HidlCode GMPF2_GET_HSY_COLOR_MODEL = new HidlCode(324, "getHsyColorModel", null);
    static final HidlCode GMPF2_SET_HSY_COLOR_MODEL = new HidlCode(325, "setHsyColorModel", null);
    static final HidlCode GMPF2_GET_TV_GAMMA_LEVEL = new HidlCode(326, "getTvGammaLevel", null);
    static final HidlCode GMPF2_SET_TV_GAMMA_LEVEL = new HidlCode(327, "setTvGammaLevel", null);
    static final HidlCode GMPF2_GET_TV_DYNAMIC_CONTRAST_ENABLE = new HidlCode(328, "getTvDynamicContrastEnable", null);
    static final HidlCode GMPF2_SET_TV_DYNAMIC_CONTRAST_ENABLE = new HidlCode(329, "setTvDynamicContrastEnable", null);
    static final HidlCode GMPF2_GET_HSY_PICTURE_MODE_ENABLE = new HidlCode(330, "getHsyPictureModeEnable", null);
    static final HidlCode GMPF2_GET_DYNAMIC_BLACK_LEVEL = null;
    static final HidlCode GMPF2_SET_DYNAMIC_BLACK_LEVEL = null;
    static final HidlCode GMPF2_GET_VIBRANT_HDRX_COEFF = null;
    static final HidlCode GMPF2_SET_VIBRANT_HDRX_COEFF = null;
    static final HidlCode GMPF2_GET_SCREEN_META_DATA = null;
    static final HidlCode GMPF2_SET_SCREEN_META_DATA = null;
    static final HidlCode GMPF2_GET_CONSOLE_ENABLE = null;
    static final HidlCode GMPF2_SET_CONSOLE_ENABLE = null;
    static final HidlCode GMPF2_GET_CONSOLE_SERIES_HOST = null;
    static final HidlCode GMPF2_SET_CONSOLE_SERIES_HOST = null;
    static final HidlCode GMPF2_GET_CONSOLE_ALL_ACK_ENABLE = null;
    static final HidlCode GMPF2_SET_CONSOLE_ALL_ACK_ENABLE = null;
    static final HidlCode GMPF2_GET_CONSOLE_GROUP_ACK_ENABLE = null;
    static final HidlCode GMPF2_SET_CONSOLE_GROUP_ACK_ENABLE = null;
    static final HidlCode GMPF2_GET_CONSOLE_ID = null;
    static final HidlCode GMPF2_SET_CONSOLE_ID = null;
    static final HidlCode GMPF2_SET_CONSOLE_CMD = null;
    static final HidlCode GMPF2_GET_NIMBLE_OPTICAL_POS_LIST = null;
    static final HidlCode GMPF2_GET_CUR_NIMBLE_OPTICAL_STATUS = null;
    static final HidlCode GMPF2_CREATE_NIMBLE_OPTICAL_POS = null;
    static final HidlCode GMPF2_UPDATE_NIMBLE_OPTICAL_POS = null;
    static final HidlCode GMPF2_DELETE_NIMBLE_OPTICAL_POS = null;
    static final HidlCode GMPF2_EXECUTE_NIMBLE_OPTICAL_POS = null;

    // IGmpf
    static final HidlCode GMPF_SET_SYSTEM_LISTENER = null;

    /** The calls of IGmpf that this firmware has. */
    static final List<HidlCode> IGMPF = List.of(
            GMPF_GET_SOUND_PROCESS_TYPE, GMPF_SET_SOUND_PROCESS_TYPE, GMPF_GET_VOLUME_BALANCE_ENABLE, GMPF_SET_VOLUME_BALANCE_ENABLE,
            GMPF_GET_DTS_EFFECTS_ENABLE, GMPF_SET_DTS_EFFECTS_ENABLE, GMPF_SET_PEQ, GMPF_SET_PEQ_ENABLE,
            GMPF_SET_AUDIO_OUTPUT, GMPF_GET_AUDIO_OUTPUT, GMPF_SET_SOUND_EFFECT, GMPF_GET_SOUND_EFFECT,
            GMPF_SET_AUTO_SOUND_EFFECT, GMPF_SET_AUTO_COLOR_CALIBRATION, GMPF_SET_AUTO_COLOR_DEFAULT, GMPF_START_AUTO_COLOR,
            GMPF_GET_DISP_COLOR_SPACE, GMPF_SWITCH_DISP_COLOR_SPACE, GMPF_UI_HEART_BEAT_DO, GMPF_UI_HEART_BEAT_SET,
            GMPF_GET_CURRENT_ZOOM_STEP2, GMPF_GET_ZOOM_STEP_RANGE, GMPF_SET_DIGITAL_ZOOM_STEP, GMPF_SET_OPTICAL_ZOOM_STEP,
            GMPF_ZOOM_FINISH, GMPF_ZOOM_START, GMPF_SWITCH_KEYSTONE_MODE, GMPF_GET_CURRENT_KEYSTONE_MODE,
            GMPF_TRANSLATION_KST, GMPF_UI_AK_DISPLAY, GMPF_GET_HUMAN_DETECT_SCREEN_ON_OFF, GMPF_SET_HUMAN_DETECT_SCREEN_ON_OFF,
            GMPF_CHECK_TRAPEZOID_COORDINATE, GMPF_GET_HUMAN_DETECT_ON_OFF, GMPF_SET_HUMAN_DETECT_ON_OFF, GMPF_ZOOM_CONTROL,
            GMPF_GET_OUTPUT_TIMING_INFO, GMPF_GENERATE_LOGO_BY_TRAPEZOID, GMPF_SET_OUTPUT_TIMING, GMPF_SET_PROJECTOR_PUT_MODE,
            GMPF_GET_PROJECTOR_PUT_MODE, GMPF_SET_DLP_LUMENS_MODE, GMPF_GET_DLP_LUMENS_MODE, GMPF_SET_DLP_LUMENS_LEVEL,
            GMPF_GET_DLP_LUMENS_LEVEL, GMPF_IS_VIDEO_PLAYING, GMPF_CORRECT_KEYSTONE, GMPF_CORRECT_KEYSTONE_FULL_PIONT,
            GMPF_GET_CORRECT_KEYSTONE_FULL_PIONT, GMPF_ENABLE_3D, GMPF_ENABLE_3D_TO_2D, GMPF_GET_CURRENT_3D_FORMAT,
            GMPF_IS_3D_TO_2D_ENABLED, GMPF_SET_SCREEN_ON_OFF, GMPF_GET_SCREEN_ON_OFF, GMPF_CORRECT_KEYSTONE_RESET,
            GMPF_GET_BOOT_REASON, GMPF_GO_TO_BOOT_COMPLETED, GMPF_GO_TO_SLEEP, GMPF_NEW_AUTO_KST,
            GMPF_GET_TOF_DISTANCE, GMPF_GET_PROJ_CURTAIN_ADP, GMPF_SET_PROJ_CURTAIN_ADP, GMPF_GET_PROJ_SCREEN_ADP,
            GMPF_SET_PROJ_SCREEN_ADP, GMPF_CONNECT_PROJECTOR_FOCUS_MANAGER, GMPF_MANUAL_FOCUS, GMPF_POWER_ON_AF_ENABLE,
            GMPF_IS_POWER_ON_AF_ENABLED, GMPF_SET_PROJECTOR_FOCUS_LISTENER, GMPF_SET_AUDIO_LISTENER, GMPF_SET_GM_TV_LISTENER,
            GMPF_CONNECT_TEMPERATURE_MANAGER, GMPF_SET_TEMPERATURE_LISTENER, GMPF_SEND_FOCUS_STATUS, GMPF_AUTO_KST,
            GMPF_GET_SYSTEM_UI_STATE, GMPF_SET_SYSTEM_UI_STATE, GMPF_GET_BOOT_ANIM_STATE, GMPF_SET_BOOT_ANIM_STATE,
            GMPF_ENABLE_POWER_ON_MUSIC, GMPF_IS_POWER_ON_MUSIC_ENABLED, GMPF_GET_SYSTEM_TEMPERATURE, GMPF_GET_TEMPERATURE_FROM_SENSOR,
            GMPF_SET_POWER_ON_MODE, GMPF_GET_POWER_ON_MODE, GMPF_SAVE_POWER_ON_AK_FLAG, GMPF_GET_POWER_ON_AK_FLAG,
            GMPF_TEMPORARY_SWITCH_TRIGGER, GMPF_GET_AUTO_REVERSE, GMPF_SET_AUTO_REVERSE, GMPF_GET_MOTION_DETECTION,
            GMPF_SET_ACC_TRIGGER_AK, GMPF_GET_ACC_TRIGGER_AK, GMPF_SET_ANG_TRIGGER_AF, GMPF_GET_ANG_TRIGGER_AF,
            GMPF_GET_SIGNAL_STATUS, GMPF_GET_EARC_STATUS, GMPF_GET_HDR_TYPE, GMPF_GET_DOLBY_VISION_TMAX_GAIN,
            GMPF_GET_DOLBY_VISION_TMAX_SIZE, GMPF_GET_DOLBY_VISION_PIC_MODE, GMPF_SET_DOLBY_VISION_PIC_MODE, GMPF_SET_DOLBY_VISION_TMAX,
            GMPF_GET_EARC_ENABLE_STATE, GMPF_SET_EARC_ENABLE, GMPF_GET_HDMI_RANGE, GMPF_SET_HDMI_RANGE,
            GMPF_GET_WAKE_UP_SOURCE, GMPF_GET_CEC_WAKE_UP_STATE, GMPF_SET_CEC_WAKE_UP, GMPF_GET_GAME_MODE_OPTION,
            GMPF_SET_GAME_MODE_OPTION, GMPF_GET_UCD_LEVEL, GMPF_SET_UCD_LEVEL, GMPF_SET_EDID_VERSION,
            GMPF_GET_EDID_VERSION, GMPF_GET_HDMI_INFO, GMPF_GET_ASPECT_RATIO, GMPF_SET_ASPECT_RATIO,
            GMPF_GET_PICTURE_MODE, GMPF_SET_PICTURE_MODE, GMPF_GET_MEMC_LEVEL, GMPF_SET_MEMC_LEVEL,
            GMPF_GET_3DNR, GMPF_SET_3DNR, GMPF_GET_COLOR_TEMP_BLUE_OFFSET, GMPF_SET_COLOR_TEMP_BLUE_OFFSET,
            GMPF_GET_COLOR_TEMP_GREEN_OFFSET, GMPF_SET_COLOR_TEMP_GREEN_OFFSET, GMPF_GET_COLOR_TEMP_RED_OFFSET, GMPF_SET_COLOR_TEMP_RED_OFFSET,
            GMPF_GET_COLOR_TEMP_BLUE_GAIN, GMPF_SET_COLOR_TEMP_BLUE_GAIN, GMPF_GET_COLOR_TEMP_GREEN_GAIN, GMPF_SET_COLOR_TEMP_GREEN_GAIN,
            GMPF_GET_COLOR_TEMP_RED_GAIN, GMPF_SET_COLOR_TEMP_RED_GAIN, GMPF_GET_SHARPNESS, GMPF_SET_SHARPNESS,
            GMPF_GET_SATURATION, GMPF_SET_SATURATION, GMPF_GET_BRIGHTNESS, GMPF_SET_BRIGHTNESS,
            GMPF_GET_CONTRAST, GMPF_SET_CONTRAST, GMPF_GET_CURRENT_INPUT_SOURCE, GMPF_SWITCH_INPUT_SOURCE_WITH_CALLING_PID);

    /** The calls of IGmpf2 that this firmware has. */
    static final List<HidlCode> IGMPF2 = List.of(
            GMPF2_GET_GAMING_SOUND_EFFECT_MODE, GMPF2_SET_GAMING_SOUND_EFFECT_MODE, GMPF2_GET_CURRENT_ZOOM_LIMIT_STEP, GMPF2_SET_OPTICAL_ZOOM_LIMIT_STEP,
            GMPF2_SET_KST_PREPARE, GMPF2_GET_LIGHT_USAGE_INFO, GMPF2_GET_DYNAMIC_BLACK_TYPE, GMPF2_SET_DYNAMIC_BLACK_TYPE,
            GMPF2_SET_SCREEN_ON_OFF_WITH_ACTION, GMPF2_DO_KEYSTONE_RATIO, GMPF2_GET_LENS_DISP_MODE, GMPF2_SET_LENS_DISP_MODE,
            GMPF2_SET_AE_ON_OFF, GMPF2_GET_GAME_MODE_PROP, GMPF2_SET_GAME_MODE_TYPE, GMPF2_SET_GAME_MODE_STATE,
            GMPF2_GET_POWER_ON_AF_USE_DISTANCE, GMPF2_SET_POWER_ON_AF_USE_DISTANCE, GMPF2_GET_MACHINE_USAGE_TIME, GMPF2_GET_HIGH_ALTITUDE_MODE,
            GMPF2_SET_HIGH_ALTITUDE_MODE, GMPF2_SET_PUSH_PULL_SCREEN_STATE, GMPF2_GET_SCREEN_ROTATION_INFO, GMPF2_SET_PUSH_PULL_SCREEN_ON_OFF,
            GMPF2_SET_SCREEN_ROTATION, GMPF2_GET_MOTION_ATTITUDE, GMPF2_SET_MOTION_A_CAL_ENABLE, GMPF2_GET_HDR_DY_TONE_MAPPING_STATUS,
            GMPF2_TOGGLE_HDR_DY_TONE_MAPPING, GMPF2_GET_AMD_FREE_SYNC_STATE, GMPF2_RESET_PICTURE_TO_DEFAULT, GMPF2_GET_EXT_DEC_INFO,
            GMPF2_TOGGLE_AUTO_MODE, GMPF2_GET_ONE_OF_MULTI_POINT_WB, GMPF2_SET_ONE_OF_MULTI_POINT_WB, GMPF2_GET_FD_BOOST_STATUS,
            GMPF2_TOGGLE_FD_BOOST, GMPF2_GET_AI_CONTRAST_STATUS, GMPF2_TOGGLE_AI_CONTRAST, GMPF2_GET_CUSTOMIZED_3D_LUT,
            GMPF2_SET_CUSTOMIZED_3D_LUT, GMPF2_GET_DARK_BOOST_STATE, GMPF2_SET_DARK_BOOST_ONOFF, GMPF2_GET_GAME_PICTURE_MODE,
            GMPF2_SET_GAME_PICTURE_MODE, GMPF2_GET_VRR_ENABLE_STATE, GMPF2_SET_VRR_MODE_ENABLE, GMPF2_GET_ALLM_STATUS,
            GMPF2_GET_ALLM_ENABLE_STATE, GMPF2_SET_ALLM_ENABLE, GMPF2_GET_AISR_TYPE, GMPF2_SET_AISR_TYPE,
            GMPF2_SET_HSY_PICTURE_MODE_ENABLE, GMPF2_GET_HSY_COLOR_MODEL, GMPF2_SET_HSY_COLOR_MODEL, GMPF2_GET_TV_GAMMA_LEVEL,
            GMPF2_SET_TV_GAMMA_LEVEL, GMPF2_GET_TV_DYNAMIC_CONTRAST_ENABLE, GMPF2_SET_TV_DYNAMIC_CONTRAST_ENABLE, GMPF2_GET_HSY_PICTURE_MODE_ENABLE);
}
