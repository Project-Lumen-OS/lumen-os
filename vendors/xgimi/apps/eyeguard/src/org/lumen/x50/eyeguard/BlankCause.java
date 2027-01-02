// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * Why human detection is not armed ({@link Armed}), in the groups the cover card names in plain words
 * (Notice.causeRes): the BLANKED card says the real reason instead of one fixed text.
 */
enum BlankCause {
    /** armed or still pending: no reason to tell */
    NONE,
    /** no answer: no start time of xgimi_middle, the boot signal could not be delivered, 33 or 62 gave no value */
    NO_ANSWER,
    /** the vendor answers with an interface that this Lumen OS does not know (its firmware is new or too old): nothing is sent, a restart alone changes nothing */
    FIRMWARE,
    /** the boot signal reached the vendor too late, or not within the window */
    LATE,
    /** xgimi_middle is another process than when the boot signal was delivered */
    RESTARTED,
    /** 33 getBootAnimState reads a value other than 2 (stopped) */
    NOT_CONFIRMED,
    /** the model's detector service never started */
    DETECTOR_MISSING,
    /**
     * the model's detector service stopped a moment ago and init is starting it again, or it ran already when this app
     * was started (Detector.Track#notSteady): the card says the picture comes back by itself, no restart of the projector
     */
    DETECTOR_RESTARTED,
    /** the model's detector service has not run steadily for longer than Detector.BACK_MS: it keeps stopping, or does not come back */
    DETECTOR_UNSTEADY
}
