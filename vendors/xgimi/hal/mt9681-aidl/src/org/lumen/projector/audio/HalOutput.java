// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import org.lumen.audio.VendorOutput;
import org.lumen.projector.source.HdmiHal;

/** AUDIO 2 / 3 of one HAL thread call (Gmpf refuses every byte that is not a stock path). Host tested (Mt9681InputTest). */
final class HalOutput implements VendorOutput {
    private final HdmiHal g;

    HalOutput(HdmiHal g) { this.g = g; }

    @Override public void select(int path) throws Exception { g.audioOutput(path); }

    @Override public int read() throws Exception { return g.audioOutputRead(); }
}
