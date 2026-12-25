// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.menu.KeystoneStep;

/** The four corners of one kind of projector, for {@link CornerSession}. On the vendor's thread. */
public interface CornersIo extends CardIo {
    /** The corners that the vendor holds. */
    Corners read() throws Exception;

    /** The vendor would take them. It moves nothing. */
    boolean check(Corners c) throws Exception;

    /** The vendor gets them. The number is for the log: whether they are there says {@link #read}. */
    int apply(Corners c) throws Exception;

    /** The stock's reset of the corners alone. What was sent, for the log; null = nothing arrived. */
    String reset() throws Exception;

    /** The whole picture as the vendor reports it, null where nobody knows: a reset is then what the vendor reports after it. */
    default Corners full() { return null; }

    /** How far one press moves a corner. */
    default KeystoneStep step() { return KeystoneStep.stock(); }

    /** The stock moves a corner from wherever it is, also from where its own check does not let it stay. */
    default boolean startsAnywhere() { return false; }

    /** The stock reads the corners again after every move, as this vendor may put them elsewhere. */
    default boolean readsBack() { return false; }

    /** The first key that is not BACK. */
    default void firstKey() throws Exception { }

    /** Before the first corners of a session go out. */
    default void prepare() { }

    /** The corners are others now; {@code full}: the whole picture, after a reset. */
    default void moved(boolean full) { }

    /** After the last corners, before {@link #close}; {@code saved}: they are there. */
    default void finish(boolean saved) { }
}
