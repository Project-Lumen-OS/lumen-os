// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * What is known of the value of a feature, the same four answers from the adapter to the last consumer. None of them stands for
 * another one, and no value that somebody thinks likely stands for the last three. A command that was sent makes nothing known: only the
 * value read after it does ({@link Answer#now}).
 */
public enum Known {
    /** Read, and nobody has said since that it changed. */
    CONFIRMED,
    /** Not read yet, or the projector is away. */
    UNKNOWN,
    /** The projector was asked and did not say it: the read failed, or the hardware refused. */
    FAILED,
    /** This projector does not have it, or not with what is on the screen now, or not for this caller. */
    ABSENT
}
