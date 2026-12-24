// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.projector.lens.LensSnapshot;

/**
 * What the projector menu may ask the X50 vendor HAL (implemented by {@link Gmpf}, faked by the host tests). Plain Java:
 * no Android type, so the sequences (Sequences) and the menu model (Menu) run on the host. Every method is one stock
 * call with stock values (devices/g0111/research/allowed_lumenprojector.tsv names the stock X50 caller of each).
 */
interface Hal {
    /**
     * ProjectorFocusManager 2 manualFocus, the stock remote overlay (SystemUI FocusAdjust.newVontrolAf): LEFT key DOWN
     * sends 1, RIGHT key DOWN 0, the key UP 2 (stop); the motor runs while the key is held.
     */
    int FOCUS_NEAR = 1;
    int FOCUS_FAR = 0;
    int FOCUS_STOP = 2;
    /**
     * manualFocus(17): stock FocusAdjust.showFocusAdjust sends it once when the overlay opens. The X50 vendor
     * (libxgimi FocusMotor::ManualFocus, case 17 of its 8..17 table) only logs it and returns 1: no motor command.
     */
    int FOCUS_ENTER = 17;
    /** ProjectorFocusManager 8 sendFocusStatus(44): stock SystemUI FocusUIV2.autoFocus (MusicPlayerManager 44). */
    int FOCUS_STATUS_REMOTE_AF = 44;
    /**
     * ProjectorFocusManager 8 sendFocusStatus of the autofocus card (stock SystemUI AutoMaticFA, the
     * RS30 Ultra Max v1.2.27 SystemUI): 4 once the card view is laid out (AF_UI_OPEN, the vendor's camera passes wait
     * about 3 s for it: libxgimi "wait ui open time out"), 5 then 3 when a card that sent 4 goes, 3 alone when the user
     * stops the autofocus on the card.
     */
    int FOCUS_STATUS_CARD_OPEN = 4;
    int FOCUS_STATUS_CARD_CLOSED = 5;
    int FOCUS_STATUS_CARD_DONE = 3;
    /** DisplayManager 84 getCurrentKeystoneMode value after which stock setIChipReset switches back with 85(0, 0). */
    int KEYSTONE_MODE_SWITCH_BACK = 6;

    /** DisplayManager 126 / 127: stock MoreRepository maps getHumanDetectMode() == 0 to "follow", else "be at ease". */
    int EYE_MODE_FOLLOW = 0;
    int EYE_MODE_FULL = 1;

    /**
     * DisplayManager 2 / 3 put mode, decoded from stock newsettings ProjectionRepository.setProjectorPutModeV5 and
     * setRearProjection: 0 front desk, 1 front ceiling, 2 rear desk, 3 rear ceiling.
     */
    int PUT_FRONT_DESK = 0;
    int PUT_FRONT_CEILING = 1;
    int PUT_REAR_DESK = 2;
    int PUT_REAR_CEILING = 3;

    /** GmTvManager picture items: stock XgimiService MtkVideo / XgimiVideo send (0, value); newsettings range 0..100. */
    int PICTURE_SOURCE = 0;
    int PICTURE_MIN = 0;
    int PICTURE_MAX = 100;

    /**
     * MotionDetectionManager 15 temporarySwitchTrigger(index, on): index 2 is the move-triggered auto keystone, the one
     * stock newsettings AngleMonitorDialog pauses while the level angles are on screen (show: (2, false) when
     * getAccTriggerAK() reads on; dismiss: (2, true)).
     */
    int MOVE_AK_TRIGGER = 2;

    void manualFocus(int dir) throws Exception;

    void autoFocusKey() throws Exception;

    /** sendFocusStatus(status) of the autofocus card: only 4, 5 and 3 ({@link #FOCUS_STATUS_CARD_OPEN} ...). */
    void focusCardStatus(int status) throws Exception;

