// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * GmpfCall: the allow list (every transaction the app can produce) of LumenProjector (AidlWire on lumen-hal AidlTransport), a top-level type since the HAL codes became HalCodes constants
 * (devices/g0130/hal/codes.tsv). Each code is a HalCodes constant; the rules of the packages (./gradlew :image-plan:appRules) prove that it is the stock method named here.
 */
package org.lumen.projector.hal;

import org.lumen.hal.AidlTransport;

/**
 * The complete list of transactions this app can produce: (interface, code, stub method). Codes are the
 * absolute transaction codes of the stock proxies (aidl_codes.tsv). null interface = meta call, valid on any.
 */
enum GmpfCall implements AidlTransport.Method {
    GET_INTERFACE_VERSION(null, HalCodes.META_GET_INTERFACE_VERSION, "getInterfaceVersion"),
    GET_INTERFACE_HASH(null, HalCodes.META_GET_INTERFACE_HASH, "getInterfaceHash"),
    SET_PROJECTOR_PUT_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_PROJECTOR_PUT_MODE, "setProjectorPutMode"),
    GET_PROJECTOR_PUT_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_PROJECTOR_PUT_MODE, "getProjectorPutMode"),
    SET_DLP_LUMENS_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_DLP_LUMENS_MODE, "setDlpLumensMode"),
    GET_DLP_LUMENS_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_DLP_LUMENS_MODE, "getDlpLumensMode"),
    SET_DLP_LUMENS_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_SET_DLP_LUMENS_LEVEL, "setDlpLumensLevel"),
    GET_DLP_LUMENS_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_GET_DLP_LUMENS_LEVEL, "getDlpLumensLevel"),
    IS_VIDEO_PLAYING(GmpfIface.DISPLAY, HalCodes.DM_IS_VIDEO_PLAYING, "isVideoPlaying"),
    // Lumen Core stereo (display/RuntimeStereo): the runtime 3D the stock HB hides (support_3D=0), 1 off / 2 SBS / 3 TB only
    ENABLE_3D(GmpfIface.DISPLAY, HalCodes.DM_ENABLE_3D, "enable3D", "1|2|3"),
    GET_CURRENT_3D_FORMAT(GmpfIface.DISPLAY, HalCodes.DM_GET_CURRENT_3D_FORMAT, "getCurrent3DFormat"),
    SET_CORRECT_KEYSTONE_FULL_PIONT(GmpfIface.DISPLAY, HalCodes.DM_SET_CORRECT_KEYSTONE_FULL_PIONT, "setCorrectKeystoneFullPiont"),
    GET_CORRECT_KEYSTONE_FULL_PIONT(GmpfIface.DISPLAY, HalCodes.DM_GET_CORRECT_KEYSTONE_FULL_PIONT, "getCorrectKeystoneFullPiont"),
    SET_SCREEN_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_SCREEN_ON_OFF, "setScreenOnOff"),
    SET_SCREEN_ON_OFF_WITH_ACTION(GmpfIface.DISPLAY, HalCodes.DM_SET_SCREEN_ON_OFF_WITH_ACTION, "setScreenOnOffWithAction"),
    GET_SCREEN_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_SCREEN_ON_OFF, "getScreenOnOff"),
    CORRECT_KEYSTONE_RESET(GmpfIface.DISPLAY, HalCodes.DM_CORRECT_KEYSTONE_RESET, "correctKeystoneReset"),
    SET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_ON_OFF, "setHumanDetectOnOff"),
    GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),
    ZOOM_CONTROL(GmpfIface.DISPLAY, HalCodes.DM_ZOOM_CONTROL, "zoomControl"),
    CHECK_TRAPEZOID_COORDINATE(GmpfIface.DISPLAY, HalCodes.DM_CHECK_TRAPEZOID_COORDINATE, "checkTrapezoidCoordinate"),
    SET_HUMAN_DETECT_SCREEN_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_SCREEN_ON_OFF, "setHumanDetectScreenOnOff"),
    GET_HUMAN_DETECT_SCREEN_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_SCREEN_ON_OFF, "getHumanDetectScreenOnOff"),
    UI_AK_DISPLAY(GmpfIface.DISPLAY, HalCodes.DM_UI_AK_DISPLAY, "uiAkDisplay"),
    TRANSLATION_KST(GmpfIface.DISPLAY, HalCodes.DM_TRANSLATION_KST, "translationKst"),
    SET_GAME_MODE_OPTION(GmpfIface.DISPLAY, HalCodes.DM_SET_GAME_MODE_OPTION, "setGameModeOption"),
    GET_GAME_MODE_OPTION(GmpfIface.DISPLAY, HalCodes.DM_GET_GAME_MODE_OPTION, "getGameModeOption"),
    GET_CURRENT_KEYSTONE_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_CURRENT_KEYSTONE_MODE, "getCurrentKeystoneMode"),
    SWITCH_KEYSTONE_MODE(GmpfIface.DISPLAY, HalCodes.DM_SWITCH_KEYSTONE_MODE, "switchKeystoneMode"),
    ZOOM_START(GmpfIface.DISPLAY, HalCodes.DM_ZOOM_START, "zoomStart"),
    ZOOM_FINISH(GmpfIface.DISPLAY, HalCodes.DM_ZOOM_FINISH, "zoomFinish"),
    SET_OPTICAL_ZOOM_STEP(GmpfIface.DISPLAY, HalCodes.DM_SET_OPTICAL_ZOOM_STEP, "setOpticalZoomStep"),
    SET_DIGITAL_ZOOM_STEP(GmpfIface.DISPLAY, HalCodes.DM_SET_DIGITAL_ZOOM_STEP, "setDigitalZoomStep"),
    GET_ZOOM_STEP_RANGE(GmpfIface.DISPLAY, HalCodes.DM_GET_ZOOM_STEP_RANGE, "getZoomStepRange"),
    GET_CURRENT_ZOOM_STEP2(GmpfIface.DISPLAY, HalCodes.DM_GET_CURRENT_ZOOM_STEP2, "getCurrentZoomStep2"),
    SWITCH_DISP_COLOR_SPACE(GmpfIface.DISPLAY, HalCodes.DM_SWITCH_DISP_COLOR_SPACE, "switchDispColorSpace"),
    GET_DISP_COLOR_SPACE(GmpfIface.DISPLAY, HalCodes.DM_GET_DISP_COLOR_SPACE, "getDispColorSpace"),
    SET_GAME_MODE_STATE(GmpfIface.DISPLAY, HalCodes.DM_SET_GAME_MODE_STATE, "setGameModeState"),
    SET_GAME_MODE_TYPE(GmpfIface.DISPLAY, HalCodes.DM_SET_GAME_MODE_TYPE, "setGameModeType"),
    GET_GAME_MODE_PROP(GmpfIface.DISPLAY, HalCodes.DM_GET_GAME_MODE_PROP, "getGameModeProp"),
    GET_OUTPUT_TIMING_INFO(GmpfIface.DISPLAY, HalCodes.DM_GET_OUTPUT_TIMING_INFO, "getOutputTimingInfo"),
    SET_LENS_DISP_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_LENS_DISP_MODE, "setLensDispMode"),
    GET_LENS_DISP_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_LENS_DISP_MODE, "getLensDispMode"),
    SET_DYNAMIC_BLACK_TYPE(GmpfIface.DISPLAY, HalCodes.DM_SET_DYNAMIC_BLACK_TYPE, "setDynamicBlackType"),
    GET_DYNAMIC_BLACK_TYPE(GmpfIface.DISPLAY, HalCodes.DM_GET_DYNAMIC_BLACK_TYPE, "getDynamicBlackType"),
    GET_DISP_OUTPUT_FPS(GmpfIface.DISPLAY, HalCodes.DM_GET_DISP_OUTPUT_FPS, "getDispOutputFps"),           // game bar FPS overlay with VRR on
    SET_KST_PREPARE(GmpfIface.DISPLAY, HalCodes.DM_SET_KST_PREPARE, "setKstPrepare"),
    SET_OPTICAL_ZOOM_LIMIT_STEP(GmpfIface.DISPLAY, HalCodes.DM_SET_OPTICAL_ZOOM_LIMIT_STEP, "SetOpticalZoomLimitStep"),
    GET_CURRENT_ZOOM_LIMIT_STEP(GmpfIface.DISPLAY, HalCodes.DM_GET_CURRENT_ZOOM_LIMIT_STEP, "GetCurrentZoomLimitStep"),
    GET_RAINBOW_REDUCTION_STATUS(GmpfIface.DISPLAY, HalCodes.DM_GET_RAINBOW_REDUCTION_STATUS, "getRainbowReductionStatus"), // dapengfhm tree
    SET_RAINBOW_REDUCTION_STATUS(GmpfIface.DISPLAY, HalCodes.DM_SET_RAINBOW_REDUCTION_STATUS, "setRainbowReductionStatus"),
    // the wall colour adaptation (apps/core/lumen-wallcolor, 2026-11-19): the four stock calls, never 111 / 112 / 113 / 122
    START_AUTO_COLOR(GmpfIface.DISPLAY, HalCodes.DM_START_AUTO_COLOR, "startAutoColor"),
    SET_AUTO_COLOR_DEFAULT(GmpfIface.DISPLAY, HalCodes.DM_SET_AUTO_COLOR_DEFAULT, "setAutoColorDefault"),
    SET_AUTO_COLOR_CALIBRATION(GmpfIface.DISPLAY, HalCodes.DM_SET_AUTO_COLOR_CALIBRATION, "setAutoColorCalibration"),
    SET_AE_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_AE_ON_OFF, "setAEOnOff"),
    SET_AUDIO_OUTPUT(GmpfIface.AUDIO, HalCodes.AM_SET_AUDIO_OUTPUT, "setAudioOutput"),
    GET_AUDIO_OUTPUT(GmpfIface.AUDIO, HalCodes.AM_GET_AUDIO_OUTPUT, "getAudioOutput"),
    SET_SOUNDEFFECT(GmpfIface.AUDIO, HalCodes.AM_SET_SOUNDEFFECT, "setSoundeffect"),
    GET_SOUNDEFFECT(GmpfIface.AUDIO, HalCodes.AM_GET_SOUNDEFFECT, "getSoundeffect"),
    SET_AUTO_SOUNDEFFECT(GmpfIface.AUDIO, HalCodes.AM_SET_AUTO_SOUNDEFFECT, "setAutoSoundeffect"),
    SET_PEQ_ENABLE(GmpfIface.AUDIO, HalCodes.AM_SET_PEQ_ENABLE, "SetPEQEnable"),
    SET_PEQ(GmpfIface.AUDIO, HalCodes.AM_SET_PEQ, "SetPEQ"),
    SET_POWER_ON_MODE(GmpfIface.FACTORY, HalCodes.FM_SET_POWER_ON_MODE, "setPowerOnMode"),
    GET_POWER_ON_MODE(GmpfIface.FACTORY, HalCodes.FM_GET_POWER_ON_MODE, "getPowerOnMode"),
    SAVE_POWER_ON_AK_FLAG(GmpfIface.FACTORY, HalCodes.FM_SAVE_POWER_ON_AK_FLAG, "savePowerOnAKFlag"),
    GET_POWER_ON_AK_FLAG(GmpfIface.FACTORY, HalCodes.FM_GET_POWER_ON_AK_FLAG, "getPowerOnAKFlag"),
    SWITCH_INPUT_SOURCE(GmpfIface.TV, HalCodes.TV_SWITCH_INPUT_SOURCE, "switchInputSource"),
    GET_CURRENT_INPUT_SOURCE(GmpfIface.TV, HalCodes.TV_GET_CURRENT_INPUT_SOURCE, "getCurrentInputSource"),
    SET_CONTRAST(GmpfIface.TV, HalCodes.TV_SET_CONTRAST, "setContrast"),
    GET_CONTRAST(GmpfIface.TV, HalCodes.TV_GET_CONTRAST, "getContrast"),
    SET_BRIGHTNESS(GmpfIface.TV, HalCodes.TV_SET_BRIGHTNESS, "setBrightness"),
    GET_BRIGHTNESS(GmpfIface.TV, HalCodes.TV_GET_BRIGHTNESS, "getBrightness"),
    SET_SATURATION(GmpfIface.TV, HalCodes.TV_SET_SATURATION, "setSaturation"),
    GET_SATURATION(GmpfIface.TV, HalCodes.TV_GET_SATURATION, "getSaturation"),
    SET_SHARPNESS(GmpfIface.TV, HalCodes.TV_SET_SHARPNESS, "setSharpness"),
    GET_SHARPNESS(GmpfIface.TV, HalCodes.TV_GET_SHARPNESS, "getSharpness"),
    SET_COLOR_TEMP_RED_GAIN(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_RED_GAIN, "setColorTempRedGain"),
    GET_COLOR_TEMP_RED_GAIN(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_RED_GAIN, "getColorTempRedGain"),
    SET_COLOR_TEMP_GREEN_GAIN(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_GREEN_GAIN, "setColorTempGreenGain"),
    GET_COLOR_TEMP_GREEN_GAIN(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_GREEN_GAIN, "getColorTempGreenGain"),
    SET_COLOR_TEMP_BLUE_GAIN(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_BLUE_GAIN, "setColorTempBlueGain"),
    GET_COLOR_TEMP_BLUE_GAIN(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_BLUE_GAIN, "getColorTempBlueGain"),
    SET_COLOR_TEMP_RED_OFFSET(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_RED_OFFSET, "setColorTempRedOffset"),
    GET_COLOR_TEMP_RED_OFFSET(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_RED_OFFSET, "getColorTempRedOffset"),
    SET_COLOR_TEMP_GREEN_OFFSET(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_GREEN_OFFSET, "setColorTempGreenOffset"),
    GET_COLOR_TEMP_GREEN_OFFSET(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_GREEN_OFFSET, "getColorTempGreenOffset"),
    SET_COLOR_TEMP_BLUE_OFFSET(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_BLUE_OFFSET, "setColorTempBlueOffset"),
    GET_COLOR_TEMP_BLUE_OFFSET(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_BLUE_OFFSET, "getColorTempBlueOffset"),
    SET_3DNR(GmpfIface.TV, HalCodes.TV_SET_3DNR, "set3DNR"),
    GET_3DNR(GmpfIface.TV, HalCodes.TV_GET_3DNR, "get3DNR"),
    SET_MEMC_LEVEL(GmpfIface.TV, HalCodes.TV_SET_MEMC_LEVEL, "setMemcLevel"),
    GET_MEMC_LEVEL(GmpfIface.TV, HalCodes.TV_GET_MEMC_LEVEL, "getMemcLevel"),
    SET_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_SET_PICTURE_MODE, "setPictureMode"),
    GET_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_GET_PICTURE_MODE, "getPictureMode"),
    CREATE_NEW_CUSTOM_IMAGE_MODE(GmpfIface.TV, HalCodes.TV_CREATE_NEW_CUSTOM_IMAGE_MODE, "CreateNewCustomImageMode"), // dapengse tree
    DELETE_CUSTOM_IMAGE_MODE(GmpfIface.TV, HalCodes.TV_DELETE_CUSTOM_IMAGE_MODE, "DeleteCustomImageMode"),
    SWITCH_CUSTOM_IMAGE_MODE_MAPPING(GmpfIface.TV, HalCodes.TV_SWITCH_CUSTOM_IMAGE_MODE_MAPPING, "SwitchCustomImageModeMapping"),
    GET_CUSTOM_IMAGE_MODE_MAPPING(GmpfIface.TV, HalCodes.TV_GET_CUSTOM_IMAGE_MODE_MAPPING, "GetCustomImageModeMapping"),
    SET_ASPECT_RATIO(GmpfIface.TV, HalCodes.TV_SET_ASPECT_RATIO, "setAspectRatio"),
    GET_ASPECT_RATIO(GmpfIface.TV, HalCodes.TV_GET_ASPECT_RATIO, "getAspectRatio"),
    GET_HDMI_INFO(GmpfIface.TV, HalCodes.TV_GET_HDMI_INFO, "getHdmiInfo"),
    GET_DISPLAY_AREA(GmpfIface.TV, HalCodes.TV_GET_DISPLAY_AREA, "getDisplayArea"),
    RESTORE_WIN_BY_ASP_RATIO(GmpfIface.TV, HalCodes.TV_RESTORE_WIN_BY_ASP_RATIO, "restoreWinByAspRatio"),
    GET_SIGNAL_STATUS(GmpfIface.TV, HalCodes.TV_GET_SIGNAL_STATUS, "getSignalStatus"),
    GET_EDID_VERSION(GmpfIface.TV, HalCodes.TV_GET_EDID_VERSION, "getEdidVersion"),
    SET_EDID_VERSION(GmpfIface.TV, HalCodes.TV_SET_EDID_VERSION, "setEdidVersion"),
    SET_UCD_LEVEL(GmpfIface.TV, HalCodes.TV_SET_UCD_LEVEL, "setUcdLevel"),
    GET_UCD_LEVEL(GmpfIface.TV, HalCodes.TV_GET_UCD_LEVEL, "getUcdLevel"),
    SET_CEC_WAKE_UP(GmpfIface.TV, HalCodes.TV_SET_CEC_WAKE_UP, "setCecWakeUp"),
    GET_CEC_WAKE_UP_STATE(GmpfIface.TV, HalCodes.TV_GET_CEC_WAKE_UP_STATE, "getCecWakeUpState"),
    GET_WAKE_UP_SOURCE(GmpfIface.TV, HalCodes.TV_GET_WAKE_UP_SOURCE, "getWakeUpSource"),
    SET_HDMI_RANGE(GmpfIface.TV, HalCodes.TV_SET_HDMI_RANGE, "setHdmiRange"),
    GET_HDMI_RANGE(GmpfIface.TV, HalCodes.TV_GET_HDMI_RANGE, "getHdmiRange"),
    SET_EARC_ENABLE(GmpfIface.TV, HalCodes.TV_SET_EARC_ENABLE, "setEARCEnable"),
    GET_EARC_ENABLE_STATE(GmpfIface.TV, HalCodes.TV_GET_EARC_ENABLE_STATE, "getEARCEnableState"),
    GET_HDR_TYPE(GmpfIface.TV, HalCodes.TV_GET_HDR_TYPE, "getHdrType"),
    SET_GM_TV_CALLBACK(GmpfIface.TV, HalCodes.TV_SET_GM_TV_CALLBACK, "setGmTvCallback"),
    SET_AUDIO_CALLBACK(GmpfIface.AUDIO, HalCodes.AM_SET_AUDIO_CALLBACK, "setAudioCallback"),
    GET_EARC_STATUS(GmpfIface.TV, HalCodes.TV_GET_EARC_STATUS, "getEARCStatus"),
    GET_HSY_PICTURE_MODE_ENABLE(GmpfIface.TV, HalCodes.TV_GET_HSY_PICTURE_MODE_ENABLE, "getHsyPictureModeEnable"),
    SET_TV_DYNAMIC_CONTRAST_ENABLE(GmpfIface.TV, HalCodes.TV_SET_TV_DYNAMIC_CONTRAST_ENABLE, "setTvDynamicContrastEnable"),
    GET_TV_DYNAMIC_CONTRAST_ENABLE(GmpfIface.TV, HalCodes.TV_GET_TV_DYNAMIC_CONTRAST_ENABLE, "getTvDynamicContrastEnable"),
    SET_TV_GAMMA_LEVEL(GmpfIface.TV, HalCodes.TV_SET_TV_GAMMA_LEVEL, "setTvGammaLevel"),
    GET_TV_GAMMA_LEVEL(GmpfIface.TV, HalCodes.TV_GET_TV_GAMMA_LEVEL, "getTvGammaLevel"),
    SET_HSY_COLOR_MODEL(GmpfIface.TV, HalCodes.TV_SET_HSY_COLOR_MODEL, "setHsyColorModel"),
    GET_HSY_COLOR_MODEL(GmpfIface.TV, HalCodes.TV_GET_HSY_COLOR_MODEL, "getHsyColorModel"),
    SET_HSY_PICTURE_MODE_ENABLE(GmpfIface.TV, HalCodes.TV_SET_HSY_PICTURE_MODE_ENABLE, "setHsyPictureModeEnable"),
    SET_ALLM_ENABLE(GmpfIface.TV, HalCodes.TV_SET_ALLM_ENABLE, "setAllmEnable"),
    GET_ALLM_ENABLE_STATE(GmpfIface.TV, HalCodes.TV_GET_ALLM_ENABLE_STATE, "getAllmEnableState"),
    GET_ALLM_STATUS(GmpfIface.TV, HalCodes.TV_GET_ALLM_STATUS, "getAllmStatus"),
    SET_VRR_MODE_ENABLE(GmpfIface.TV, HalCodes.TV_SET_VRR_MODE_ENABLE, "setVRRModeEnable"),              // game bar
    GET_VRR_ENABLE_STATE(GmpfIface.TV, HalCodes.TV_GET_VRR_ENABLE_STATE, "getVRREnableState"),
    SET_GAME_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_SET_GAME_PICTURE_MODE, "setGamePictureMode"),
    GET_GAME_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_GET_GAME_PICTURE_MODE, "getGamePictureMode"),
    SET_DARK_BOOST_ONOFF(GmpfIface.TV, HalCodes.TV_SET_DARK_BOOST_ONOFF, "setDarkBoostOnoff"),
    GET_DARK_BOOST_STATE(GmpfIface.TV, HalCodes.TV_GET_DARK_BOOST_STATE, "getDarkBoostState"),
    RESET_PICTURE_TO_DEFAULT(GmpfIface.TV, HalCodes.TV_RESET_PICTURE_TO_DEFAULT, "ResetPictureToDefault"),
    SET_ONE_OF_MULTI_POINT_WB(GmpfIface.TV, HalCodes.TV_SET_ONE_OF_MULTI_POINT_WB, "setOneOfMultiPointWB"),
    GET_ONE_OF_MULTI_POINT_WB(GmpfIface.TV, HalCodes.TV_GET_ONE_OF_MULTI_POINT_WB, "getOneOfMultiPointWB"),
    TOGGLE_HDR_DY_TONE_MAPPING(GmpfIface.TV, HalCodes.TV_TOGGLE_HDR_DY_TONE_MAPPING, "ToggleHDRDyToneMapping"),
    GET_HDR_DY_TONE_MAPPING_STATUS(GmpfIface.TV, HalCodes.TV_GET_HDR_DY_TONE_MAPPING_STATUS, "GetHDRDyToneMappingStatus"),
    SET_HGIG_MODE(GmpfIface.TV, HalCodes.TV_SET_HGIG_MODE, "setHGiGMode"),                            // game bar HDR settings
    GET_HGIG_MODE(GmpfIface.TV, HalCodes.TV_GET_HGIG_MODE, "getHGiGMode"),                               // signal panel
    GET_AMD_FREE_SYNC_STATE(GmpfIface.TV, HalCodes.TV_GET_AMD_FREE_SYNC_STATE, "getAmdFreeSyncState"),   // signal panel
    GET_DOLBY_VISION_PIC_MODE(GmpfIface.TV, HalCodes.TV_GET_DOLBY_VISION_PIC_MODE, "getDolbyVisionPicMode"), // signal panel
    GET_EXT_DEC_INFO(GmpfIface.TV, HalCodes.TV_GET_EXT_DEC_INFO, "getExtDecInfo"),                       // signal panel, the switch below
    TOGGLE_AUTO_MODE(GmpfIface.TV, HalCodes.TV_TOGGLE_AUTO_MODE, "toggleAutoMode", "0,0..1"),            // the automatic change of the picture mode
    GET_HDMI_HW_CONFIG(GmpfIface.TV, HalCodes.TV_GET_HDMI_HW_CONFIG, "getHdmiHwConfig"),                 // signal panel
    GET_ELDER_COLOR_TONE(GmpfIface.TV, HalCodes.TV_GET_ELDER_COLOR_TONE, "getElderColorTone"),        // senior colour
    SET_ELDER_COLOR_TONE(GmpfIface.TV, HalCodes.TV_SET_ELDER_COLOR_TONE, "setElderColorTone"),
    GET_ELDER_COLOR_LEVEL(GmpfIface.TV, HalCodes.TV_GET_ELDER_COLOR_LEVEL, "getElderColorLevel"),
    SET_ELDER_COLOR_LEVEL(GmpfIface.TV, HalCodes.TV_SET_ELDER_COLOR_LEVEL, "setElderColorLevel"),
    GET_MOTION_DETECTION(GmpfIface.MOTION, HalCodes.MD_GET_MOTION_DETECTION, "getMotionDetection"),   // fit to screen size: the tilt (read)
    SET_ANG_TRIGGER_AF(GmpfIface.MOTION, HalCodes.MD_SET_ANG_TRIGGER_AF, "setAngTriggerAF"),
    GET_ANG_TRIGGER_AF(GmpfIface.MOTION, HalCodes.MD_GET_ANG_TRIGGER_AF, "getAngTriggerAF"),
    SET_ACC_TRIGGER_AK(GmpfIface.MOTION, HalCodes.MD_SET_ACC_TRIGGER_AK, "setAccTriggerAK"),
    GET_ACC_TRIGGER_AK(GmpfIface.MOTION, HalCodes.MD_GET_ACC_TRIGGER_AK, "getAccTriggerAK"),
    SET_AUTO_REVERSE(GmpfIface.MOTION, HalCodes.MD_SET_AUTO_REVERSE, "setAutoReverse"),
    GET_AUTO_REVERSE(GmpfIface.MOTION, HalCodes.MD_GET_AUTO_REVERSE, "getAutoReverse"),
    TEMPORARY_SWITCH_TRIGGER(GmpfIface.MOTION, HalCodes.MD_TEMPORARY_SWITCH_TRIGGER, "temporarySwitchTrigger"),
    GO_TO_BOOT_COMPLETED(GmpfIface.POWER, HalCodes.PM_GO_TO_BOOT_COMPLETED, "goToBootCompleted"),
    // the stock sleep: PowerManagerService.xgimiPrepareSleep -> XgimiSmsController.gotoSleep(0, 0) only (power/StrPrepare)
    GO_TO_SLEEP(GmpfIface.POWER, HalCodes.PM_GO_TO_SLEEP, "goToSleep", "0,0"),
    SET_FOCUS_CALLBACK(GmpfIface.FOCUS, HalCodes.PF_SET_FOCUS_CALLBACK, "setFocusCallback"),
    MANUAL_FOCUS(GmpfIface.FOCUS, HalCodes.PF_MANUAL_FOCUS, "manualFocus"),
    POWER_ON_AF_ENABLE(GmpfIface.FOCUS, HalCodes.PF_POWER_ON_AF_ENABLE, "powerOnAFEnable"),
    IS_POWER_ON_AF_ENABLED(GmpfIface.FOCUS, HalCodes.PF_IS_POWER_ON_AF_ENABLED, "isPowerOnAFEnabled"),
    SEND_FOCUS_STATUS(GmpfIface.FOCUS, HalCodes.PF_SEND_FOCUS_STATUS, "sendFocusStatus"),
    AUTO_KST(GmpfIface.FOCUS, HalCodes.PF_AUTO_KST, "autoKst"),
    SET_PROJ_SCREEN_ADP(GmpfIface.FOCUS, HalCodes.PF_SET_PROJ_SCREEN_ADP, "setProjScreenAdp"),
    GET_PROJ_SCREEN_ADP(GmpfIface.FOCUS, HalCodes.PF_GET_PROJ_SCREEN_ADP, "getProjScreenAdp"),
    SET_PROJ_CURTAIN_ADP(GmpfIface.FOCUS, HalCodes.PF_SET_PROJ_CURTAIN_ADP, "setProjCurtainAdp"),
    GET_PROJ_CURTAIN_ADP(GmpfIface.FOCUS, HalCodes.PF_GET_PROJ_CURTAIN_ADP, "getProjCurtainAdp"),
    GET_TOF_DISTANCE(GmpfIface.FOCUS, HalCodes.PF_GET_TOF_DISTANCE, "getTofDistance"),          // fit to screen size: the distance (read)
    NEW_AUTO_KST(GmpfIface.FOCUS, HalCodes.PF_NEW_AUTO_KST, "newAutoKst"),          // 2026-10-29 (9.1): mode 9 / 10 / 11, + 12 hb-t7 (GmpfClient)
    SET_POWER_ON_AF_USE_DISTANCE(GmpfIface.FOCUS, HalCodes.PF_SET_POWER_ON_AF_USE_DISTANCE, "setPowerOnAFUseDistance"),
    GET_POWER_ON_AF_USE_DISTANCE(GmpfIface.FOCUS, HalCodes.PF_GET_POWER_ON_AF_USE_DISTANCE, "getPowerOnAFUseDistance"),
    ENABLE_POWER_ON_MUSIC(GmpfIface.SYSTEM, HalCodes.SM_ENABLE_POWER_ON_MUSIC, "enablePowerOnMusic"),
    IS_POWER_ON_MUSIC_ENABLED(GmpfIface.SYSTEM, HalCodes.SM_IS_POWER_ON_MUSIC_ENABLED, "isPowerOnMusicEnabled"),
    SET_BOOT_ANIM_STATE(GmpfIface.SYSTEM, HalCodes.SM_SET_BOOT_ANIM_STATE, "setBootAnimState"),
    GET_BOOT_ANIM_STATE(GmpfIface.SYSTEM, HalCodes.SM_GET_BOOT_ANIM_STATE, "getBootAnimState"),
    SET_SYSTEM_UI_STATE(GmpfIface.SYSTEM, HalCodes.SM_SET_SYSTEM_UI_STATE, "setSystemUIState"),
    GET_SYSTEM_UI_STATE(GmpfIface.SYSTEM, HalCodes.SM_GET_SYSTEM_UI_STATE, "getSystemUIState"),
    SET_ECO_STATE(GmpfIface.SYSTEM, HalCodes.SM_SET_ECO_STATE, "setEcoState"),
    GET_ECO_STATE(GmpfIface.SYSTEM, HalCodes.SM_GET_ECO_STATE, "getEcoState"),
    SET_SCREEN_ROTATION(GmpfIface.SYSTEM, HalCodes.SM_SET_SCREEN_ROTATION, "setScreenRotation"),
    SET_PUSH_PULL_SCREEN_ON_OFF(GmpfIface.SYSTEM, HalCodes.SM_SET_PUSH_PULL_SCREEN_ON_OFF, "setPushPullScreenOnOff"),
    GET_SCREEN_ROTATION_INFO(GmpfIface.SYSTEM, HalCodes.SM_GET_SCREEN_ROTATION_INFO, "getScreenRotationInfo"),
    SET_PUSH_PULL_SCREEN_STATE(GmpfIface.SYSTEM, HalCodes.SM_SET_PUSH_PULL_SCREEN_STATE, "setPushPullScreenState"),
    // Settings > About (lumen-about AboutHost): the projector hours and the light source hours, read only, as stock
    // newsettings SysInfoRepository.getDeviceUsedTime / getLightUsedTime
    GET_MACHINE_USAGE_TIME(GmpfIface.SYSTEM, HalCodes.SM_GET_MACHINE_USAGE_TIME, "getMachineUsageTime", "1"),
    GET_LIGHT_USAGE_INFO(GmpfIface.DISPLAY, HalCodes.DM_GET_LIGHT_USAGE_INFO, "getLightUsageInfo"),
    GET_SYSTEM_TEMPERATURE(GmpfIface.TEMPERATURE, HalCodes.TM_GET_SYSTEM_TEMPERATURE, "getSystemTemperature");

    final GmpfIface iface;   // null: meta call, valid on any Iface
    final int code;
    final String method;
    /** The argument range the shared transport enforces (AidlTransport, ArgSpec, the allow list's args column), or null. */
    final String args;

    GmpfCall(GmpfIface iface, int code, String method) {
        this(iface, code, method, null);
    }

    GmpfCall(GmpfIface iface, int code, String method, String args) {
        this.iface = iface;
        this.code = code;
        this.method = method;
        this.args = args;
    }

    @Override public AidlTransport.Service iface() { return iface; }
    @Override public int code() { return code; }
    @Override public String method() { return method; }
    @Override public String args() { return args; }
}
