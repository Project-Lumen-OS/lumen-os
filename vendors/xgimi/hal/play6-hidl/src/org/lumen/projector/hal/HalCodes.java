// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Made of vendors/xgimi/hal/play6-hidl/calls.tsv by ./gradlew generateHalCodes. Do not edit it: a new call is a new line there.
package org.lumen.projector.hal;

import java.util.List;

/** Every call that this app can send, by its number on the firmware of its projector. One that the firmware does not have is null, see the column firmwares. */
final class HalCodes {
    private HalCodes() {}

    // IBase
    static final HidlCode IBASE_GET_HASH_CHAIN = new HidlCode(0x0f485348, "getHashChain", null);

    // IGmpf
    static final HidlCode GMPF_GET_SOUND_PROCESS_TYPE = new HidlCode(26, "getSoundProcessType", null);
    static final HidlCode GMPF_GET_DTS_EFFECTS_ENABLE = new HidlCode(43, "getDtsEffectsEnable", null);
    static final HidlCode GMPF_SET_PEQ = new HidlCode(50, "SetPEQ", "1..13,-120..60,50..20000,5..160");
    static final HidlCode GMPF_SET_PEQ_ENABLE = new HidlCode(51, "SetPEQEnable", "0..1");
    static final HidlCode GMPF_SET_AUDIO_OUTPUT = new HidlCode(59, "setAudioOutput", null);
    static final HidlCode GMPF_GET_AUDIO_OUTPUT = new HidlCode(60, "getAudioOutput", null);
    static final HidlCode GMPF_SET_SOUND_EFFECT = new HidlCode(61, "setSoundeffect", "1|2|3|4|12|20");
    static final HidlCode GMPF_GET_SOUND_EFFECT = new HidlCode(62, "getSoundeffect", null);
    static final HidlCode GMPF_SET_AUDIO_LISTENER = new HidlCode(67, "setAudioListener", null);
    static final HidlCode GMPF_GET_CURRENT_ZOOM_STEP2 = new HidlCode(116, "getCurrentZoomStep2", null);
    static final HidlCode GMPF_GET_ZOOM_STEP_RANGE = new HidlCode(117, "getZoomStepRange", null);
    static final HidlCode GMPF_SET_DIGITAL_ZOOM_STEP = new HidlCode(118, "setDigitalZoomStep", "-200..200");
    static final HidlCode GMPF_ZOOM_FINISH = new HidlCode(120, "zoomFinish", "0");
    static final HidlCode GMPF_ZOOM_START = new HidlCode(121, "zoomStart", "0");
    static final HidlCode GMPF_SWITCH_KEYSTONE_MODE = new HidlCode(129, "switchKeystoneMode", "0,0");
    static final HidlCode GMPF_GET_CURRENT_KEYSTONE_MODE = new HidlCode(130, "getCurrentKeystoneMode", null);
    static final HidlCode GMPF_TRANSLATION_KST = new HidlCode(141, "translationKst", "1..4,0..1");
    static final HidlCode GMPF_SET_HUMAN_DETECT_SCREEN_ON_OFF = new HidlCode(148, "setHumanDetectScreenOnOff", "1");
    static final HidlCode GMPF_CHECK_TRAPEZOID_COORDINATE = new HidlCode(150, "checkTrapezoidCoordinate", null);
    static final HidlCode GMPF_GET_HUMAN_DETECT_ON_OFF = new HidlCode(151, "getHumanDetectOnOff", null);
    static final HidlCode GMPF_SET_HUMAN_DETECT_ON_OFF = new HidlCode(152, "setHumanDetectOnOff", "0..1");
    static final HidlCode GMPF_SET_PROJECTOR_PUT_MODE = new HidlCode(172, "setProjectorPutMode", "0..3");
    static final HidlCode GMPF_GET_PROJECTOR_PUT_MODE = new HidlCode(173, "getProjectorPutMode", null);
    static final HidlCode GMPF_SET_DLP_LUMENS_MODE = new HidlCode(174, "setDlpLumensMode", "0|6|12|16");
    static final HidlCode GMPF_GET_DLP_LUMENS_MODE = new HidlCode(175, "getDlpLumensMode", null);
    static final HidlCode GMPF_SET_DLP_LUMENS_LEVEL = new HidlCode(176, "setDlpLumensLevel", "1..10");
    static final HidlCode GMPF_GET_DLP_LUMENS_LEVEL = new HidlCode(177, "getDlpLumensLevel", null);
    static final HidlCode GMPF_SET_DLP_LUMENS_COMPONENT_RGB_LEVEL = new HidlCode(178, "setDlpLumensComponent_RGB_Level", null);
    static final HidlCode GMPF_GET_DLP_LUMENS_COMPONENT_RGB_LEVEL = new HidlCode(179, "getDlpLumensComponent_RGB_Level", null);
    static final HidlCode GMPF_IS_VIDEO_PLAYING = new HidlCode(180, "isVideoPlaying", null);
    static final HidlCode GMPF_CORRECT_KEYSTONE_FULL_PIONT = new HidlCode(185, "correctKeystoneFullPiont", null);
    static final HidlCode GMPF_GET_CORRECT_KEYSTONE_FULL_PIONT = new HidlCode(186, "getCorrectKeystoneFullPiont", "0");
    static final HidlCode GMPF_SET_SCREEN_ON_OFF = new HidlCode(195, "setScreenOnOff", null);
    static final HidlCode GMPF_GET_SCREEN_ON_OFF = new HidlCode(196, "getScreenOnOff", null);
    static final HidlCode GMPF_CORRECT_KEYSTONE_RESET = new HidlCode(207, "correctKeystoneReset", "0");
    static final HidlCode GMPF_CONNECT_MUSIC_PLAYER_MANAGER = new HidlCode(215, "connectMusicPlayerManager", null);
    static final HidlCode GMPF_SET_MUSIC_PLAYER_LISTENER = new HidlCode(227, "setMusicPlayerListener", null);
    static final HidlCode GMPF_CONNECT_POWER_MANAGER = new HidlCode(235, "connectPowerManager", null);
    static final HidlCode GMPF_GO_TO_BOOT_COMPLETED = new HidlCode(237, "goToBootCompleted", null);
    static final HidlCode GMPF_IS_ADAPTER_POWERED = new HidlCode(238, "isAdapterPowered", null);
    static final HidlCode GMPF_IS_BATTERY_CHARGED_FULL = new HidlCode(239, "isBatteryChargedFull", null);
    static final HidlCode GMPF_GET_BATTERY_LEVEL = new HidlCode(240, "getBatteryLevel", null);
    static final HidlCode GMPF_GO_TO_SLEEP = new HidlCode(241, "goToSleep", "0..1,0..1");
    static final HidlCode GMPF_SET_POWER_LISTENER = new HidlCode(242, "setPowerListener", null);
    static final HidlCode GMPF_CONNECT_PROJECTOR_FOCUS_MANAGER = new HidlCode(298, "connectProjectorFocusManager", null);
    static final HidlCode GMPF_MANUAL_FOCUS = new HidlCode(300, "manualFocus", "0|1|2|17");
    static final HidlCode GMPF_SET_PROJECTOR_FOCUS_LISTENER = new HidlCode(306, "setProjectorFocusListener", null);
    static final HidlCode GMPF_SET_GM_TV_LISTENER = new HidlCode(702, "setGmTvListener", null);
    static final HidlCode GMPF_CONNECT_TEMPERATURE_MANAGER = new HidlCode(432, "connectTemperatureManager", null);
    static final HidlCode GMPF_SET_TEMPERATURE_LISTENER = new HidlCode(440, "setTemperatureListener", null);
    static final HidlCode GMPF_SEND_FOCUS_STATUS = new HidlCode(307, "sendFocusStatus", "17|44");
    static final HidlCode GMPF_AUTO_KST = new HidlCode(326, "autoKst", null);
    static final HidlCode GMPF_GET_ECO_STATE = new HidlCode(327, "getEcoState", null);
    static final HidlCode GMPF_SET_ECO_STATE = new HidlCode(328, "setEcoState", null);
    static final HidlCode GMPF_GET_SYSTEM_UI_STATE = new HidlCode(390, "getSystemUIState", null);
    static final HidlCode GMPF_SET_SYSTEM_UI_STATE = new HidlCode(391, "setSystemUIState", null);
    static final HidlCode GMPF_GET_BOOT_ANIM_STATE = new HidlCode(394, "getBootAnimState", null);
    static final HidlCode GMPF_SET_BOOT_ANIM_STATE = new HidlCode(395, "setBootAnimState", null);
    static final HidlCode GMPF_GET_HDMI_AUTO_SWITCH = new HidlCode(402, "getHdmiAutoSwitch", null);
    static final HidlCode GMPF_GET_ALL_FEATURE_LIST = new HidlCode(404, "getAllFeatureList", null);
    static final HidlCode GMPF_ENABLE_POWER_ON_MUSIC = new HidlCode(419, "enablePowerOnMusic", "0..1");
    static final HidlCode GMPF_IS_POWER_ON_MUSIC_ENABLED = new HidlCode(420, "isPowerOnMusicEnabled", null);
    static final HidlCode GMPF_GET_SYSTEM_TEMPERATURE = new HidlCode(438, "getSystemTemperature", null);
    static final HidlCode GMPF_SAVE_POWER_ON_AK_FLAG = new HidlCode(552, "savePowerOnAKFlag", null);
    static final HidlCode GMPF_GET_POWER_ON_AK_FLAG = new HidlCode(553, "getPowerOnAKFlag", null);
    static final HidlCode GMPF_TEMPORARY_SWITCH_TRIGGER = new HidlCode(573, "temporarySwitchTrigger", "2,0..1");
    static final HidlCode GMPF_GET_AUTO_REVERSE = new HidlCode(579, "getAutoReverse", null);
    static final HidlCode GMPF_SET_AUTO_REVERSE = new HidlCode(580, "setAutoReverse", null);
    static final HidlCode GMPF_SET_ACC_TRIGGER_AK = new HidlCode(585, "setAccTriggerAK", null);
    static final HidlCode GMPF_GET_ACC_TRIGGER_AK = new HidlCode(586, "getAccTriggerAK", null);
    static final HidlCode GMPF_SET_ANG_TRIGGER_AF = new HidlCode(587, "setAngTriggerAF", "0..1");
    static final HidlCode GMPF_GET_ANG_TRIGGER_AF = new HidlCode(588, "getAngTriggerAF", null);
    static final HidlCode GMPF_GET_SIGNAL_STATUS = new HidlCode(592, "getSignalStatus", null);
    static final HidlCode GMPF_GET_HDR_TYPE = new HidlCode(620, "getHdrType", null);
    static final HidlCode GMPF_GET_EARC_ENABLE_STATE = new HidlCode(632, "getEARCEnableState", null);
    static final HidlCode GMPF_SET_EARC_ENABLE = new HidlCode(633, "setEARCEnable", null);
    static final HidlCode GMPF_GET_HDMI_RANGE = new HidlCode(634, "getHdmiRange", null);
    static final HidlCode GMPF_SET_HDMI_RANGE = new HidlCode(635, "setHdmiRange", "0..2");
    static final HidlCode GMPF_GET_CEC_WAKE_UP_STATE = new HidlCode(645, "getCecWakeUpState", null);
    static final HidlCode GMPF_SET_CEC_WAKE_UP = new HidlCode(646, "setCecWakeUp", null);
    static final HidlCode GMPF_GET_GAME_MODE_OPTION = new HidlCode(647, "getGameModeOption", null);
    static final HidlCode GMPF_SET_GAME_MODE_OPTION = new HidlCode(648, "setGameModeOption", null);
    static final HidlCode GMPF_GET_HDR_ENABLE = new HidlCode(649, "getHdrEnable", null);
    static final HidlCode GMPF_SET_HDR_ENABLE = new HidlCode(650, "setHdrEnable", "0..1");
    static final HidlCode GMPF_GET_UCD_LEVEL = new HidlCode(651, "getUcdLevel", null);
    static final HidlCode GMPF_SET_UCD_LEVEL = new HidlCode(655, "setUcdLevel", "0,0..3");
    static final HidlCode GMPF_RESET_PQ_SETTINGS = new HidlCode(658, "resetPqSettings", "3");
    static final HidlCode GMPF_SET_DISPLAY_AREA = new HidlCode(659, "setDisplayArea", "0,0,1920,1080");
    static final HidlCode GMPF_SET_EDID_VERSION = new HidlCode(660, "setEdidVersion", "1..2");
    static final HidlCode GMPF_GET_EDID_VERSION = new HidlCode(661, "getEdidVersion", null);
    static final HidlCode GMPF_GET_HDMI_INFO = new HidlCode(662, "getHdmiInfo", null);
    static final HidlCode GMPF_GET_ASPECT_RATIO = new HidlCode(664, "getAspectRatio", null);
    static final HidlCode GMPF_SET_ASPECT_RATIO = new HidlCode(665, "setAspectRatio", "0|1|2|4");
    static final HidlCode GMPF_GET_PICTURE_MODE = new HidlCode(666, "getPictureMode", null);
    static final HidlCode GMPF_SET_PICTURE_MODE = new HidlCode(667, "setPictureMode", "0,1|3|5|7|9|10|25;0,10..17");
    static final HidlCode GMPF_GET_MEMC_LEVEL = new HidlCode(668, "getMemcLevel", null);
    static final HidlCode GMPF_SET_MEMC_LEVEL = new HidlCode(669, "setMemcLevel", "0,0..3");
    static final HidlCode GMPF_GET_3DNR = new HidlCode(670, "get3DNR", null);
    static final HidlCode GMPF_SET_3DNR = new HidlCode(671, "set3DNR", "0,0..4");
    static final HidlCode GMPF_GET_COLOR_TEMP_BLUE_OFFSET = new HidlCode(672, "getColorTempBlueOffset", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_BLUE_OFFSET = new HidlCode(673, "setColorTempBlueOffset", "0,0..100");
    static final HidlCode GMPF_GET_COLOR_TEMP_GREEN_OFFSET = new HidlCode(674, "getColorTempGreenOffset", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_GREEN_OFFSET = new HidlCode(675, "setColorTempGreenOffset", "0,0..100");
    static final HidlCode GMPF_GET_COLOR_TEMP_RED_OFFSET = new HidlCode(676, "getColorTempRedOffset", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_RED_OFFSET = new HidlCode(677, "setColorTempRedOffset", "0,0..100");
    static final HidlCode GMPF_GET_COLOR_TEMP_BLUE_GAIN = new HidlCode(678, "getColorTempBlueGain", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_BLUE_GAIN = new HidlCode(679, "setColorTempBlueGain", "0,0..100");
    static final HidlCode GMPF_GET_COLOR_TEMP_GREEN_GAIN = new HidlCode(680, "getColorTempGreenGain", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_GREEN_GAIN = new HidlCode(681, "setColorTempGreenGain", "0,0..100");
    static final HidlCode GMPF_GET_COLOR_TEMP_RED_GAIN = new HidlCode(682, "getColorTempRedGain", null);
    static final HidlCode GMPF_SET_COLOR_TEMP_RED_GAIN = new HidlCode(683, "setColorTempRedGain", "0,0..100");
    static final HidlCode GMPF_GET_COLOR_TEMPERATURE = new HidlCode(684, "getColorTemperature", null);
    static final HidlCode GMPF_SET_COLOR_TEMPERATURE = new HidlCode(685, "setColorTemperature", "0,0..3");
    static final HidlCode GMPF_GET_SHARPNESS = new HidlCode(688, "getSharpness", null);
    static final HidlCode GMPF_SET_SHARPNESS = new HidlCode(689, "setSharpness", "0,0..100");
    static final HidlCode GMPF_GET_SATURATION = new HidlCode(690, "getSaturation", null);
    static final HidlCode GMPF_SET_SATURATION = new HidlCode(691, "setSaturation", "0,0..100");
    static final HidlCode GMPF_GET_BRIGHTNESS = new HidlCode(692, "getBrightness", null);
    static final HidlCode GMPF_SET_BRIGHTNESS = new HidlCode(693, "setBrightness", "0,0..100");
    static final HidlCode GMPF_GET_CONTRAST = new HidlCode(694, "getContrast", null);
    static final HidlCode GMPF_SET_CONTRAST = new HidlCode(695, "setContrast", "0,0..100");
    static final HidlCode GMPF_GET_CURRENT_INPUT_SOURCE = new HidlCode(696, "getCurrentInputSource", null);
    static final HidlCode GMPF_SWITCH_INPUT_SOURCE_WITH_CALLING_PID = new HidlCode(698, "switchInputSourceWithCallingPid", "0..1,1..2147483647");

    // IGmpf2
    static final HidlCode GMPF2_GET_GAME_MODE_PROP = new HidlCode(33, "getGameModeProp", null);
    static final HidlCode GMPF2_SET_GAME_MODE_TYPE = new HidlCode(34, "setGameModeType", "0..1");
    static final HidlCode GMPF2_SET_GAME_MODE_STATE = new HidlCode(35, "setGameModeState", "0..1");
    static final HidlCode GMPF2_GET_POWER_SUPPLY_VOLTAGE = new HidlCode(46, "getPowerSupplyVoltage", null);
    static final HidlCode GMPF2_GET_AUTO_ECO_MODE = new HidlCode(47, "getAutoEcoMode", null);
    static final HidlCode GMPF2_GET_COPOWER_BATTERY_LEVEL = new HidlCode(51, "getCopowerBatteryLevel", null);
    static final HidlCode GMPF2_GET_COPOWER_DEVICE_TYPE = new HidlCode(52, "getCopowerDeviceType", null);
    static final HidlCode GMPF2_GET_POWER_ON_AF_USE_DISTANCE = new HidlCode(63, "getPowerOnAFUseDistance", null);
    static final HidlCode GMPF2_SET_POWER_ON_AF_USE_DISTANCE = new HidlCode(64, "setPowerOnAFUseDistance", "0..1");
    static final HidlCode GMPF2_SET_SLIDE_FUNC = new HidlCode(69, "setSlideFunc", "0..1");
    static final HidlCode GMPF2_GET_SLIDE_FUNC = new HidlCode(70, "getSlideFunc", null);
    static final HidlCode GMPF2_GET_IS_AUTO_ATMOSPHERE_LIGHT = new HidlCode(71, "getIsAutoAtmoSphereLight", null);
    static final HidlCode GMPF2_GET_CONVEX_LENS_TYPE = new HidlCode(75, "getConvexLensType", null);
    static final HidlCode GMPF2_GET_STAND_VERTICAL_ANGLE = new HidlCode(81, "getStandVerticalAngle", null);
    static final HidlCode GMPF2_IS_CONVEX_LENS_IN = new HidlCode(84, "isConvexLensIn", null);
    static final HidlCode GMPF2_SET_PUSH_PULL_SCREEN_STATE = new HidlCode(125, "setPushPullScreenState", "0..1");
    static final HidlCode GMPF2_GET_SCREEN_ROTATION_INFO = new HidlCode(130, "getScreenRotationInfo", null);
    static final HidlCode GMPF2_SET_SCREEN_ROTATION = new HidlCode(138, "setScreenRotation", "5..6,f:0..45");
    static final HidlCode GMPF2_GET_ALLM_STATUS = new HidlCode(212, "getAllmStatus", null);
    static final HidlCode GMPF2_GET_ALLM_ENABLE_STATE = new HidlCode(213, "getAllmEnableState", null);
    static final HidlCode GMPF2_GET_TV_GAMMA_LEVEL = new HidlCode(228, "getTvGammaLevel", null);
    static final HidlCode GMPF2_SET_TV_GAMMA_LEVEL = new HidlCode(229, "setTvGammaLevel", "0,0..8");
    static final HidlCode GMPF2_GET_TV_DYNAMIC_CONTRAST_ENABLE = new HidlCode(230, "getTvDynamicContrastEnable", null);
    static final HidlCode GMPF2_SET_TV_DYNAMIC_CONTRAST_ENABLE = new HidlCode(231, "setTvDynamicContrastEnable", "0,0..1");

    // IGmpf2 on v1.1.67
    static final HidlCode GMPF2_GET_GAME_MODE_PROP_V1167 = new HidlCode(33, "getGameModeProp", null);
    static final HidlCode GMPF2_SET_GAME_MODE_TYPE_V1167 = new HidlCode(34, "setGameModeType", "0..1");
    static final HidlCode GMPF2_SET_GAME_MODE_STATE_V1167 = new HidlCode(35, "setGameModeState", "0..1");
    static final HidlCode GMPF2_GET_AUTO_ECO_MODE_V1167 = new HidlCode(46, "getAutoEcoMode", null);
    static final HidlCode GMPF2_GET_COPOWER_BATTERY_LEVEL_V1167 = new HidlCode(50, "getCopowerBatteryLevel", null);
    static final HidlCode GMPF2_GET_COPOWER_DEVICE_TYPE_V1167 = new HidlCode(51, "getCopowerDeviceType", null);
    static final HidlCode GMPF2_GET_POWER_ON_AF_USE_DISTANCE_V1167 = new HidlCode(62, "getPowerOnAFUseDistance", null);
    static final HidlCode GMPF2_SET_POWER_ON_AF_USE_DISTANCE_V1167 = new HidlCode(63, "setPowerOnAFUseDistance", "0..1");
    static final HidlCode GMPF2_SET_SLIDE_FUNC_V1167 = new HidlCode(68, "setSlideFunc", "0..1");
    static final HidlCode GMPF2_GET_SLIDE_FUNC_V1167 = new HidlCode(69, "getSlideFunc", null);
    static final HidlCode GMPF2_GET_IS_AUTO_ATMOSPHERE_LIGHT_V1167 = new HidlCode(70, "getIsAutoAtmoSphereLight", null);
    static final HidlCode GMPF2_GET_CONVEX_LENS_TYPE_V1167 = new HidlCode(74, "getConvexLensType", null);
    static final HidlCode GMPF2_GET_STAND_VERTICAL_ANGLE_V1167 = new HidlCode(80, "getStandVerticalAngle", null);
    static final HidlCode GMPF2_IS_CONVEX_LENS_IN_V1167 = new HidlCode(83, "isConvexLensIn", null);
    static final HidlCode GMPF2_SET_PUSH_PULL_SCREEN_STATE_V1167 = new HidlCode(124, "setPushPullScreenState", "0..1");
    static final HidlCode GMPF2_GET_SCREEN_ROTATION_INFO_V1167 = new HidlCode(129, "getScreenRotationInfo", null);
    static final HidlCode GMPF2_SET_SCREEN_ROTATION_V1167 = new HidlCode(137, "setScreenRotation", "5..6,f:0..45");
    static final HidlCode GMPF2_GET_ALLM_STATUS_V1167 = new HidlCode(207, "getAllmStatus", null);
    static final HidlCode GMPF2_GET_ALLM_ENABLE_STATE_V1167 = new HidlCode(208, "getAllmEnableState", null);
    static final HidlCode GMPF2_GET_TV_GAMMA_LEVEL_V1167 = new HidlCode(223, "getTvGammaLevel", null);
    static final HidlCode GMPF2_SET_TV_GAMMA_LEVEL_V1167 = new HidlCode(224, "setTvGammaLevel", "0,0..8");
    static final HidlCode GMPF2_GET_TV_DYNAMIC_CONTRAST_ENABLE_V1167 = new HidlCode(225, "getTvDynamicContrastEnable", null);
    static final HidlCode GMPF2_SET_TV_DYNAMIC_CONTRAST_ENABLE_V1167 = new HidlCode(226, "setTvDynamicContrastEnable", "0,0..1");

    /** The calls of IGmpf that this firmware has. */
    static final List<HidlCode> IGMPF = List.of(
            GMPF_GET_SOUND_PROCESS_TYPE, GMPF_GET_DTS_EFFECTS_ENABLE, GMPF_SET_PEQ, GMPF_SET_PEQ_ENABLE,
            GMPF_SET_AUDIO_OUTPUT, GMPF_GET_AUDIO_OUTPUT, GMPF_SET_SOUND_EFFECT, GMPF_GET_SOUND_EFFECT,
            GMPF_SET_AUDIO_LISTENER, GMPF_GET_CURRENT_ZOOM_STEP2, GMPF_GET_ZOOM_STEP_RANGE, GMPF_SET_DIGITAL_ZOOM_STEP,
            GMPF_ZOOM_FINISH, GMPF_ZOOM_START, GMPF_SWITCH_KEYSTONE_MODE, GMPF_GET_CURRENT_KEYSTONE_MODE,
            GMPF_TRANSLATION_KST, GMPF_SET_HUMAN_DETECT_SCREEN_ON_OFF, GMPF_CHECK_TRAPEZOID_COORDINATE, GMPF_GET_HUMAN_DETECT_ON_OFF,
            GMPF_SET_HUMAN_DETECT_ON_OFF, GMPF_SET_PROJECTOR_PUT_MODE, GMPF_GET_PROJECTOR_PUT_MODE, GMPF_SET_DLP_LUMENS_MODE,
            GMPF_GET_DLP_LUMENS_MODE, GMPF_SET_DLP_LUMENS_LEVEL, GMPF_GET_DLP_LUMENS_LEVEL, GMPF_SET_DLP_LUMENS_COMPONENT_RGB_LEVEL,
            GMPF_GET_DLP_LUMENS_COMPONENT_RGB_LEVEL, GMPF_IS_VIDEO_PLAYING, GMPF_CORRECT_KEYSTONE_FULL_PIONT, GMPF_GET_CORRECT_KEYSTONE_FULL_PIONT,
            GMPF_SET_SCREEN_ON_OFF, GMPF_GET_SCREEN_ON_OFF, GMPF_CORRECT_KEYSTONE_RESET, GMPF_CONNECT_MUSIC_PLAYER_MANAGER,
            GMPF_SET_MUSIC_PLAYER_LISTENER, GMPF_CONNECT_POWER_MANAGER, GMPF_GO_TO_BOOT_COMPLETED, GMPF_IS_ADAPTER_POWERED,
            GMPF_IS_BATTERY_CHARGED_FULL, GMPF_GET_BATTERY_LEVEL, GMPF_GO_TO_SLEEP, GMPF_SET_POWER_LISTENER,
            GMPF_CONNECT_PROJECTOR_FOCUS_MANAGER, GMPF_MANUAL_FOCUS, GMPF_SET_PROJECTOR_FOCUS_LISTENER, GMPF_SET_GM_TV_LISTENER,
            GMPF_CONNECT_TEMPERATURE_MANAGER, GMPF_SET_TEMPERATURE_LISTENER, GMPF_SEND_FOCUS_STATUS, GMPF_AUTO_KST,
            GMPF_GET_ECO_STATE, GMPF_SET_ECO_STATE, GMPF_GET_SYSTEM_UI_STATE, GMPF_SET_SYSTEM_UI_STATE,
            GMPF_GET_BOOT_ANIM_STATE, GMPF_SET_BOOT_ANIM_STATE, GMPF_GET_HDMI_AUTO_SWITCH, GMPF_GET_ALL_FEATURE_LIST,
            GMPF_ENABLE_POWER_ON_MUSIC, GMPF_IS_POWER_ON_MUSIC_ENABLED, GMPF_GET_SYSTEM_TEMPERATURE, GMPF_SAVE_POWER_ON_AK_FLAG,
            GMPF_GET_POWER_ON_AK_FLAG, GMPF_TEMPORARY_SWITCH_TRIGGER, GMPF_GET_AUTO_REVERSE, GMPF_SET_AUTO_REVERSE,
            GMPF_SET_ACC_TRIGGER_AK, GMPF_GET_ACC_TRIGGER_AK, GMPF_SET_ANG_TRIGGER_AF, GMPF_GET_ANG_TRIGGER_AF,
            GMPF_GET_SIGNAL_STATUS, GMPF_GET_HDR_TYPE, GMPF_GET_EARC_ENABLE_STATE, GMPF_SET_EARC_ENABLE,
            GMPF_GET_HDMI_RANGE, GMPF_SET_HDMI_RANGE, GMPF_GET_CEC_WAKE_UP_STATE, GMPF_SET_CEC_WAKE_UP,
            GMPF_GET_GAME_MODE_OPTION, GMPF_SET_GAME_MODE_OPTION, GMPF_GET_HDR_ENABLE, GMPF_SET_HDR_ENABLE,
            GMPF_GET_UCD_LEVEL, GMPF_SET_UCD_LEVEL, GMPF_RESET_PQ_SETTINGS, GMPF_SET_DISPLAY_AREA,
            GMPF_SET_EDID_VERSION, GMPF_GET_EDID_VERSION, GMPF_GET_HDMI_INFO, GMPF_GET_ASPECT_RATIO,
            GMPF_SET_ASPECT_RATIO, GMPF_GET_PICTURE_MODE, GMPF_SET_PICTURE_MODE, GMPF_GET_MEMC_LEVEL,
            GMPF_SET_MEMC_LEVEL, GMPF_GET_3DNR, GMPF_SET_3DNR, GMPF_GET_COLOR_TEMP_BLUE_OFFSET,
            GMPF_SET_COLOR_TEMP_BLUE_OFFSET, GMPF_GET_COLOR_TEMP_GREEN_OFFSET, GMPF_SET_COLOR_TEMP_GREEN_OFFSET, GMPF_GET_COLOR_TEMP_RED_OFFSET,
            GMPF_SET_COLOR_TEMP_RED_OFFSET, GMPF_GET_COLOR_TEMP_BLUE_GAIN, GMPF_SET_COLOR_TEMP_BLUE_GAIN, GMPF_GET_COLOR_TEMP_GREEN_GAIN,
            GMPF_SET_COLOR_TEMP_GREEN_GAIN, GMPF_GET_COLOR_TEMP_RED_GAIN, GMPF_SET_COLOR_TEMP_RED_GAIN, GMPF_GET_COLOR_TEMPERATURE,
            GMPF_SET_COLOR_TEMPERATURE, GMPF_GET_SHARPNESS, GMPF_SET_SHARPNESS, GMPF_GET_SATURATION,
            GMPF_SET_SATURATION, GMPF_GET_BRIGHTNESS, GMPF_SET_BRIGHTNESS, GMPF_GET_CONTRAST,
            GMPF_SET_CONTRAST, GMPF_GET_CURRENT_INPUT_SOURCE, GMPF_SWITCH_INPUT_SOURCE_WITH_CALLING_PID);

    /** The calls of IGmpf2 that this firmware has. */
    static final List<HidlCode> IGMPF2 = List.of(
            GMPF2_GET_GAME_MODE_PROP, GMPF2_SET_GAME_MODE_TYPE, GMPF2_SET_GAME_MODE_STATE, GMPF2_GET_POWER_SUPPLY_VOLTAGE,
            GMPF2_GET_AUTO_ECO_MODE, GMPF2_GET_COPOWER_BATTERY_LEVEL, GMPF2_GET_COPOWER_DEVICE_TYPE, GMPF2_GET_POWER_ON_AF_USE_DISTANCE,
            GMPF2_SET_POWER_ON_AF_USE_DISTANCE, GMPF2_SET_SLIDE_FUNC, GMPF2_GET_SLIDE_FUNC, GMPF2_GET_IS_AUTO_ATMOSPHERE_LIGHT,
            GMPF2_GET_CONVEX_LENS_TYPE, GMPF2_GET_STAND_VERTICAL_ANGLE, GMPF2_IS_CONVEX_LENS_IN, GMPF2_SET_PUSH_PULL_SCREEN_STATE,
            GMPF2_GET_SCREEN_ROTATION_INFO, GMPF2_SET_SCREEN_ROTATION, GMPF2_GET_ALLM_STATUS, GMPF2_GET_ALLM_ENABLE_STATE,
            GMPF2_GET_TV_GAMMA_LEVEL, GMPF2_SET_TV_GAMMA_LEVEL, GMPF2_GET_TV_DYNAMIC_CONTRAST_ENABLE, GMPF2_SET_TV_DYNAMIC_CONTRAST_ENABLE);
}
