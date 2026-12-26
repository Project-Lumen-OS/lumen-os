// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/** The projector behind one card, as its adapter gives it: whether it is there, and the one thread that talks to it. */
public interface CardVendor<I extends CardIo> {
    /** A step of the card on the vendor's thread. What it throws is logged there. */
    interface Job<I> {
        void run(I io) throws Exception;
    }

    /** The vendor can be asked now. */
    boolean ready();

    /** In the order of the calls. False: it was not queued. A job that waits while the vendor goes away never runs. */
    boolean run(Job<I> job);

    /** This stock closes its cards after a while without a key (ui.Stay). */
    default boolean closesIdle() { return true; }
}
