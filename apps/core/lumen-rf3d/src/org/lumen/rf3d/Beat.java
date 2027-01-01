// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

/** When the pictures for both eyes begin, in microseconds of the clock of this projector (CLOCK_MONOTONIC). */
interface Beat {
    /** Whether the beat can be told for the moment {@code us}. */
    boolean known(double us);

    /** From one pair of pictures to the next. */
    double pairUs();

    /** The last pair that began not later than {@code us}. */
    double pairBefore(double us);

    String words();
}
