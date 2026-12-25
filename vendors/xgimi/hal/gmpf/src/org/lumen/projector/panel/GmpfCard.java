// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.Hal;
import org.lumen.projector.geometry.CardIo;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;

/** A gmpf projector behind a card of the geometry: its one HAL thread. */
final class GmpfCard<I extends CardIo> implements CardVendor<I> {
    interface Steps<I> {
        I of(GmpfClient g, Gmpf2Client g2);
    }

    private final Steps<I> steps;

    GmpfCard(Steps<I> steps) { this.steps = steps; }

    @Override public boolean ready() { return Hal.isReady(); }

    @Override public boolean run(Job<I> job) { return Hal.run((g, g2) -> job.run(steps.of(g, g2))); }
}
