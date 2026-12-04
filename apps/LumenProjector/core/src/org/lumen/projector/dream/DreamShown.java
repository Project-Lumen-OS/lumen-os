// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

/** Which of our screensavers the quick panel's "Show" row marks (Lumen OS 1.0.1; Gallery and Photos since 1.1). */
enum DreamShown {
    /** Lumen Home's living sky is the active screensaver */
    SKY,
    /** Lumen Home's Gallery screensaver is (landscape photos chosen for the user, as Google TV's ambient mode) */
    GALLERY,
    /** Lumen Home's Photos screensaver is (the user's own photos) */
    PHOTOS,
    /** our clock is */
    CLOCK,
    /** another dream, none chosen, or the blank standby dream (screensaver off) */
    OTHER
}
