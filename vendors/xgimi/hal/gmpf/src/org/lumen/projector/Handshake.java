// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

/**
 * The calls that a vendor of a gmpf family expects from its system once per process, in the order that is proven on its
 * firmware (HidlHandshake: the Z9X and the RS 20 line, AidlHandshake: the Z9X HB). {@link HalController} owns the
 * connection and runs the steps, every method but {@link #done} on its "lumen-hal" thread.
 */
interface Handshake {
    /** The process has started: the first stage, no call yet. */
    void start();

    /**
     * Does what the stage allows, and asks for its next turn itself (HalController.again). It connects through
     * HalController.firstConnect; while the vendor is away it waits for the turn that follows a reconnect.
     */
    void tick();

    /** Registers for the vendor's focus events: every connection needs it anew. */
    void register();

    /** The last call went out. Any thread. */
    boolean done();

    /** The lines of the diagnostics about the vendor's services and the stage (HalController.line). */
    void describe(StringBuilder out);
}
