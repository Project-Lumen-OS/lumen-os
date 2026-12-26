// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfFirmware;

/**
 * The allow list: every call that this app can send to the vendor, whichever client asks. A member is the interface, the code by its name in {@link HalCodes}
 * (devices/g0111/hal/codes.tsv), the stock's method, the arguments that it may carry (org.lumen.hal.ArgSpec) and the firmwares that have it, if not all do. The
 * transport takes nothing else and refuses other arguments. ./gradlew :image-plan:appRules holds it to research/allowed_lumenprojector.tsv of the models, row by
 * row, and to the code table of every firmware.
 */
public enum GmpfCall implements AidlTransport.Method {
    GET_INTERFACE_VERSION(null, HalCodes.META_GET_INTERFACE_VERSION, "getInterfaceVersion"),
    GET_INTERFACE_HASH(null, HalCodes.META_GET_INTERFACE_HASH, "getInterfaceHash"),
    CORRECT_KEYSTONE_RESET(GmpfIface.DISPLAY, HalCodes.DM_CORRECT_KEYSTONE_RESET, "correctKeystoneReset"),
    GET_CURRENT_KEYSTONE_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_CURRENT_KEYSTONE_MODE, "getCurrentKeystoneMode"),
    SWITCH_KEYSTONE_MODE(GmpfIface.DISPLAY, HalCodes.DM_SWITCH_KEYSTONE_MODE, "switchKeystoneMode"),
    GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),
    GET_HUMAN_DETECT_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_MODE, "getHumanDetectMode"),
    SET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_ON_OFF, "setHumanDetectOnOff", "0..1"),
    SET_HUMAN_DETECT_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_MODE, "setHumanDetectMode", "0..1"),
    SET_PROJECTOR_PUT_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_PROJECTOR_PUT_MODE, "setProjectorPutMode"),
    GET_PROJECTOR_PUT_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_PROJECTOR_PUT_MODE, "getProjectorPutMode"),
    SET_CORRECT_KEYSTONE_FULL_PIONT(GmpfIface.DISPLAY, HalCodes.DM_SET_CORRECT_KEYSTONE_FULL_PIONT, "setCorrectKeystoneFullPiont"),
    GET_CORRECT_KEYSTONE_FULL_PIONT(GmpfIface.DISPLAY, HalCodes.DM_GET_CORRECT_KEYSTONE_FULL_PIONT, "getCorrectKeystoneFullPiont"),
    CHECK_TRAPEZOID_COORDINATE(GmpfIface.DISPLAY, HalCodes.DM_CHECK_TRAPEZOID_COORDINATE, "checkTrapezoidCoordinate"),
    UI_AK_DISPLAY(GmpfIface.DISPLAY, HalCodes.DM_UI_AK_DISPLAY, "uiAkDisplay", "106..109;113..116;118"),
    SET_AUTO_REVERSE(GmpfIface.MOTION, HalCodes.MD_SET_AUTO_REVERSE, "setAutoReverse"),
    GET_AUTO_REVERSE(GmpfIface.MOTION, HalCodes.MD_GET_AUTO_REVERSE, "getAutoReverse"),
    GET_MOTION_ATTITUDE(GmpfIface.MOTION, HalCodes.MD_GET_MOTION_ATTITUDE, "getMotionAttitude"),
    SET_PUSH_PULL_SCREEN_ON_OFF(GmpfIface.SYSTEM, HalCodes.SM_SET_PUSH_PULL_SCREEN_ON_OFF, "setPushPullScreenOnOff"),
    SET_CONTRAST(GmpfIface.TV, HalCodes.TV_SET_CONTRAST, "setContrast"),
    GET_CONTRAST(GmpfIface.TV, HalCodes.TV_GET_CONTRAST, "getContrast"),
    SET_BRIGHTNESS(GmpfIface.TV, HalCodes.TV_SET_BRIGHTNESS, "setBrightness"),
    GET_BRIGHTNESS(GmpfIface.TV, HalCodes.TV_GET_BRIGHTNESS, "getBrightness"),
    SET_SATURATION(GmpfIface.TV, HalCodes.TV_SET_SATURATION, "setSaturation"),
    GET_SATURATION(GmpfIface.TV, HalCodes.TV_GET_SATURATION, "getSaturation"),
    SET_SHARPNESS(GmpfIface.TV, HalCodes.TV_SET_SHARPNESS, "setSharpness"),
    GET_SHARPNESS(GmpfIface.TV, HalCodes.TV_GET_SHARPNESS, "getSharpness"),
    SET_SOUNDEFFECT(GmpfIface.AUDIO, HalCodes.AM_SET_SOUNDEFFECT, "setSoundeffect"),
    GET_SOUNDEFFECT(GmpfIface.AUDIO, HalCodes.AM_GET_SOUNDEFFECT, "getSoundeffect"),
    MANUAL_FOCUS(GmpfIface.FOCUS, HalCodes.PF_MANUAL_FOCUS, "manualFocus"),
    SEND_FOCUS_STATUS(GmpfIface.FOCUS, HalCodes.PF_SEND_FOCUS_STATUS, "sendFocusStatus"),
    AUTO_KST(GmpfIface.FOCUS, HalCodes.PF_AUTO_KST, "autoKst"),
    NEW_AUTO_KST(GmpfIface.FOCUS, HalCodes.PF_NEW_AUTO_KST, "newAutoKst", "11..12"),
    SET_PROJ_SCREEN_ADP(GmpfIface.FOCUS, HalCodes.PF_SET_PROJ_SCREEN_ADP, "setProjScreenAdp"),
    GET_PROJ_SCREEN_ADP(GmpfIface.FOCUS, HalCodes.PF_GET_PROJ_SCREEN_ADP, "getProjScreenAdp"),
    SET_PROJ_CURTAIN_ADP(GmpfIface.FOCUS, HalCodes.PF_SET_PROJ_CURTAIN_ADP, "setProjCurtainAdp"),
    GET_PROJ_CURTAIN_ADP(GmpfIface.FOCUS, HalCodes.PF_GET_PROJ_CURTAIN_ADP, "getProjCurtainAdp"),
    SET_POWER_ON_AF_USE_DISTANCE(GmpfIface.FOCUS, HalCodes.PF_SET_POWER_ON_AF_USE_DISTANCE, "setPowerOnAFUseDistance"),
    GET_POWER_ON_AF_USE_DISTANCE(GmpfIface.FOCUS, HalCodes.PF_GET_POWER_ON_AF_USE_DISTANCE, "getPowerOnAFUseDistance"),
    SET_ANG_TRIGGER_AF(GmpfIface.MOTION, HalCodes.MD_SET_ANG_TRIGGER_AF, "setAngTriggerAF"),
    SET_ACC_TRIGGER_AK(GmpfIface.MOTION, HalCodes.MD_SET_ACC_TRIGGER_AK, "setAccTriggerAK"),
    GET_ACC_TRIGGER_AK(GmpfIface.MOTION, HalCodes.MD_GET_ACC_TRIGGER_AK, "getAccTriggerAK"),
    SET_POWER_ON_MODE(GmpfIface.FACTORY, HalCodes.FM_SET_POWER_ON_MODE, "setPowerOnMode"),
    GET_POWER_ON_MODE(GmpfIface.FACTORY, HalCodes.FM_GET_POWER_ON_MODE, "getPowerOnMode"),
    SAVE_POWER_ON_AK_FLAG(GmpfIface.FACTORY, HalCodes.FM_SAVE_POWER_ON_AK_FLAG, "savePowerOnAKFlag"),
    GET_POWER_ON_AK_FLAG(GmpfIface.FACTORY, HalCodes.FM_GET_POWER_ON_AK_FLAG, "getPowerOnAKFlag"),
    // HDMI picture, sound path, EDID, range, eARC (HdmiHal), ALLM, game mode (core GameHal)
    SWITCH_INPUT_SOURCE(GmpfIface.TV, HalCodes.TV_SWITCH_INPUT_SOURCE, "switchInputSource"),
    GET_CURRENT_INPUT_SOURCE(GmpfIface.TV, HalCodes.TV_GET_CURRENT_INPUT_SOURCE, "getCurrentInputSource"),
    GET_EDID_VERSION(GmpfIface.TV, HalCodes.TV_GET_EDID_VERSION, "getEdidVersion"),
    SET_EDID_VERSION(GmpfIface.TV, HalCodes.TV_SET_EDID_VERSION, "setEdidVersion"),
    // the HDMI relink (lumen-hdmi HdmiRelink, Mt9681RelinkHost), read only
    GET_SIGNAL_STATUS(GmpfIface.TV, HalCodes.TV_GET_SIGNAL_STATUS, "getSignalStatus", "-"),
    SET_HDMI_RANGE(GmpfIface.TV, HalCodes.TV_SET_HDMI_RANGE, "setHdmiRange"),
    GET_HDMI_RANGE(GmpfIface.TV, HalCodes.TV_GET_HDMI_RANGE, "getHdmiRange"),
    SET_EARC_ENABLE(GmpfIface.TV, HalCodes.TV_SET_EARC_ENABLE, "setEARCEnable"),
    GET_EARC_ENABLE_STATE(GmpfIface.TV, HalCodes.TV_GET_EARC_ENABLE_STATE, "getEARCEnableState"),
    GET_EARC_STATUS(GmpfIface.TV, HalCodes.TV_GET_EARC_STATUS, "getEARCStatus"),
    SET_ALLM_ENABLE(GmpfIface.TV, HalCodes.TV_SET_ALLM_ENABLE, "setAllmEnable"),
    GET_ALLM_ENABLE_STATE(GmpfIface.TV, HalCodes.TV_GET_ALLM_ENABLE_STATE, "getAllmEnableState"),
    SET_AUDIO_OUTPUT(GmpfIface.AUDIO, HalCodes.AM_SET_AUDIO_OUTPUT, "setAudioOutput"),
    GET_AUDIO_OUTPUT(GmpfIface.AUDIO, HalCodes.AM_GET_AUDIO_OUTPUT, "getAudioOutput"),
    SET_GAME_MODE_OPTION(GmpfIface.DISPLAY, HalCodes.DM_SET_GAME_MODE_OPTION, "setGameModeOption"),
    GET_GAME_MODE_OPTION(GmpfIface.DISPLAY, HalCodes.DM_GET_GAME_MODE_OPTION, "getGameModeOption"),
    SET_GAME_MODE_STATE(GmpfIface.DISPLAY, HalCodes.DM_SET_GAME_MODE_STATE, "setGameModeState"),
    SET_GAME_MODE_TYPE(GmpfIface.DISPLAY, HalCodes.DM_SET_GAME_MODE_TYPE, "setGameModeType"),
    GET_GAME_MODE_PROP(GmpfIface.DISPLAY, HalCodes.DM_GET_GAME_MODE_PROP, "getGameModeProp"),
    // the picture page and the level-angle heartbeat of AngleMonitorDialog
    SET_DYNAMIC_BLACK_TYPE(GmpfIface.DISPLAY, HalCodes.DM_SET_DYNAMIC_BLACK_TYPE, "setDynamicBlackType"),
    GET_DYNAMIC_BLACK_TYPE(GmpfIface.DISPLAY, HalCodes.DM_GET_DYNAMIC_BLACK_TYPE, "getDynamicBlackType"),
    // the dynamic black page of XGIMI v1.3.38: the level low 1 / high 3, the subtitle masks (region 0 top,
    // 1 bottom, two points in 1920 x 1080: the typed array words N 2, then per point 1, size 12, x, y) and their reset
    SET_DYNAMIC_BLACK_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_SET_DYNAMIC_BLACK_LEVEL, "setDynamicBlackLevel", "1..3", GmpfFirmware.DYNAMIC_BLACK_LEVEL),
    GET_DYNAMIC_BLACK_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_GET_DYNAMIC_BLACK_LEVEL, "getDynamicBlackLevel", "-", GmpfFirmware.DYNAMIC_BLACK_LEVEL),
    SET_DYNAMIC_BLACK_SUBTITLE_REGION(GmpfIface.DISPLAY, HalCodes.DM_SET_DYNAMIC_BLACK_SUBTITLE_REGION, "setDynamicBlackSubtitleRegion", "0|1,2,1,12,0..1920,0..1080,1,12,0..1920,0..1080", GmpfFirmware.SUBTITLE_MASK),
    GET_DYNAMIC_BLACK_SUBTITLE_REGION(GmpfIface.DISPLAY, HalCodes.DM_GET_DYNAMIC_BLACK_SUBTITLE_REGION, "getDynamicBlackSubtitleRegion", "0|1,2", GmpfFirmware.SUBTITLE_MASK),
    RESET_DYNAMIC_BLACK_SUBTITLE_REGION(GmpfIface.DISPLAY, HalCodes.DM_RESET_DYNAMIC_BLACK_SUBTITLE_REGION, "resetDynamicBlackSubtitleRegion", "-", GmpfFirmware.SUBTITLE_MASK),
    // the colour uniformity adjustment of the keystone page (ColorUniformity): mode 0 basic / 1 professional, cells in the 9 x 12 vendor grid, gains 0..1023 (the editor
    // keeps them within the vendor's range), reset scope 0 = the current mode; the grid write is the stock fallback of
    // a failed cell write (108 typed gains, its range is the editor's clamp)
    GET_USER_COLOR_UNIFORMITY_INFO(GmpfIface.DISPLAY, HalCodes.DM_GET_USER_COLOR_UNIFORMITY_INFO, "getUserColorUniformityInfo", "-", GmpfFirmware.COLOR_UNIFORMITY),
    GET_USER_COLOR_UNIFORMITY_CELL(GmpfIface.DISPLAY, HalCodes.DM_GET_USER_COLOR_UNIFORMITY_CELL, "getUserColorUniformityCell", "0|1,0..8,0..11", GmpfFirmware.COLOR_UNIFORMITY),
    SET_USER_COLOR_UNIFORMITY_CELL(GmpfIface.DISPLAY, HalCodes.DM_SET_USER_COLOR_UNIFORMITY_CELL, "setUserColorUniformityCell", "0|1,1,32,0..8,0..11,1,16,0..1023,0..1023,0..1023", GmpfFirmware.COLOR_UNIFORMITY),
    GET_USER_COLOR_UNIFORMITY_GRID(GmpfIface.DISPLAY, HalCodes.DM_GET_USER_COLOR_UNIFORMITY_GRID, "getUserColorUniformityGrid", "0|1", GmpfFirmware.COLOR_UNIFORMITY),
    SET_USER_COLOR_UNIFORMITY_GRID(GmpfIface.DISPLAY, HalCodes.DM_SET_USER_COLOR_UNIFORMITY_GRID, "setUserColorUniformityGrid", null, GmpfFirmware.COLOR_UNIFORMITY),
    SWITCH_USER_COLOR_UNIFORMITY_MODE(GmpfIface.DISPLAY, HalCodes.DM_SWITCH_USER_COLOR_UNIFORMITY_MODE, "switchUserColorUniformityMode", "0|1", GmpfFirmware.COLOR_UNIFORMITY),
    RESET_USER_COLOR_UNIFORMITY(GmpfIface.DISPLAY, HalCodes.DM_RESET_USER_COLOR_UNIFORMITY, "resetUserColorUniformity", "0|1,0", GmpfFirmware.COLOR_UNIFORMITY),
    IS_KEYSTONE_ADJUSTED(GmpfIface.DISPLAY, HalCodes.DM_IS_KEYSTONE_ADJUSTED, "isKeystoneAdjusted", "0", GmpfFirmware.KEYSTONE_ADJUSTED),
    SET_GM_TV_CALLBACK(GmpfIface.TV, HalCodes.TV_SET_GM_TV_CALLBACK, "setGmTvCallback"),
    SET_AUDIO_CALLBACK(GmpfIface.AUDIO, HalCodes.AM_SET_AUDIO_CALLBACK, "setAudioCallback"),
    // the wall colour adaptation (apps/core/lumen-wallcolor, 2026-11-19): the focus events and the four stock calls
    SET_FOCUS_CALLBACK(GmpfIface.FOCUS, HalCodes.PF_SET_FOCUS_CALLBACK, "setFocusCallback"),
    START_AUTO_COLOR(GmpfIface.DISPLAY, HalCodes.DM_START_AUTO_COLOR, "startAutoColor"),
    SET_AUTO_COLOR_DEFAULT(GmpfIface.DISPLAY, HalCodes.DM_SET_AUTO_COLOR_DEFAULT, "setAutoColorDefault"),
    SET_AUTO_COLOR_CALIBRATION(GmpfIface.DISPLAY, HalCodes.DM_SET_AUTO_COLOR_CALIBRATION, "setAutoColorCalibration"),
    SET_AE_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_AE_ON_OFF, "setAEOnOff"),
    SET_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_SET_PICTURE_MODE, "setPictureMode"),
    GET_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_GET_PICTURE_MODE, "getPictureMode"),
    CREATE_NEW_CUSTOM_IMAGE_MODE(GmpfIface.TV, HalCodes.TV_CREATE_NEW_CUSTOM_IMAGE_MODE, "CreateNewCustomImageMode"),
    DELETE_CUSTOM_IMAGE_MODE(GmpfIface.TV, HalCodes.TV_DELETE_CUSTOM_IMAGE_MODE, "DeleteCustomImageMode"),
    SWITCH_CUSTOM_IMAGE_MODE_MAPPING(GmpfIface.TV, HalCodes.TV_SWITCH_CUSTOM_IMAGE_MODE_MAPPING, "SwitchCustomImageModeMapping"),
    GET_CUSTOM_IMAGE_MODE_MAPPING(GmpfIface.TV, HalCodes.TV_GET_CUSTOM_IMAGE_MODE_MAPPING, "GetCustomImageModeMapping"),
    SET_ASPECT_RATIO(GmpfIface.TV, HalCodes.TV_SET_ASPECT_RATIO, "setAspectRatio", "0..2;4..6"),
    GET_ASPECT_RATIO(GmpfIface.TV, HalCodes.TV_GET_ASPECT_RATIO, "getAspectRatio", "-"),
    SET_TV_DYNAMIC_CONTRAST_ENABLE(GmpfIface.TV, HalCodes.TV_SET_TV_DYNAMIC_CONTRAST_ENABLE, "setTvDynamicContrastEnable"),
    GET_TV_DYNAMIC_CONTRAST_ENABLE(GmpfIface.TV, HalCodes.TV_GET_TV_DYNAMIC_CONTRAST_ENABLE, "getTvDynamicContrastEnable"),
    TEMPORARY_SWITCH_TRIGGER(GmpfIface.MOTION, HalCodes.MD_TEMPORARY_SWITCH_TRIGGER, "temporarySwitchTrigger"),
    SET_MOTION_A_CAL_ENABLE(GmpfIface.MOTION, HalCodes.MD_SET_MOTION_A_CAL_ENABLE, "setMotionACalEnable"),
    // the whole stock keystone reset, the light source level, the zoom and lens shift screen. 11, 88 and 3 are banned for
    // every other app and allowed here with these arguments only (devices/g0111/research/unbanned_lumenprojector.tsv)
    CORRECT_KEYSTONE(GmpfIface.DISPLAY, HalCodes.DM_CORRECT_KEYSTONE, "correctKeystone", "50"),
    ZOOM_CONTROL(GmpfIface.DISPLAY, HalCodes.DM_ZOOM_CONTROL, "zoomControl", "5,10;11,10;12,10;13,10;18,1"),
    // 18..21 the fine press of the shift page (the counted twin of 1..4, SHIFT_FINE_STEPS motor steps), 9 / 10 the
    // lens memory recall without autofocus (the hall aims of the vendor's own recall, NimbleOpt_Process)
    SET_TILT_SHIFT_MOVE(GmpfIface.FOCUS, HalCodes.PF_SET_TILT_SHIFT_MOVE, "setTiltShiftMove", "1..5,f:0;9..10,f:-5000..5000;13,f:0;18..21,f:20"),
    // 11 only as the Boost step of stock BrightnessCell (setLedLevel(11) after setLensDispMode(1))
    SET_DLP_LUMENS_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_SET_DLP_LUMENS_LEVEL, "setDlpLumensLevel", "1..11"),
    GET_DLP_LUMENS_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_GET_DLP_LUMENS_LEVEL, "getDlpLumensLevel", "-"),
    // Dynamic laser (beta): the light at n/1000 (SysSettingLevel -1) or back at the user's
    // level 0..10, always bSave 0 (runtime only: the vendor skips every database branch), white balance and low
    // power kept, the current lumens mode (DM 5); UserLumensLvlCfg_st words (GmpfParcels.userLight)
    SET_USER_LUMENS_MODE_AND_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_SET_USER_LUMENS_MODE_AND_LEVEL, "setUserLumensModeAndLevel", "0..31,1,80,1,52,-1,0..1000,1,36,-1,-1,-1,-1,-1,-1,-1,-1,0,0,0,0,0;0..31,1,80,1,52,0..10,0,1,36,-1,-1,-1,-1,-1,-1,-1,-1,0,0,0,0,0"),
    GET_LENS_DISP_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_LENS_DISP_MODE, "getLensDispMode", "-"),
    // the stock Boost (BrightnessCell.startBoostMode / exitBoostMode, support_brightness_boost 2:
    // GmDisplayManager.setLensDispMode 1 / 0) and its IMAX refusal (GmDisplayManager.isImaxVideoPlaying = GmTvManager
    // 127), on the models whose stock has the Boost (StockLight)
    SET_LENS_DISP_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_LENS_DISP_MODE, "setLensDispMode", "0..1"),
    IS_IMAX_VIDEO_PLAYING(GmpfIface.TV, HalCodes.TV_IS_IMAX_VIDEO_PLAYING, "isImaxVideoPlaying", "-"),
    // the answer of stock SystemUI IMaxHelper.handleEvent to the vendor's TV event 18 IMAX_LOGO_ON /
    // IMAX_LOGO_OFF (GmDisplayManager.switchDisplayImax(true)); true only, the vendor closes IMAX itself
    SWITCH_DISPLAY_IMAX(GmpfIface.TV, HalCodes.TV_SWITCH_DISPLAY_IMAX, "switchDisplayImax", "1"),
    // the stock dynamic black level tuning (image_mode_vibrant_correct, VibrantCorrectDialog:
    // GmDisplayManager.get / setVibrantHDRXCoeff, -0.02..0.02 in steps of 1/2000)
    GET_VIBRANT_HDRX_COEFF(GmpfIface.DISPLAY, HalCodes.DM_GET_VIBRANT_HDRX_COEFF, "getVibrantHDRXCoeff", "-"),
    SET_VIBRANT_HDRX_COEFF(GmpfIface.DISPLAY, HalCodes.DM_SET_VIBRANT_HDRX_COEFF, "setVibrantHDRXCoeff", "d:-0.02..0.02"),
    ZOOM_START(GmpfIface.DISPLAY, HalCodes.DM_ZOOM_START, "zoomStart", "0"),
    ZOOM_FINISH(GmpfIface.DISPLAY, HalCodes.DM_ZOOM_FINISH, "zoomFinish", "0"),
    SET_OPTICAL_ZOOM_STEP(GmpfIface.DISPLAY, HalCodes.DM_SET_OPTICAL_ZOOM_STEP, "setOpticalZoomStep", "0..200"),
    SET_DIGITAL_ZOOM_STEP(GmpfIface.DISPLAY, HalCodes.DM_SET_DIGITAL_ZOOM_STEP, "setDigitalZoomStep", "-200..200"),
    GET_ZOOM_STEP_RANGE(GmpfIface.DISPLAY, HalCodes.DM_GET_ZOOM_STEP_RANGE, "getZoomStepRange", "-"),
    GET_CURRENT_ZOOM_STEP2(GmpfIface.DISPLAY, HalCodes.DM_GET_CURRENT_ZOOM_STEP2, "getCurrentZoomStep2", "-"),
    SET_KST_PREPARE(GmpfIface.DISPLAY, HalCodes.DM_SET_KST_PREPARE, "setKstPrepare", "0..1,0..2"),
    SET_OPTICAL_ZOOM_LIMIT_STEP(GmpfIface.DISPLAY, HalCodes.DM_SET_OPTICAL_ZOOM_LIMIT_STEP, "SetOpticalZoomLimitStep", "-16..0"),
    GET_CURRENT_ZOOM_LIMIT_STEP(GmpfIface.DISPLAY, HalCodes.DM_GET_CURRENT_ZOOM_LIMIT_STEP, "GetCurrentZoomLimitStep", "-"),
    AUTO_FOCUS(GmpfIface.FOCUS, HalCodes.PF_AUTO_FOCUS, "autoFocus", "47"),
    GET_SHIFT_PROFESSIONAL_MODE(GmpfIface.FOCUS, HalCodes.PF_GET_SHIFT_PROFESSIONAL_MODE, "getShiftProfessionalMode", "-"),
    SET_TILT_SHIFT_KST_ALG_INFO(GmpfIface.FOCUS, HalCodes.PF_SET_TILT_SHIFT_KST_ALG_INFO, "setTiltShiftKstAlgInfo", "-"),
    SET_TILT_SHIFT_COMPENSATION(GmpfIface.FOCUS, HalCodes.PF_SET_TILT_SHIFT_COMPENSATION, "setTiltShiftCompensation", "-"),
    GET_UITILT_SHIFT_SWITH_STATUS(GmpfIface.FOCUS, HalCodes.PF_GET_UITILT_SHIFT_SWITH_STATUS, "getUitiltShiftSwithStatus", "0..1", GmpfFirmware.SHIFT_PAGE),
    /** the same flag on the RS30 Ultra v1.2.5 table (GmpfFirmware.SHIFT_PAGE_107) */
    GET_UITILT_SHIFT_SWITH_STATUS_V125(GmpfIface.FOCUS, HalCodes.PF_GET_UITILT_SHIFT_SWITH_STATUS_V125, "getUitiltShiftSwithStatus", "0..1", GmpfFirmware.SHIFT_PAGE_107),
    SET_PUSH_PULL_SCREEN_STATE(GmpfIface.SYSTEM, HalCodes.SM_SET_PUSH_PULL_SCREEN_STATE, "setPushPullScreenState", "0..1"),
    // the stock X50 game menu (xhplayer GameModeApi / OtherViewModel / FpsCell, core GameHal), 
    // gated in core GameWrites: no setter before its getter answered in range this boot, every write read back.
    SET_VRR_MODE_ENABLE(GmpfIface.TV, HalCodes.TV_SET_VRR_MODE_ENABLE, "setVRRModeEnable", "0..1,1..3"),
    GET_VRR_ENABLE_STATE(GmpfIface.TV, HalCodes.TV_GET_VRR_ENABLE_STATE, "getVRREnableState", "1..3"),
    SET_GAME_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_SET_GAME_PICTURE_MODE, "setGamePictureMode", "0..4,1..3"),
    GET_GAME_PICTURE_MODE(GmpfIface.TV, HalCodes.TV_GET_GAME_PICTURE_MODE, "getGamePictureMode", "1..3"),
    SET_DARK_BOOST_ONOFF(GmpfIface.TV, HalCodes.TV_SET_DARK_BOOST_ONOFF, "setDarkBoostOnoff", "0..1,0..4,1..3"),
    GET_DARK_BOOST_STATE(GmpfIface.TV, HalCodes.TV_GET_DARK_BOOST_STATE, "getDarkBoostState", "0..4,1..3"),
    SET_AISR_TYPE(GmpfIface.TV, HalCodes.TV_SET_AISR_TYPE, "setAisrType", "0..1"),
    GET_AISR_TYPE(GmpfIface.TV, HalCodes.TV_GET_AISR_TYPE, "getAisrType", "-"),
    GET_VIDEO_INFO(GmpfIface.TV, HalCodes.TV_GET_VIDEO_INFO, "getVideoInfo", "-"),
    SET_GAMING_SOUND_EFFECT_MODE(GmpfIface.AUDIO, HalCodes.AM_SET_GAMING_SOUND_EFFECT_MODE, "setGamingSoundEffectMode", "190..194"),
    GET_GAMING_SOUND_EFFECT_MODE(GmpfIface.AUDIO, HalCodes.AM_GET_GAMING_SOUND_EFFECT_MODE, "getGamingSoundEffectMode", "-"),
    GET_DISP_OUTPUT_FPS(GmpfIface.DISPLAY, HalCodes.DM_GET_DISP_OUTPUT_FPS, "getDispOutputFps", "-"),
    // the light of the stock "Turn off screen" (com.xgimi.shutdown PowerUtils.shutScreen) and of the power key
    // that gives it back (services.jar kPPowerPress), LightHal through LightSequences; 66 only ever with true
    SET_SCREEN_ON_OFF_WITH_ACTION(GmpfIface.DISPLAY, HalCodes.DM_SET_SCREEN_ON_OFF_WITH_ACTION, "setScreenOnOffWithAction", "0,1;0..1,4"),
    SET_SCREEN_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_SCREEN_ON_OFF, "setScreenOnOff", "0..1"),
    GET_SCREEN_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_SCREEN_ON_OFF, "getScreenOnOff", "-"),
    // the stock sleep (SleepHal): PowerManagerService.xgimiPrepareSleep -> XgimiSmsController.gotoSleep(0, 0), or the
    // light standby of XgimiWindowManagerDomestic (gotoSleep(4, 2) ... wakeUp(2)) when needGotoSleep holds; and the stop before a
    // power off (0, then 1, with mode 0) or a restart (mode 1) of shutdownOrRebootInternal, on a model with the trait halt_stop
    GO_TO_SLEEP(GmpfIface.POWER, HalCodes.PM_GO_TO_SLEEP, "goToSleep", "0..1,0..1;4,2"),
    WAKE_UP(GmpfIface.POWER, HalCodes.PM_WAKE_UP, "wakeUp", "2"),
    GET_BOOT_MODE(GmpfIface.SYSTEM, HalCodes.SM_GET_BOOT_MODE, "getBootMode", "-"),
    GET_PJLINK_ENABLE(GmpfIface.SYSTEM, HalCodes.SM_GET_PJLINK_ENABLE, "getPJlinkEnable", "-"),
    GET_CONSOLE_TYPE(GmpfIface.SYSTEM, HalCodes.SM_GET_CONSOLE_TYPE, "getConsoleType", "-"),
    SET_HUMAN_DETECT_SCREEN_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_SET_HUMAN_DETECT_SCREEN_ON_OFF, "setHumanDetectScreenOnOff", "1"),
    GET_HUMAN_DETECT_SCREEN_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_SCREEN_ON_OFF, "getHumanDetectScreenOnOff", "-"),
    // the RS30's own picture rows, screen displacement and pan-tilt head (ModelMenu.extras, refused on other models)
    SET_MEMC_LEVEL(GmpfIface.TV, HalCodes.TV_SET_MEMC_LEVEL, "setMemcLevel", "0,0..3"),
    GET_MEMC_LEVEL(GmpfIface.TV, HalCodes.TV_GET_MEMC_LEVEL, "getMemcLevel", "0"),
    TOGGLE_FD_BOOST(GmpfIface.TV, HalCodes.TV_TOGGLE_FD_BOOST, "toggleFDBoost", "0,0..1"),
    GET_FD_BOOST_STATUS(GmpfIface.TV, HalCodes.TV_GET_FD_BOOST_STATUS, "getFDBoostStatus", "0"),
    // the original frame's stock timing step where the unit needs it (the TITAN v1.2.99, RealCinema.timingStep) and the
    // read of its stock toast after a refusal, behind PictureGmpf.timingGuard
    SET_OUTPUT_TIMING(GmpfIface.DISPLAY, HalCodes.DM_SET_OUTPUT_TIMING, "setOutputTiming", "6"),
    GET_IMAX_TYPE(GmpfIface.TV, HalCodes.TV_GET_IMAX_TYPE, "getImaxType", "-"),
    TOGGLE_AI_CONTRAST(GmpfIface.TV, HalCodes.TV_TOGGLE_AI_CONTRAST, "toggleAIContrast", "0,0..1"),
    GET_AI_CONTRAST_STATUS(GmpfIface.TV, HalCodes.TV_GET_AI_CONTRAST_STATUS, "getAIContrastStatus", "0"),
    SET_RAINBOW_REDUCTION_STATUS(GmpfIface.DISPLAY, HalCodes.DM_SET_RAINBOW_REDUCTION_STATUS, "setRainbowReductionStatus", "0..1", GmpfFirmware.RAINBOW_REDUCTION),
    GET_RAINBOW_REDUCTION_STATUS(GmpfIface.DISPLAY, HalCodes.DM_GET_RAINBOW_REDUCTION_STATUS, "getRainbowReductionStatus", "-", GmpfFirmware.RAINBOW_REDUCTION),
    // the TITAN rainbow reduction mode (stock dianahy* picture_anti_rbe_mode_standard / _enhanced)
    SET_RAINBOW_REDUCTION_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_SET_RAINBOW_REDUCTION_LEVEL, "setRainbowReductionLevel", "0..1", GmpfFirmware.RAINBOW_REDUCTION),
    GET_RAINBOW_REDUCTION_LEVEL(GmpfIface.DISPLAY, HalCodes.DM_GET_RAINBOW_REDUCTION_LEVEL, "getRainbowReductionLevel", "-", GmpfFirmware.RAINBOW_REDUCTION),
    SWITCH_DISP_COLOR_SPACE(GmpfIface.DISPLAY, HalCodes.DM_SWITCH_DISP_COLOR_SPACE, "switchDispColorSpace", "1..4;7"),
    GET_DISP_COLOR_SPACE(GmpfIface.DISPLAY, HalCodes.DM_GET_DISP_COLOR_SPACE, "getDispColorSpace", "0..3,0..41"),
    // the family's stock picture rows (ProPictureHal)
    SET_DLP_LUMENS_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_DLP_LUMENS_MODE, "setDlpLumensMode", "0;16..17;24"),
    GET_DLP_LUMENS_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_DLP_LUMENS_MODE, "getDlpLumensMode", "-"),
    // the Dolby Vision start of the stock system UI (part video-format, Mt9681VideoFormat)
    SET_DOLBY_DEFAULT_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_DOLBY_DEFAULT_MODE, "setDolbyDefaultMode", "0..1"),
    GET_DOLBY_DEFAULT_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_DOLBY_DEFAULT_MODE, "getDolbyDefaultMode", "-"),
    SET_3DNR(GmpfIface.TV, HalCodes.TV_SET_3DNR, "set3DNR", "0,0..4"),
    GET_3DNR(GmpfIface.TV, HalCodes.TV_GET_3DNR, "get3DNR", "0"),
    SET_UCD_LEVEL(GmpfIface.TV, HalCodes.TV_SET_UCD_LEVEL, "setUcdLevel", "0,0..3"),
    GET_UCD_LEVEL(GmpfIface.TV, HalCodes.TV_GET_UCD_LEVEL, "getUcdLevel", "0"),
    SET_TV_GAMMA_LEVEL(GmpfIface.TV, HalCodes.TV_SET_TV_GAMMA_LEVEL, "setTvGammaLevel", "0,0..8;0,10..12"),
    GET_TV_GAMMA_LEVEL(GmpfIface.TV, HalCodes.TV_GET_TV_GAMMA_LEVEL, "getTvGammaLevel", "0"),
    SET_HSY_PICTURE_MODE_ENABLE(GmpfIface.TV, HalCodes.TV_SET_HSY_PICTURE_MODE_ENABLE, "setHsyPictureModeEnable", "0,0..1"),
    GET_HSY_PICTURE_MODE_ENABLE(GmpfIface.TV, HalCodes.TV_GET_HSY_PICTURE_MODE_ENABLE, "getHsyPictureModeEnable", "0"),
    RESET_PICTURE_TO_DEFAULT(GmpfIface.TV, HalCodes.TV_RESET_PICTURE_TO_DEFAULT, "ResetPictureToDefault", "0,0,1..2;0,-8,0;0,0,393216|458752|851968"),
    TOGGLE_HDRDY_TONE_MAPPING(GmpfIface.TV, HalCodes.TV_TOGGLE_HDRDY_TONE_MAPPING, "ToggleHDRDyToneMapping", "0,0..1"),
    GET_HDRDY_TONE_MAPPING_STATUS(GmpfIface.TV, HalCodes.TV_GET_HDRDY_TONE_MAPPING_STATUS, "GetHDRDyToneMappingStatus", "0"),
    SET_ELDER_COLOR_TONE(GmpfIface.TV, HalCodes.TV_SET_ELDER_COLOR_TONE, "setElderColorTone", "0..1"),
    GET_ELDER_COLOR_TONE(GmpfIface.TV, HalCodes.TV_GET_ELDER_COLOR_TONE, "getElderColorTone", "-"),
    SET_ELDER_COLOR_LEVEL(GmpfIface.TV, HalCodes.TV_SET_ELDER_COLOR_LEVEL, "setElderColorLevel", "0..2"),
    GET_ELDER_COLOR_LEVEL(GmpfIface.TV, HalCodes.TV_GET_ELDER_COLOR_LEVEL, "getElderColorLevel", "-"),
    // the family's colour and screen pages (ColorHal) and the original frame's mutex reads
    SET_COLOR_TEMP_RED_GAIN(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_RED_GAIN, "setColorTempRedGain", "0,0..100"),
    GET_COLOR_TEMP_RED_GAIN(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_RED_GAIN, "getColorTempRedGain", "0"),
    SET_COLOR_TEMP_GREEN_GAIN(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_GREEN_GAIN, "setColorTempGreenGain", "0,0..100"),
    GET_COLOR_TEMP_GREEN_GAIN(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_GREEN_GAIN, "getColorTempGreenGain", "0"),
    SET_COLOR_TEMP_BLUE_GAIN(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_BLUE_GAIN, "setColorTempBlueGain", "0,0..100"),
    GET_COLOR_TEMP_BLUE_GAIN(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_BLUE_GAIN, "getColorTempBlueGain", "0"),
    SET_COLOR_TEMP_RED_OFFSET(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_RED_OFFSET, "setColorTempRedOffset", "0,0..100"),
    GET_COLOR_TEMP_RED_OFFSET(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_RED_OFFSET, "getColorTempRedOffset", "0"),
    SET_COLOR_TEMP_GREEN_OFFSET(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_GREEN_OFFSET, "setColorTempGreenOffset", "0,0..100"),
    GET_COLOR_TEMP_GREEN_OFFSET(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_GREEN_OFFSET, "getColorTempGreenOffset", "0"),
    SET_COLOR_TEMP_BLUE_OFFSET(GmpfIface.TV, HalCodes.TV_SET_COLOR_TEMP_BLUE_OFFSET, "setColorTempBlueOffset", "0,0..100"),
    GET_COLOR_TEMP_BLUE_OFFSET(GmpfIface.TV, HalCodes.TV_GET_COLOR_TEMP_BLUE_OFFSET, "getColorTempBlueOffset", "0"),
    SET_HSY_COLOR_MODEL(GmpfIface.TV, HalCodes.TV_SET_HSY_COLOR_MODEL, "setHsyColorModel", "0,0..2,7,b4:0..100,b3:0..100"),
    GET_HSY_COLOR_MODEL(GmpfIface.TV, HalCodes.TV_GET_HSY_COLOR_MODEL, "getHsyColorModel", "0,0..2,7"),
    SET_ONE_OF_MULTI_POINT_WB(GmpfIface.TV, HalCodes.TV_SET_ONE_OF_MULTI_POINT_WB, "setOneOfMultiPointWB", "5,1,20,5,0..100,0..100,0..100;10,1,20,10,0..100,0..100,0..100;20,1,20,20,0..100,0..100,0..100;30,1,20,30,0..100,0..100,0..100;40,1,20,40,0..100,0..100,0..100;50,1,20,50,0..100,0..100,0..100;60,1,20,60,0..100,0..100,0..100;70,1,20,70,0..100,0..100,0..100;80,1,20,80,0..100,0..100,0..100;90,1,20,90,0..100,0..100,0..100;100,1,20,100,0..100,0..100,0..100"),
    GET_ONE_OF_MULTI_POINT_WB(GmpfIface.TV, HalCodes.TV_GET_ONE_OF_MULTI_POINT_WB, "getOneOfMultiPointWB", "5|10|20|30|40|50|60|70|80|90|100"),
    SET_SCREEN_META_DATA(GmpfIface.TV, HalCodes.TV_SET_SCREEN_META_DATA, "SetScreenMetaData", "1,88,0,0,5..20,80|90|100|110|120|130|140|150|160|170|180|190|200|250|300,0,0,54,0,0,0,0,0,0,0,0,0,0,0,0,0,0"),
    GET_SCREEN_META_DATA(GmpfIface.TV, HalCodes.TV_GET_SCREEN_META_DATA, "GetScreenMetaData", "-"),
    SET_DOLBY_VISION_TMAX(GmpfIface.TV, HalCodes.TV_SET_DOLBY_VISION_TMAX, "setDolbyVisionTmax", "5..20,80|88|90|100|110|120|130|140|150|160|170|180|190|200|250|300"),
    GET_DOLBY_VISION_TMAX_SIZE(GmpfIface.TV, HalCodes.TV_GET_DOLBY_VISION_TMAX_SIZE, "getDolbyVisionTmaxSize", "-"),
    GET_DOLBY_VISION_TMAX_GAIN(GmpfIface.TV, HalCodes.TV_GET_DOLBY_VISION_TMAX_GAIN, "getDolbyVisionTmaxGain", "-"),
    SET_DOLBY_VISION_PIC_MODE(GmpfIface.TV, HalCodes.TV_SET_DOLBY_VISION_PIC_MODE, "setDolbyVisionPicMode", "0|1"),
    TOGGLE_AUTO_MODE(GmpfIface.TV, HalCodes.TV_TOGGLE_AUTO_MODE, "toggleAutoMode", "0,0..1"),
    GET_EXT_DEC_INFO(GmpfIface.TV, HalCodes.TV_GET_EXT_DEC_INFO, "getExtDecInfo", "22,7667814,6488174,6881396,7209071,6357030,7602293,6226031,7798899,7602281,6815843,7471205,0;13,7274598,7143538,7602273,6881318,6881395,6357101,120;12,7274598,7143538,7602273,6881318,6684787,7143533,0"),
    // the signal panel (lumen-signal, Mt9681SignalReader): reads only
    GET_DOLBY_VISION_PIC_MODE(GmpfIface.TV, HalCodes.TV_GET_DOLBY_VISION_PIC_MODE, "getDolbyVisionPicMode", "-"),
    GET_ALLM_STATUS(GmpfIface.TV, HalCodes.TV_GET_ALLM_STATUS, "getAllmStatus", "1..3"),
    GET_HDMI_HW_CONFIG(GmpfIface.TV, HalCodes.TV_GET_HDMI_HW_CONFIG, "getHdmiHwConfig", "1..3"),
    GET_AMD_FREE_SYNC_STATE(GmpfIface.TV, HalCodes.TV_GET_AMD_FREE_SYNC_STATE, "getAmdFreeSyncState", "-"),
    // the game menu's FreeSync item (stock xhplayer OtherViewModel.setAmdFreeSync)
    SET_AMD_FREE_SYNC_STATE(GmpfIface.TV, HalCodes.TV_SET_AMD_FREE_SYNC_STATE, "setAmdFreeSyncState"),
    // the game menu's screen shift (stock xhplayer ScreenOffsetDialog)
    GET_DISPLAY_AREA(GmpfIface.TV, HalCodes.TV_GET_DISPLAY_AREA, "getDisplayArea", "-"),
    SET_DISPLAY_AREA(GmpfIface.TV, HalCodes.TV_SET_DISPLAY_AREA, "setDisplayArea", "0..3840,0..2160,1..3840,1..2160"),
    RESTORE_WIN_BY_ASP_RATIO(GmpfIface.TV, HalCodes.TV_RESTORE_WIN_BY_ASP_RATIO, "restoreWinByAspRatio", "0..2;4..6"),
    GET_HGIG_MODE(GmpfIface.TV, HalCodes.TV_GET_HGIG_MODE, "getHGiGMode", "-"),
    // the game menu's HDR item (stock xhplayer OtherViewModel.setHdrMode, HGiG = 174(0, 0) then 191(true))
    SET_HGIG_MODE(GmpfIface.TV, HalCodes.TV_SET_HGIG_MODE, "setHGiGMode"),
    SET_CUSTOMIZED_3D_LUT(GmpfIface.TV, HalCodes.TV_SET_CUSTOMIZED_3D_LUT, "setCustomized3DLut", "45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3473457,3080245,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3473457,3080243,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3211313,3080241,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3145777,3080240,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3145777,3080244,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3145777,3080249,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3211313,3080240,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3211313,3080244,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3211313,3080245,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3276849,3080244,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3276849,3080245,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3538993,3080248,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3538993,3080249,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3604529,3080240,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145799,3604529,3080241,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145800,3538992,3080241,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145800,3538992,3080242,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101;45,7143471,7602286,7733295,7209061,7274596,3080306,6750328,7143529,6488169,7209071,6881382,3080295,3145800,3538992,3080243,4456520,3080274,6553651,7667820,3145844,6488110,6422645,101"),
    GET_CUSTOMIZED_3D_LUT(GmpfIface.TV, HalCodes.TV_GET_CUSTOMIZED_3D_LUT, "getCustomized3DLut", "-"),
    TRANSLATION_KST(GmpfIface.DISPLAY, HalCodes.DM_TRANSLATION_KST, "translationKst", "1..4,0..1"),
    PANTILT_ELECTRIC_MOVE(GmpfIface.SYSTEM, HalCodes.SM_PANTILT_ELECTRIC_MOVE, "pantiltElectricMove", "3..8,f:0"),
    // the stock iris row (newsettings MiddleWareApi.setIrisRing / getIrisRingValue = GmDisplayManager
    // SetIrisLevel / GetIrisLevel = GmTvManager 199 / 200), the six stock values only
    SET_IRIS_LEVEL(GmpfIface.TV, HalCodes.TV_SET_IRIS_LEVEL, "SetIrisLevel", "0;20;30;35;40;50;55;70"),
    GET_IRIS_LEVEL(GmpfIface.TV, HalCodes.TV_GET_IRIS_LEVEL, "GetIrisLevel", "-"),
    // the stock 3D of the MT9681 family (newsettings PictureRepository.setImage3D / get3dModeToResult, the
    // same code on the X50 1.2.64, TITAN 1.2.99 and RS30 1.1.42 trees; ThreeDHal, Mt9681Stereo). Formats as the stock tree
    // nodes send them: 1 off, 2 side by side, 3 top and bottom, 4 frame packing; 3D to 2D only 2 and 3.
    ENABLE_3D(GmpfIface.DISPLAY, HalCodes.DM_ENABLE_3D, "enable3D", "1..4"),
    ENABLE_3D_TO_2D(GmpfIface.DISPLAY, HalCodes.DM_ENABLE_3D_TO_2D, "enable3DTo2D", "2..3"),
    GET_CURRENT_3D_FORMAT(GmpfIface.DISPLAY, HalCodes.DM_GET_CURRENT_3D_FORMAT, "getCurrent3DFormat", "-"),
    IS_3D_TO_2D_ENABLED(GmpfIface.DISPLAY, HalCodes.DM_IS_3D_TO_2D_ENABLED, "is3DTo2DEnabled", "-"),
    IS_VIDEO_PLAYING(GmpfIface.DISPLAY, HalCodes.DM_IS_VIDEO_PLAYING, "isVideoPlaying", "-"),
    IS_3D_FORMAT_SUPPORTED(GmpfIface.DISPLAY, HalCodes.DM_IS_3D_FORMAT_SUPPORTED, "is3DFormatSupported", "0"),
    GET_OUTPUT_TIMING_INFO(GmpfIface.DISPLAY, HalCodes.DM_GET_OUTPUT_TIMING_INFO, "getOutputTimingInfo", "-"),
    GET_HDR_TYPE(GmpfIface.TV, HalCodes.TV_GET_HDR_TYPE, "getHdrType", "-"),
    // the signal panel's colour space line on XGIMI v1.3.38 (stock signal info OSD), HDMI 1..3
    GET_HDMI_COLOR_SPACE_INFO(GmpfIface.TV, HalCodes.TV_GET_HDMI_COLOR_SPACE_INFO, "getHdmiColorSpaceInfo", "1..3", GmpfFirmware.HDMI_COLOR_SPACE),
    GET_HDMI_INFO(GmpfIface.TV, HalCodes.TV_GET_HDMI_INFO, "getHdmiInfo", "-"),
    // the stock sound page's strong effect (Harman Kardon / DTS Virtual:X) and volume balance (SoundHal)
    GET_DTS_EFFECTS_ENABLE(GmpfIface.AUDIO, HalCodes.AM_GET_DTS_EFFECTS_ENABLE, "getDtsEffectsEnable", "-"),
    SET_DTS_EFFECTS_ENABLE(GmpfIface.AUDIO, HalCodes.AM_SET_DTS_EFFECTS_ENABLE, "setDtsEffectsEnable", "0"),
    GET_SOUND_PROCESS_TYPE(GmpfIface.AUDIO, HalCodes.AM_GET_SOUND_PROCESS_TYPE, "getSoundProcessType", "-"),
    SET_SOUND_PROCESS_TYPE(GmpfIface.AUDIO, HalCodes.AM_SET_SOUND_PROCESS_TYPE, "setSoundProcessType", "2;5"),
    // the equalizer (Mt9681Peq): the filters that the vendor's DTS tuning uses and its Harman Kardon process leaves alone
    SET_PEQ_ENABLE(GmpfIface.AUDIO, HalCodes.AM_SET_PEQ_ENABLE, "SetPEQEnable", "0..1"),
    SET_PEQ(GmpfIface.AUDIO, HalCodes.AM_SET_PEQ, "SetPEQ", "1..13,-120..60,50..20000,5..160"),
    GET_VOLUME_BALANCE_ENABLE(GmpfIface.AUDIO, HalCodes.AM_GET_VOLUME_BALANCE_ENABLE, "getVolumeBalanceEnable", "-"),
    SET_VOLUME_BALANCE_ENABLE(GmpfIface.AUDIO, HalCodes.AM_SET_VOLUME_BALANCE_ENABLE, "setVolumeBalanceEnable", "0..1"),
    GET_SYSTEM_TEMPERATURE(GmpfIface.TEMPERATURE, HalCodes.TM_GET_SYSTEM_TEMPERATURE, "getSystemTemperature", "-"),
    GET_TEMPERATURE_FROM_SENSOR(GmpfIface.TEMPERATURE, HalCodes.TM_GET_TEMPERATURE_FROM_SENSOR, "getTemperatureFromSensor", "2|5"),
    // the stock HDMI-CEC page's wake by HDMI devices (CecHal, CecSequences)
    GET_CEC_WAKE_UP_STATE(GmpfIface.TV, HalCodes.TV_GET_CEC_WAKE_UP_STATE, "getCecWakeUpState", "-"),
    SET_CEC_WAKE_UP(GmpfIface.TV, HalCodes.TV_SET_CEC_WAKE_UP, "setCecWakeUp", "0..1"),
    GET_WAKE_UP_SOURCE(GmpfIface.TV, HalCodes.TV_GET_WAKE_UP_SOURCE, "getWakeUpSource", "-"),
    // the stock picture rotation page (RotateWind: 142 read, 134 clockwise 5 / counter 6 by
    // 0.5 degree, the reset by the session's angle) on all three models, and the stock lens memory of the X50 Ultra and
    // Ultra Max (DataRepository: 111 / 121 reads, 109 save, 108 rename / save again, 110 delete, 107 go there), refused
    // on a gmpf hash whose firmware has not the calls (GmpfFirmware.LENS_MEMORY); 107-110 unbanned for this app only
    GET_SCREEN_ROTATION_INFO(GmpfIface.SYSTEM, HalCodes.SM_GET_SCREEN_ROTATION_INFO, "getScreenRotationInfo", "-"),
    SET_SCREEN_ROTATION(GmpfIface.SYSTEM, HalCodes.SM_SET_SCREEN_ROTATION, "setScreenRotation", "5..6,f:0.5..90"),
    // the stock General page high altitude switch (MoreRepository.setHighAltitudeMode), refused on a model
    // whose ModelMenu does not name settings.high_altitude
    SET_HIGH_ALTITUDE_MODE(GmpfIface.SYSTEM, HalCodes.SM_SET_HIGH_ALTITUDE_MODE, "setHighAltitudeMode", "0..1"),
    GET_HIGH_ALTITUDE_MODE(GmpfIface.SYSTEM, HalCodes.SM_GET_HIGH_ALTITUDE_MODE, "getHighAltitudeMode", "-"),
    // the stock serial port control page (SerialPortControlRepository / MiddleWareApi) and its events
    // (SystemManager 1 setSystemCallback, event 29), refused on a model whose ModelMenu does not name serial.switch
    SET_SYSTEM_CALLBACK(GmpfIface.SYSTEM, HalCodes.SM_SET_SYSTEM_CALLBACK, "setSystemCallback"),
    SET_CONSOLE_ID(GmpfIface.SYSTEM, HalCodes.SM_SET_CONSOLE_ID, "setConsoleID", "s:1,0..20"),
    GET_CONSOLE_ID(GmpfIface.SYSTEM, HalCodes.SM_GET_CONSOLE_ID, "getConsoleID", "-"),
    GET_DLP_IMAGE_VERSION(GmpfIface.DISPLAY, HalCodes.DM_GET_DLP_IMAGE_VERSION, "getDlpImageVersion", "-"),
    // Settings > About (lumen-about AboutHost): the projector hours and the light source hours, read only, as stock
    // newsettings SysInfoRepository.getDeviceUsedTime / getLightUsedTime
    GET_MACHINE_USAGE_TIME(GmpfIface.SYSTEM, HalCodes.SM_GET_MACHINE_USAGE_TIME, "getMachineUsageTime", "1"),
    GET_LIGHT_USAGE_INFO(GmpfIface.DISPLAY, HalCodes.DM_GET_LIGHT_USAGE_INFO, "getLightUsageInfo", "-"),
    SET_CONSOLE_GROUP_ACK_ENABLE(GmpfIface.SYSTEM, HalCodes.SM_SET_CONSOLE_GROUP_ACK_ENABLE, "setConsoleGroupAckEnable", "0..1"),
    GET_CONSOLE_GROUP_ACK_ENABLE(GmpfIface.SYSTEM, HalCodes.SM_GET_CONSOLE_GROUP_ACK_ENABLE, "getConsoleGroupAckEnable", "-"),
    SET_CONSOLE_ALL_ACK_ENABLE(GmpfIface.SYSTEM, HalCodes.SM_SET_CONSOLE_ALL_ACK_ENABLE, "setConsoleAllAckEnable", "0..1"),
    GET_CONSOLE_ALL_ACK_ENABLE(GmpfIface.SYSTEM, HalCodes.SM_GET_CONSOLE_ALL_ACK_ENABLE, "getConsoleAllAckEnable", "-"),
    SET_CONSOLE_SERIES_HOST(GmpfIface.SYSTEM, HalCodes.SM_SET_CONSOLE_SERIES_HOST, "setConsoleSeriesHost", "0..1"),
    GET_CONSOLE_SERIES_HOST(GmpfIface.SYSTEM, HalCodes.SM_GET_CONSOLE_SERIES_HOST, "getConsoleSeriesHost", "-"),
    SET_CONSOLE_ENABLE(GmpfIface.SYSTEM, HalCodes.SM_SET_CONSOLE_ENABLE, "setConsoleEnable", "0..1"),
    GET_CONSOLE_ENABLE(GmpfIface.SYSTEM, HalCodes.SM_GET_CONSOLE_ENABLE, "getConsoleEnable", "-"),
    SET_CONSOLE_CMD(GmpfIface.SYSTEM, HalCodes.SM_SET_CONSOLE_CMD, "setConsoleCmd", "3,0..63;4,0..63;5,1..10;14,0..2"),
    GET_NIMBLE_OPTICAL_POS_LIST(GmpfIface.FOCUS, HalCodes.PF_GET_NIMBLE_OPTICAL_POS_LIST, "getNimbleOpticalPosList", "-", GmpfFirmware.LENS_MEMORY),
    GET_CUR_NIMBLE_OPTICAL_STATUS(GmpfIface.FOCUS, HalCodes.PF_GET_CUR_NIMBLE_OPTICAL_STATUS, "getCurNimbleOpticalStatus", "-", GmpfFirmware.LENS_MEMORY),
    CREATE_NIMBLE_OPTICAL_POS(GmpfIface.FOCUS, HalCodes.PF_CREATE_NIMBLE_OPTICAL_POS, "createNimbleOpticalPos", "1..999,s:512", GmpfFirmware.LENS_MEMORY),
    UPDATE_NIMBLE_OPTICAL_POS(GmpfIface.FOCUS, HalCodes.PF_UPDATE_NIMBLE_OPTICAL_POS, "updateNimbleOpticalPos", "1..999,s:512", GmpfFirmware.LENS_MEMORY),
    DELETE_NIMBLE_OPTICAL_POS(GmpfIface.FOCUS, HalCodes.PF_DELETE_NIMBLE_OPTICAL_POS, "deleteNimbleOpticalPos", "1..999", GmpfFirmware.LENS_MEMORY),
    EXECUTE_NIMBLE_OPTICAL_POS(GmpfIface.FOCUS, HalCodes.PF_EXECUTE_NIMBLE_OPTICAL_POS, "executeNimbleOpticalPos", "1..999", GmpfFirmware.LENS_MEMORY),
    // where the lens shift stands, the range picture of the shift page (stock DisplacementCell, LensSpot)
    GET_TILT_SHIFT_MOVE_POSITION_PERCENTAGE(GmpfIface.FOCUS, HalCodes.PF_GET_TILT_SHIFT_MOVE_POSITION_PERCENTAGE, "getTiltShiftMovePositionPercentage", "0..1"),
    // whether an axis of the lens shift moves now, for the same picture: it follows a lens that coasts or goes home (LensFollow)
    GET_TILT_SHIFT_MOVE_STATUS(GmpfIface.FOCUS, HalCodes.PF_GET_TILT_SHIFT_MOVE_STATUS, "getTiltShiftMoveStatus", "0..1"),
    // both axes' hall values and steps, the shift part of a lens memory position Lumen keeps (LensSnapshot)
    GET_TILT_SHIFT_CUR_POSITION_INFO(GmpfIface.FOCUS, HalCodes.PF_GET_TILT_SHIFT_CUR_POSITION_INFO, "getTiltShiftCurPositionInfo", "-"),
    // Full frame to black (beta), the frames of MediaTek's stock frame capture service in the order of its stock
    // client (vssInit, prepare, captureOneSync per frame, clear; VssFrames), on its own guard (GmpfIface.MTK_VSS)
    VSS_INIT(GmpfIface.MTK_VSS, HalCodes.VSS_VSS_INIT, "vssInit", "-"),
    VSS_PREPARE(GmpfIface.MTK_VSS, HalCodes.VSS_PREPARE, "prepare", "-"),
    VSS_CAPTURE_ONE_SYNC(GmpfIface.MTK_VSS, HalCodes.VSS_CAPTURE_ONE_SYNC, "captureOneSync"),
    VSS_CLEAR(GmpfIface.MTK_VSS, HalCodes.VSS_CLEAR, "clear");

    final GmpfIface iface;
    public final int code;
    public final String method;
    /** The argument range (ArgSpec), null for a call without one. */
    final String args;
    /** The firmwares that have the call at this code, null for one that every firmware of the app has. */
    public final GmpfFirmware firmware;

    GmpfCall(GmpfIface iface, int code, String method) {
        this(iface, code, method, null);
    }

    GmpfCall(GmpfIface iface, int code, String method, String args) {
        this(iface, code, method, args, null);
    }

    GmpfCall(GmpfIface iface, int code, String method, String args, GmpfFirmware firmware) {
        this.iface = iface;
        this.code = code;
        this.method = method;
        this.args = args;
        this.firmware = firmware;
    }

    @Override public AidlTransport.Service iface() { return iface; }
    @Override public int code() { return code; }
    @Override public String method() { return method; }
    @Override public String args() { return args; }
    @Override public GmpfFirmware firmware() { return firmware; }
}
