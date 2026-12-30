// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import org.lumen.projector.geometry.GeometryHal;

/**
 * The vendor calls of the zoom and of the lens shift, of the part zoom, beside the ones that every model has. One method per call with
 * stock values only; the order is Mt9681Zoom's and LensHold's.
 */
public interface ZoomHal extends GeometryHal {

    /** DisplayManager 93 / 94 zoomStart / zoomFinish(reserved): stock ZoomStateView.getZoomCode() = 0 on the X50. */
    int ZOOM_CODE = 0;
    /** DisplayManager 63 zoomControl reads of ZoomStateView: (11, 10) end ratio, (12, 10) limit steps, (13, 10) limit end ratio, (18, 1) start ratio. */
    int ZOOM_Q_END = 11;
    int ZOOM_Q_LIMIT_STEPS = 12;
    int ZOOM_Q_LIMIT_END = 13;
    int ZOOM_Q_START = 18;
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
    int HALL_MIN = -5000;
    int HALL_MAX = 5000;

    int zoomStart() throws Exception;

    int zoomFinish() throws Exception;

    /** DisplayManager 97 getZoomStepRange: {ret, opticalMin, opticalMax, digitalMin, digitalMax}. */
    int[] zoomRange() throws Exception;

    /** DisplayManager 98 getCurrentZoomStep2: {ret, optical, digital}. */
    int[] zoomStep() throws Exception;

    /** DisplayManager 190 GetCurrentZoomLimitStep: {ret, limit, digital}. */
    int[] zoomLimitStep() throws Exception;

    /** DisplayManager 95 setOpticalZoomStep(step), only from Mt9681Zoom.press. */
    int zoomOptical(int step) throws Exception;

    /** DisplayManager 96 setDigitalZoomStep(step), only from Mt9681Zoom.press. */
    int zoomDigital(int step) throws Exception;

    /** DisplayManager 189 SetOpticalZoomLimitStep(step), only from Mt9681Zoom.press. */
    int zoomLimit(int step) throws Exception;

    /** DisplayManager 63 zoomControl(q, 10) for q 11 / 12 / 13, (18, 1) for q 18: the stock reads. */
    int zoomQuery(int q) throws Exception;

    /** ProjectorFocusManager 3 autoFocus(47): only from Mt9681Zoom.close (owner unban, the column ban of vendors/xgimi/hal/mt9681-aidl/calls.tsv). */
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

    /** ProjectorFocusManager 112 getUitiltShiftSwithStatus(on): stock ZoomMoveView page change, on = the shift page. False: this stock has no such flag, and nothing was sent. */
    boolean shiftPage(boolean on) throws Exception;

    /**
     * ProjectorFocusManager 98 getTiltShiftMovePositionPercentage(0 horizontal | 1 vertical): where the lens shift
     * stands, "a,b" (stock DisplacementUtils.getPercentOffsetList, read by org.lumen.projector.geometry.LensSpot).
     */
    String shiftPosition(int orientation) throws Exception;

    /** ProjectorFocusManager 97 getTiltShiftMoveStatus: the lens shift moves along this axis (as 98) now, whoever started it. */
    boolean shiftMoving(int orientation) throws Exception;
}
