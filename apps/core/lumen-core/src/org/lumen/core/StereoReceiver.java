// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.function.Supplier;

import org.lumen.signal.HdmiRxInfo;
import org.lumen.signal.SignalState;

/**
 * The HDMI receiver's 3D facts of the input on screen, from the projector's one signal state (its receiver report, which
 * the signal panel and signal.info share). No reading on a model without a receiver, over the apps, and from a report of
 * another port.
 */
public final class StereoReceiver implements StereoCap.Receiver {
    static final long MS = 1_000, COSTLY_MS = 2_000;
    /** The bridge answers within 7 s, and may be busy with another reader's question first. */
    static final long WAIT_MS = 9_000;

    private final Supplier<SignalState> state;

    public StereoReceiver(Supplier<SignalState> state) { this.state = state; }

    @Override public StereoCap.Reading read() throws Exception {
        SignalState s = state.get();
        HdmiRxInfo i = s == null ? null : s.readReceiver(minMs(), WAIT_MS);
        if (i == null || i.width <= 0 || i.height <= 0) return null;
        return new StereoCap.Reading(i.port, i.width, i.height, i.interlaced, i.structure);
    }

    @Override public long minMs() { return costly() ? COSTLY_MS : MS; }

    @Override public boolean periodic() { return !costly(); }

    private boolean costly() {
        SignalState s = state.get();
        return s != null && s.costlyReceiver();
    }
}
