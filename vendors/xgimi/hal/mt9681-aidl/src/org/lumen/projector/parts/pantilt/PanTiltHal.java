// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.pantilt;

/**
 * The screen displacement page (stock newsettings move_only: keystone/view/zoommove/onlymove/OnlyDisplacementView over
 * displacement/PtzViewModel) and the pan-tilt head of the RS30: one method per vendor call, the order is PanTiltMove's.
 * Gmpf sends them only where ModelMenu names zoom.move, and those of the head only on a model that has one.
 */
public interface PanTiltHal {
    /** DisplayManager 72 translationKst directions (PtzViewModel.onKey: DPAD up 1, down 2, left 3, right 4). */
    int UP = 1;
    int DOWN = 2;
    int LEFT = 3;
    int RIGHT = 4;
    /** translationKst(d, true): 0 = the picture can move that way, -1 = it is at its edge. */
    int CAN_MOVE = 0;
    int AT_EDGE = -1;
    /**
     * SystemManager 122 pantiltElectricMove(cmd, 0f): the head turns up 6, down 7, left 3, right 4 (PtzViewModel
     * setArrowTint), and stops with 8 after up / down, 5 after left / right (onKey ACTION_UP). Nothing else is sent.
     */
    int HEAD_UP = 6;
    int HEAD_DOWN = 7;
    int HEAD_LEFT = 3;
    int HEAD_RIGHT = 4;
    int HEAD_STOP_TILT = 8;
    int HEAD_STOP_PAN = 5;

    /** DisplayManager 72 translationKst(direction, onlyCheck). */
    int translate(int direction, boolean onlyCheck) throws Exception;

    /** SystemManager 122 pantiltElectricMove(cmd, 0f), cmd one of the HEAD_ values only. */
    boolean headMove(int cmd) throws Exception;

    /** MotionDetectionManager 7 getAccTriggerAK(): auto keystone after a move is on. */
    boolean moveAk() throws Exception;

    /** MotionDetectionManager 15 temporarySwitchTrigger(2, on): pauses / resumes that auto keystone. */
    boolean moveAkTriggerSet(boolean on) throws Exception;

    /**
     * DisplayManager setKstPrepare(enter, type), type GeometryHal.PREPARE_SHIFT here: stock OnlyDisplacementView tells the vendor
     * a displacement session starts at the page's first key (true) and ends at its close (false).
     */
    boolean kstPrepare(boolean enter, int type) throws Exception;
}
