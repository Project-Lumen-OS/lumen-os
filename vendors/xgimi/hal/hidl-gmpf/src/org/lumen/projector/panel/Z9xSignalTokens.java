// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/** The Z9X menu's tokens (HidlMenuRules) for the signal panel's picture mode and motion smoothing rows. */
public final class Z9xSignalTokens implements SignalMenuTokens {
    @Override public String pictureMode(int wire) { return HidlMenuRules.pmToken(wire); }

    @Override public String memc(int wire) {
        return wire >= 0 && wire < HidlMenuRules.MEMC.length ? HidlMenuRules.MEMC[wire] : null;
    }
}
