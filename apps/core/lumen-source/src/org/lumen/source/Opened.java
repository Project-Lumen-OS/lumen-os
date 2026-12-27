// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.source;

/** What became of the request for an input ({@link SourceKey#openPort}). */
public enum Opened {
    /** The HDMI viewer was started with it. */
    DONE,
    /** The child lock asks for the password on the projector first. The input opens after the right one, and until then it is not open. */
    ASKED,
    /** Lumen Home, which has the lock, did not answer. Nothing opens. */
    UNKNOWN,
    /** There is no such input, or it could not be started. */
    FAILED
}