    /**
     * DisplayManager 68 uiAkDisplay(type): the auto keystone screen drew step {@code type} (stock SystemUI AK2Window
     * uiDisplay = GmDisplayManager.uiAkDisplay, once per drawn step; the vendor's AK waits for it before its camera
     * shot). Only the steps the stock acks: 106..109, 113..116, 118 (the call's argument spec refuses the rest).
     */
    void uiAkDisplay(int type) throws Exception;

    int autoKeystone() throws Exception;

    void keystoneReset() throws Exception;

    int keystoneMode() throws Exception;

    boolean keystoneModeNormal() throws Exception;

    /** DisplayManager 11 correctKeystone((byte) 50): stock setLowConfigureKeyStoneValue(50), the only value sent. */
    int KEYSTONE_LOW_DEFAULT = 50;
    /** DisplayManager 63 zoomControl(5, 10): stock KeyStoneManager.zoomControl(5, 10), the optical zoom home. */
    int ZOOM_HOME = 5;
    int ZOOM_HOME_STEPS = 10;
    /** ProjectorFocusManager 88 setTiltShiftMove(13, 0f): stock resetKeyStone's lens shift home. */
    int SHIFT_HOME = 13;
    /** DisplayManager 6 / 7: the light source level of stock brightness_adjustment_progress (1..10). */
    int LIGHT_MIN = 1;
    int LIGHT_MAX = 10;
    /** What stock BrightnessManager.getLedLevel shows while the boost is on. */
    int LIGHT_BOOST = 11;
    /** DisplayManager 152 getLensDispMode(): 1 = brightness boost (stock BrightnessManager.isBoostMode). */
    int LENS_DISP_BOOST = 1;
    /** DisplayManager 151 setLensDispMode: 0 leaves the Boost (stock BrightnessCell.exitBoostMode). */
    int LENS_DISP_NORMAL = 0;
    /**
     * The stock dynamic black level tuning (VibrantCorrectDialog): steps -40..40 of the two-way slider, the vendor
     * value is the step / 2000 (setVibrantHDRXCoeff -0.02..0.02), 0 in the middle.
     */
    int BLACK_TUNING_MIN = -40;
    int BLACK_TUNING_MAX = 40;
    double BLACK_TUNING_SCALE = 2000.0;

    int keystoneLowDefault() throws Exception;

    int zoomHome() throws Exception;

    boolean lensShiftHome() throws Exception;

    /** DisplayManager 7 getDlpLumensLevel(). */
    int lightLevel() throws Exception;

    /**
     * DisplayManager 6 setDlpLumensLevel((byte) level), level LIGHT_MIN..LIGHT_MAX, or LIGHT_BOOST as the Boost step
     * (Sequences.boostSet) on a model with the Boost; anything else throws.
     */
    void lightLevelSet(int level) throws Exception;

    /** DisplayManager 152 getLensDispMode(). */
    int lensDispMode() throws Exception;

    /** DisplayManager 151 setLensDispMode(mode): LENS_DISP_BOOST or LENS_DISP_NORMAL only (anything else throws). */
    boolean lensDispModeSet(int mode) throws Exception;

    /** GmTvManager 127 isImaxVideoPlaying(): stock refuses the Boost while it is true. */
    boolean imaxVideoPlaying() throws Exception;

    /** DisplayManager 192 getVibrantHDRXCoeff(): the dynamic black level tuning as the vendor keeps it. */
    double blackTuning() throws Exception;

    /** DisplayManager 193 setVibrantHDRXCoeff(value), value within +-BLACK_TUNING_MAX / BLACK_TUNING_SCALE only. */
    boolean blackTuningSet(double value) throws Exception;

    /** DisplayManager 62: the user's stock eye-protection switch. */
    boolean eyeSwitch() throws Exception;

    /** DisplayManager 127: 0 eye follow (silhouette), 1 full screen. */
    int eyeMode() throws Exception;

    /** DisplayManager 61 setHumanDetectOnOff: only inside Sequences.eyeSet (the stock MoreRepository.setHumandetect). */
    boolean eyeSwitchSet(boolean on) throws Exception;

