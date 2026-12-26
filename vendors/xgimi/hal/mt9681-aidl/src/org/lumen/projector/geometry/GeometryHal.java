// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.projector.hal.HalToggle;

/**
 * The vendor calls of the focus, the keystone, the placement and the pages that move the picture, one method for one call with the values of the stock. The order
 * of the calls is in {@link GeometrySequences}, and what the stock sends around a page in {@link GeometrySession}. Plain Java.
 */
public interface GeometryHal {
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

    /**
     * MotionDetectionManager 15 temporarySwitchTrigger(index, on): index 2 is the move-triggered auto keystone, the one
     * stock newsettings AngleMonitorDialog pauses while the level angles are on screen (show: (2, false) when
     * getAccTriggerAK() reads on; dismiss: (2, true)).
     */
    int MOVE_AK_TRIGGER = 2;
    /** The same call with 0 (and off) ends whatever is paused, as the stock hint window of the screen fit does when it goes. */
    int ANY_TRIGGER = 0;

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

    /** ProjectorFocusManager 53 newAutoKst: fits the picture to the screen, {@link #FIT_START} or {@link #FIT_GO_ON}; the vendor's byte. */
    int screenFit(int step) throws Exception;

    /** The fit from its start, as the stock offer sends it; the OK on the hint window that the vendor asks for on the way. */
    int FIT_START = 11, FIT_GO_ON = 12;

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

    int keystoneLowDefault() throws Exception;

    int zoomHome() throws Exception;

    boolean lensShiftHome() throws Exception;

    /** DisplayManager 3 getProjectorPutMode. */
    int putMode() throws Exception;

    /** DisplayManager 2 setProjectorPutMode(0..3). */
    void putModeSet(int mode) throws Exception;

    /** MotionDetectionManager 8 setAutoReverse(false): stock ProjectionManager.setAutoVerticalTurn(false) in V5. */
    boolean autoReverseOff() throws Exception;

    /**
     * MotionDetectionManager 8 setAutoReverse(true): the projection Auto choice only (stock ProjectionViewModel
     * PROJECTION_SETTINGS_AUTO_TURN -> ProjectionRepository.setAutoVerticalTurnV5(true) ->
     * ProjectionManager.setAutoVerticalTurn(true) = GmDeviceManager.setAutoReverse(true)); sent by GeometrySequences.autoTurn only.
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

    /**
     * MotionDetectionManager 24 setMotionACalEnable: stock AngleMonitorDialog sends true when it opens and every 5 s
     * while open (keepHeartBeat), false when it closes. Only GeometrySequences.AngleWatch sends it.
     */
    boolean motionCalSet(boolean on) throws Exception;

    /**
     * MotionDetectionManager 4 setAngTriggerAF: only the second call of smart auto focus (stock
     * FocusRepository.setSmartAutoFocus -> FocusFunctionManager.setDisplacementFocus), sent by GeometrySequences.toggle right
     * after ProjectorFocusManager 85. No getter: the X50 tree has no row of its own for it.
     */
    boolean moveAfSet(boolean on) throws Exception;
    /** DisplayManager 185 setKstPrepare type: 2 the zoom page, 1 the shift page (MiddleWareApi.notifyKeystone). */
    int PREPARE_ZOOM = 2;
    int PREPARE_SHIFT = 1;

    boolean get(HalToggle t) throws Exception;

    void set(HalToggle t, boolean on) throws Exception;

    /** DisplayManager 185 setKstPrepare type of the corner and rotation pages (MiddleWareApi.notifyKeystone(x, 0)). */
    int PREPARE_KEYSTONE = 0;
    /** SystemManager 134 setScreenRotation directions: RotateWind RIGHT = 5 (clockwise), LEFT = 6 (counter-clockwise). */
    int ROTATE_CLOCKWISE = 5;
    int ROTATE_COUNTER = 6;
    /**
     * The rotation step (FeatureUtils.getRotateAngle: feature user_manu_screen_rotation_step, absent on G0111, G0100 and
     * G0155, so 0.5f) and the largest angle Lumen sends in one call, also the widest dial it accepts from the vendor
     * (the reset sends the whole session's angle at once): the range f:0.5..90 of setScreenRotation in the allow list.
     */
    float ROTATE_STEP = 0.5f;
    float ROTATE_MAX = 90f;
    /** The stock picture mode id the game check counts as a game picture (DisplayHelper: getPictureMode() == 4). */
    int PICTURE_GAME = 4;

    /** SystemManager 147 setPushPullScreenState(1 open | 0 closed). */
    boolean pushPullScreenState(int state) throws Exception;

    /** DisplayManager 185 setKstPrepare(enter, type). */
    boolean kstPrepare(boolean enter, int type) throws Exception;

    /** MotionDetectionManager 7 getAccTriggerAK(): the auto keystone after a move is on. */
    boolean moveAk() throws Exception;

    /** MotionDetectionManager 15 temporarySwitchTrigger(2, on): pauses / resumes that auto keystone. */
    boolean moveAkTriggerSet(boolean on) throws Exception;

    /** MotionDetectionManager 15 temporarySwitchTrigger(ANY_TRIGGER, false). */
    boolean moveAkTriggerReset() throws Exception;

    /** DisplayManager 77 getGameModeOption(): 2 / 3 = top speed. */
    int gameOption() throws Exception;

    /** DisplayManager 148 getGameModeProp(): {state (0 = game mode on), type, gameModeOpt}. */
    int[] gameProp() throws Exception;

    /** GmTvManager 34 getPictureMode(0). */
    int pictureMode() throws Exception;
}
