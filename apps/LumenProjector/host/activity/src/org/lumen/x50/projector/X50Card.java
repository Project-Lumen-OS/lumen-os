// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.util.Log;

import org.lumen.projector.geometry.CardIo;
import org.lumen.projector.geometry.CardVendor;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * An MT9681 projector behind a card of the geometry. The cards have one thread to the vendor, so the closing calls of one are out
 * before the next one begins. The vendor's service is always there, or a call throws. The stock's pages do not close by themselves.
 */
final class X50Card<I extends CardIo> implements CardVendor<I> {
    private static final ExecutorService HAL = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-card-hal"));

    private final I io;

    /** {@code io} keeps the session of this one card. */
    X50Card(I io) { this.io = io; }

    @Override public boolean ready() { return Unit.known(); }

    @Override public boolean run(Job<I> job) {
        HAL.execute(() -> {
            try {
                job.run(io);
            } catch (Exception e) {
                Log.w(Unit.TAG, "card: " + e);
            }
        });
        return true;
    }

    @Override public boolean closesIdle() { return false; }
}