    /** DisplayManager 126 setHumanDetectMode(0 | 1): stock MoreViewModel ACTION_EYE_PROJECT_FOLLOW / _BE_AT_EASE. */
    boolean eyeModeSet(int mode) throws Exception;

    /**
     * TemperatureManager 6 getSystemTemperature: degrees C as the vendor reports them (stock About page sys_tempe,
     * GmDeviceManager.getSystemTemperature). Read only.
     */
    int systemTemperature() throws Exception;

    /** SystemManager 227 getHighAltitudeMode: the stock General page high altitude switch (faster fans). */
    boolean highAltitude() throws Exception;

    /** SystemManager 226 setHighAltitudeMode (stock MoreRepository.setHighAltitudeMode, nothing else sent). */
    boolean highAltitudeSet(boolean on) throws Exception;

    /** SystemManager 221 getConsoleEnable: the stock serial port control switch (SerialPortControlRepository). */
    boolean serialOn() throws Exception;

    /** SystemManager 220 setConsoleEnable (stock MiddleWareApi.setConsoleEnable, nothing else sent). */
    boolean serialOnSet(boolean on) throws Exception;

    /** SystemManager 209 getConsoleID: "group,number" as the vendor keeps it (stock V3SystemManager.getConsoleID). */
    String serialId() throws Exception;

    /** SystemManager 208 setConsoleID(group A..Z, number 0..20) (stock SerialPortControlRepository.setConsoleID). */
    boolean serialIdSet(String group, int number) throws Exception;

    /** SystemManager 211 / 213 / 219: the group reply, all reply and master mode switches of the page. */
    boolean serialFlag(SerialFlag flag) throws Exception;

    /** SystemManager 210 / 212 / 218, the stock page's writes. */
    boolean serialFlagSet(SerialFlag flag, boolean on) throws Exception;

    /** SystemManager 230 setConsoleCmd(cmd, value): stock MiddlewareManager's report of a menu change to the port. */
    boolean serialSync(int cmd, int value) throws Exception;

    /** DisplayManager 3 getProjectorPutMode. */
    int putMode() throws Exception;

    /** DisplayManager 2 setProjectorPutMode(0..3). */
    void putModeSet(int mode) throws Exception;

    /** MotionDetectionManager 8 setAutoReverse(false): stock ProjectionManager.setAutoVerticalTurn(false) in V5. */
    boolean autoReverseOff() throws Exception;

    /**
     * MotionDetectionManager 8 setAutoReverse(true): the projection Auto choice only (stock ProjectionViewModel
     * PROJECTION_SETTINGS_AUTO_TURN -> ProjectionRepository.setAutoVerticalTurnV5(true) ->
     * ProjectionManager.setAutoVerticalTurn(true) = GmDeviceManager.setAutoReverse(true)); sent by Sequences.autoTurn only.
     */
    boolean autoReverseOn() throws Exception;

    /**
     * MotionDetectionManager 9 getAutoReverse: stock ProjectionManager.getAutoVerticalTurn = GmDeviceManager.isAutoReverse
     * (gmuiapi V3MotionDetectionManager.isAutoReverse -> getAutoReverse). Read only.
     */
    boolean autoReverse() throws Exception;

    /** SystemManager 140 setPushPullScreenOnOff(false): stock ProjectionViewModel HOIST confirm (X50 inversion list). */
    boolean pushPullScreenOff() throws Exception;

    /** DisplayManager 16 getCorrectKeystoneFullPiont(0): the four corners as the vendor has them. */
    Keystone.Grid keystoneGet() throws Exception;

    /** DisplayManager 64 checkTrapezoidCoordinate: may the vendor take these corners. */
    boolean keystoneCheck(Keystone.Grid g) throws Exception;

