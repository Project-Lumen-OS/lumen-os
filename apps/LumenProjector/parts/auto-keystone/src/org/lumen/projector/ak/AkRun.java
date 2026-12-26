// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

/**
 * The auto keystone run of the vendor whose screen the user has hidden with BACK. The vendor goes on without it, so the rest of that run is
 * neither shown nor acked, and nothing else may start focus or motor work. The run ends with its result, with the first step of another
 * one, or after {@value #QUIET_MS} ms without a step: a vendor that is stuck never blocks the projector. Plain Java; the times are uptimes.
 */
final class AkRun {
    static final long QUIET_MS = 8_000;

    // written by the main thread, read by the motor and focus threads
    private volatile boolean hidden;
    private volatile long lastEvent;

    void hiddenByUser(long now) {
        lastEvent = now;                                      // before the flag: inFlight() reads both
        hidden = true;
    }

    /** The run that the user hid still goes on. Any thread. */
    boolean inFlight(long now) { return hidden && now - lastEvent <= QUIET_MS; }

    boolean hidden() { return hidden; }

    /**
     * An event of the vendor arrives; {@code step}: one that the screen would draw and ack. True: it belongs to the hidden run and is
     * dropped. 105 and 110 end that run and get their usual handling, 106 begins another one, 114 is its last step.
     */
    boolean drops(int type, boolean step, long now) {
        boolean end = type == 105 || type == 110;
        if (!step && !end) return false;
        long quiet = now - lastEvent;
        lastEvent = now;
        if (!hidden) return false;
        if (end || type == 106 || quiet > QUIET_MS) {
            hidden = false;
            return false;
        }
        if (type == 114) hidden = false;
        return true;
    }
}
