// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

/**
 * What the one auto keystone screen ({@link AkScreen}) needs from the projector app that shows it: the vendor's
 * uiAkDisplay acks on the app's HAL thread, the standby gate and which pattern its stock draws. The adapter answers, and the
 * screen, its timing, its acks and its key rules are the same code everywhere.
 */
public interface AkHost {
    /** Queues uiAkDisplay({@code type}) on the app's HAL thread; false when it could not be queued. Main thread. */
    boolean ack(int type);

    /** The lamp-only standby is on: nothing is shown or acked then. Main thread. */
    boolean standby();

    /**
     * The family's stock draws the measured boards ({@link AkBoards}: the four-marker board, the short-throw LCK steps)
     * and has the 108 step; false: the lattice ({@link AkPatternSpec}), no 108.
     */
    boolean boards();

    /** The vendor's file with the key points of the lattice, null for an adapter that never draws it. Any thread. */
    default String lattice() { return null; }
}