    /** DisplayManager 15 setCorrectKeystoneFullPiont(0, corners). False is its usual answer: the vendor's 0 for "done". */
    boolean keystoneApply(Keystone.Grid g) throws Exception;

    /**
     * MotionDetectionManager 25 getMotionAttitude: {roll, pitch} in degrees as the vendor reports them (stock
     * newsettings AngleMonitorDialog.refreshAngle via GmDeviceManager.getMotionAttitude), null when the vendor answers
     * false. Read only.
     */
    float[] attitude() throws Exception;

    int pictureGet(PictureItem item) throws Exception;

    boolean pictureSet(PictureItem item, int value) throws Exception;

    /**
     * MotionDetectionManager 24 setMotionACalEnable: stock AngleMonitorDialog sends true when it opens and every 5 s
     * while open (keepHeartBeat), false when it closes. Only Sequences.AngleWatch sends it.
     */
    boolean motionCalSet(boolean on) throws Exception;

    /** MotionDetectionManager 15 temporarySwitchTrigger(MOVE_AK_TRIGGER, on): only Sequences.AngleWatch sends it. */
    boolean moveAkTriggerSet(boolean on) throws Exception;

    // ---- picture page (stock analysis; newsettings PictureViewModel / PictureRepository)

    /** The dynamic black page's levels (stock dynamic_black_level map 1 low, 3 high, XGIMI v1.3.38). */
    int DYNAMIC_BLACK_LOW = 1, DYNAMIC_BLACK_HIGH = 3;

    /** DisplayManager 175 getDynamicBlackLevel (v1.3.38): stock shows high for 3, low for anything else. */
    int dynamicBlackLevel() throws Exception;

    /** DisplayManager 173 setDynamicBlackLevel(1 | 3) (v1.3.38): stock PictureViewModel.postArrowAbout. */
    boolean dynamicBlackLevelSet(int level) throws Exception;

    /** DisplayManager 235 resetDynamicBlackSubtitleRegion (v1.3.38): 0 = done (stock dynamic_black_reset). */
    int subtitleMaskReset() throws Exception;

    /** DisplayManager 174 getDynamicBlackType: stock shows the switch on only when it reads 1. */
    int dynamicBlack() throws Exception;

    /** DisplayManager 172 setDynamicBlackType(on ? 1 : 0): stock PictureViewModel, switch image_dynamic_black_bit_enhancement. */
    boolean dynamicBlackSet(boolean on) throws Exception;

    /** GmTvManager 114 getTvDynamicContrastEnable(0). */
    boolean dynamicContrast() throws Exception;

    /** GmTvManager 113 setTvDynamicContrastEnable(0, on): stock PictureViewModel, switch image_mode_custom_dynamic_contrast. */
    boolean dynamicContrastSet(boolean on) throws Exception;

    /** GmTvManager 34 getPictureMode(0) (stock XgimiService MtkVideo.getPictureMode). */
    int pictureMode() throws Exception;

    /** GmTvManager 33 setPictureMode(0, id), id one of the model's ModelMenu modes (stock MtkVideo.setPictureMode). */
    boolean pictureModeSet(int id) throws Exception;

    /**
     * No vendor call here: right after this app's own 33, the stock AI picture quality takes the vendor event of that
     * write at once (Gmpf: X50AiPq, the AI scene 16 over AI 10; host fakes record it).
     */
    default void pictureModeWritten(int id) { }

    /**
     * MotionDetectionManager 4 setAngTriggerAF: only the second call of smart auto focus (stock
     * FocusRepository.setSmartAutoFocus -> FocusFunctionManager.setDisplacementFocus), sent by Sequences.toggle right
     * after ProjectorFocusManager 85. No getter: the X50 tree has no row of its own for it.
     */
    boolean moveAfSet(boolean on) throws Exception;

    /** GmAudioManager 7 getSoundeffect. */
    int soundEffect() throws Exception;

    /** GmAudioManager 6 setSoundeffect(stock SoundEnum value). */
    void soundEffectSet(int mode) throws Exception;

