// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import org.lumen.projector.hal.Hal;

/**
 * The vendor calls of the zoom and of the lens shift, of the part zoom, beside the ones that every model has. One method per call with
 * stock values only; the order is Mt9681Zoom's and LensHold's.
 */
public interface ZoomHal extends Hal {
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

    /** ProjectorFocusManager 3 autoFocus(47): only from Mt9681Zoom.close (owner unban, unbanned_lumenprojector.tsv). */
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
     * stands, "a,b" (stock DisplacementUtils.getPercentOffsetList, read by org.lumen.menu.LensSpot).
     */
    String shiftPosition(int orientation) throws Exception;

    /** ProjectorFocusManager 97 getTiltShiftMoveStatus: the lens shift moves along this axis (as 98) now, whoever started it. */
    boolean shiftMoving(int orientation) throws Exception;
}
