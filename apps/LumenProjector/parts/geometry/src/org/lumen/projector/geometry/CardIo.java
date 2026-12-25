// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/** What a card that adjusts the picture tells the projector around its work. On the vendor's thread. */
public interface CardIo {
    /** The text of the stock's rule that keeps this card shut now, 0 = none. Only reads. */
    default int refusal() throws Exception { return 0; }

    /** The calls before the work. False: the first of them did not arrive, so nothing else may be sent. {@code who} is for the log. */
    boolean open(String who) throws Exception;

    /**
     * The calls after the work, each tried; {@code moved}: the picture is another one now. False: one of them is still owed
     * ({@link OwedCalls}), and the adapter sends it later.
     */
    boolean close(String who, boolean moved);

    /** The vendor got the call, and its answer is of no use. */
    boolean badReply(Throwable t);
}