    // ---- x50-iris: the stock iris row (tree node picture_iris_ring_adjustment_diana, newsettings PictureRepository /
    // MiddleWareApi); the values are Sequences.IRIS_LEVELS

    /** GmTvManager 200 GetIrisLevel() (vendor GetApertureFNum). */
    int irisLevel() throws Exception;

    /** GmTvManager 199 SetIrisLevel(level), level one of Sequences.IRIS_LEVELS only (anything else throws). */
    void irisLevelSet(int level) throws Exception;

    // ---- t20 zoom and lens shift (decision 2026-11-10): the stock X50 zoom_and_optical_shift screen, newsettings
    // ZoomMoveWind.showZoomAndOpticalShift -> ZoomMoveView (ZoomStateView + DisplacementView / TiltShiftLensViewModel);
    // the sequences are in Zoom and LensHold, the screen is LensActivity

    /** DisplayManager 93 / 94 zoomStart / zoomFinish(reserved): stock ZoomStateView.getZoomCode() = 0 on the X50. */
    int ZOOM_CODE = 0;
    /** DisplayManager 63 zoomControl reads of ZoomStateView: (11, 10) end ratio, (12, 10) limit steps, (13, 10) limit end ratio, (18, 1) start ratio. */
    int ZOOM_Q_END = 11;
    int ZOOM_Q_LIMIT_STEPS = 12;
    int ZOOM_Q_LIMIT_END = 13;
    int ZOOM_Q_START = 18;
    /** DisplayManager 185 setKstPrepare type: 2 the zoom page, 1 the shift page (MiddleWareApi.notifyKeystone). */
    int PREPARE_ZOOM = 2;
    int PREPARE_SHIFT = 1;
    /** ProjectorFocusManager 3 autoFocus(47): stock KeyStoneManager.autoFocus() after an optical zoom change. */
    int AF_AFTER_ZOOM = 47;
    /**
     * ProjectorFocusManager 88 setTiltShiftMove types of TiltShiftLensViewModel: 1..4 move while the key is held (front
     * placement: UP 1, DOWN 2, LEFT 3, RIGHT 4; ceiling: UP 2, DOWN 1, LEFT 4, RIGHT 3), 5 the stop at the key UP,
     * 13 the home of the keystone reset; the float is always 0.
     */
    int SHIFT_UP = 1;
    int SHIFT_DOWN = 2;
    int SHIFT_LEFT = 3;
    int SHIFT_RIGHT = 4;
    int SHIFT_STOP = 5;
    /**
     * The counted twin of a held move (libxgimi v1.3.44 TiltShiftControl::setTiltShiftMove): type + 17 runs
     * the same axis the same way (18 up, 19 down, 20 left, 21 right; device commands 6 / 7 of the held 1 / 2) for
     * exactly the float's number of motor steps, then the motor stops by itself. No stock app sends it; the stock
     * shortest move is a held press (~0.15 s at 800 steps a second, tiltshift.ini MotorRunPPS: ~120 steps).
     */
    int SHIFT_STEPS_OFFSET = 17;
    int SHIFT_STEPS_UP = SHIFT_UP + SHIFT_STEPS_OFFSET;
    int SHIFT_STEPS_RIGHT = SHIFT_RIGHT + SHIFT_STEPS_OFFSET;
    /** The motor steps of one fine shift press: about a sixth of the stock shortest press, 0.3 % of the travel. */
    int SHIFT_FINE_STEPS = 20;
    /**
     * The moves of the vendor's own lens memory recall (libxgimi NimbleOpt_Process::runToNimbleOpticalPosByMemory: 9
     * then 10, waitTiltShiftStop): the axis runs to a hall value (stock GmDisplayManager EN_TILTSHIFT_MOVE_HOR_AIM /
     * VER_AIM). Hall values stay inside the factory limits of tiltshift.ini (-5000 .. 5000).
     */
    int SHIFT_AIM_H = 9;
    int SHIFT_AIM_V = 10;
    int HALL_MIN = LensSnapshot.HALL_MIN;
    int HALL_MAX = LensSnapshot.HALL_MAX;

