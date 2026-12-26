// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

/** The vendor calls of the row of the eye protection. The cover itself belongs to LumenEyeGuard. Plain Java. */
public interface EyeHal {
    /** DisplayManager 126 / 127: stock MoreRepository maps getHumanDetectMode() == 0 to "follow", else "be at ease". */
    int EYE_MODE_FOLLOW = 0;
    int EYE_MODE_FULL = 1;

    /** DisplayManager 62: the user's stock eye-protection switch. */
    boolean eyeSwitch() throws Exception;

    /** DisplayManager 127: 0 eye follow (silhouette), 1 full screen. */
    int eyeMode() throws Exception;

    /** DisplayManager 61 setHumanDetectOnOff: only inside EyeSequences.eyeSet (the stock MoreRepository.setHumandetect). */
    boolean eyeSwitchSet(boolean on) throws Exception;

    /** DisplayManager 126 setHumanDetectMode(0 | 1): stock MoreViewModel ACTION_EYE_PROJECT_FOLLOW / _BE_AT_EASE. */
    boolean eyeModeSet(int mode) throws Exception;
}
