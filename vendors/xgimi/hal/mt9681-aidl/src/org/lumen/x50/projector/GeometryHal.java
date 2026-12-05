// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The vendor calls of the manual geometry pages of the X50 family (G0111, G0100, G0155): the four-corner keystone
 * (stock newsettings keystone/view/keystone/KeyStoneWind), the picture rotation (keystone/view/RotateWind) and the
 * stock game mode check every keystone, zoom, shift and rotation entry makes first (mutex/helper/DisplayHelper
 * isGameKeystoneMutex). One method per vendor call, Gmpf sends them; plain Java so GeometrySession and ScreenRotation
 * are host-tested (test/GeometryTest).
 */
interface GeometryHal {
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

    /** SystemManager 142 getScreenRotationInfo: {minAng, maxAng, curAng, startAng}, null when the vendor answers false. */
    float[] rotationInfo() throws Exception;

    /** SystemManager 134 setScreenRotation(direction 5 | 6, angle in degrees, a multiple of ROTATE_STEP). */
    boolean rotate(int direction, float angle) throws Exception;

    /** DisplayManager 77 getGameModeOption(): 2 / 3 = top speed. */
    int gameOption() throws Exception;

    /** DisplayManager 148 getGameModeProp(): {state (0 = game mode on), type, gameModeOpt}. */
    int[] gameProp() throws Exception;

    /** GmTvManager 34 getPictureMode(0). */
    int pictureMode() throws Exception;
}