    int zoomStart() throws Exception;

    int zoomFinish() throws Exception;

    /** DisplayManager 97 getZoomStepRange: {ret, opticalMin, opticalMax, digitalMin, digitalMax}. */
    int[] zoomRange() throws Exception;

    /** DisplayManager 98 getCurrentZoomStep2: {ret, optical, digital}. */
    int[] zoomStep() throws Exception;

    /** DisplayManager 190 GetCurrentZoomLimitStep: {ret, limit, digital}. */
    int[] zoomLimitStep() throws Exception;

    /** DisplayManager 95 setOpticalZoomStep(step), only from Zoom.step. */
    int zoomOptical(int step) throws Exception;

    /** DisplayManager 96 setDigitalZoomStep(step), only from Zoom.step. */
    int zoomDigital(int step) throws Exception;

    /** DisplayManager 189 SetOpticalZoomLimitStep(step), only from Zoom.step. */
    int zoomLimit(int step) throws Exception;

    /** DisplayManager 63 zoomControl(q, 10) for q 11 / 12 / 13, (18, 1) for q 18: the stock reads. */
    int zoomQuery(int q) throws Exception;

    /** DisplayManager 185 setKstPrepare(enter, type 1 | 2). */
    boolean kstPrepare(boolean enter, int type) throws Exception;

    /** ProjectorFocusManager 3 autoFocus(47): only from Zoom.close (owner unban, unbanned_lumenprojector.tsv). */
    void zoomAutoFocus() throws Exception;

    /** ProjectorFocusManager 94 getShiftProfessionalMode. */
    int shiftProMode() throws Exception;

    /** ProjectorFocusManager 88 setTiltShiftMove(type 1..5, 0f), only from LensHold. */
    boolean shiftMove(int type) throws Exception;

    /** ProjectorFocusManager 88 setTiltShiftMove(18..21, SHIFT_FINE_STEPS): one fine press (LensHold.nudge). */
    boolean shiftSteps(int type, int steps) throws Exception;

    /** ProjectorFocusManager 88 setTiltShiftMove(9 | 10, hall): one axis to a stored hall value (LensSnapshot). */
    boolean shiftAim(int type, int hall) throws Exception;

    /**
     * ProjectorFocusManager 96 getTiltShiftCurPositionInfo: "Hor hall H, step S; ver hall H, step S" (libxgimi
     * DeviceTiltShiftMotorHall::getTiltShiftCurPositionInfo), read by LensSnapshot.halls.
     */
    String shiftHalls() throws Exception;

    /** ProjectorFocusManager 105 setTiltShiftCompensation: stock MiddleWareApi.setTiltShiftMove after the stop (5). */
    boolean shiftCompensation() throws Exception;

    /** ProjectorFocusManager 104 setTiltShiftKstAlgInfo: stock ZoomMoveView.configZoomAndOpticalShift at open. */
    boolean shiftKstAlgInfo() throws Exception;

    /** ProjectorFocusManager 112 getUitiltShiftSwithStatus(on): stock ZoomMoveView page change, on = the shift page. */
    void shiftPage(boolean on) throws Exception;

    /**
     * ProjectorFocusManager 98 getTiltShiftMovePositionPercentage(0 horizontal | 1 vertical): where the lens shift
     * stands, "a,b" (stock DisplacementUtils.getPercentOffsetList, read by org.lumen.menu.ShiftRange).
     */
    String shiftPosition(int orientation) throws Exception;

    /** SystemManager 147 setPushPullScreenState(1 | 0): stock ZoomMoveWind.showZoomAndOpticalShift / hideKstWind. */
    boolean pushPullScreenState(int state) throws Exception;

    boolean get(HalToggle t) throws Exception;

    void set(HalToggle t, boolean on) throws Exception;
}
