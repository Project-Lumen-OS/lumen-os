// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The only per-model part of the signal: the projector app's adapter over its own HAL client (no new vendor client, no
 * copy of one). Only {@link SignalState} calls it, only for items of {@link #items()} and never more than SignalBudget
 * allows. A value out of range leaves its field empty, a call that failed is named ({@link SignalValues#failed}).
 */
public interface SignalReader {
    /** The HAL items this adapter can read on this model (the state intersects them with the model's items.tsv). */
    Set<SignalItem> items();

    /** The HDMI port on screen now (1..n), 0 = none. Any thread, no HAL call. */
    int hdmiPort();

    /** How many vendor calls one read of {@code i} costs. */
    default int calls(SignalItem i) { return 1; }

    /**
     * Reads {@code items} (HAL items only) in ONE task on the app's HAL thread; {@code cb} runs on the main thread, with
     * null when there was no HAL to ask.
     */
    void read(List<SignalItem> items, int port, Consumer<SignalValues> cb);
}
