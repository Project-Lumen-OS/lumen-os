// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.Arrays;

import org.lumen.projector.game.GameSteps;

/** The game steps of the gmpf stocks, for the tests of the game mode. */
public final class StockSteps {
    private StockSteps() {}

    public static GameSteps hidl() { return HidlStock.STOCK.gameSteps(); }

    /** A Z9X HB whose stock does not have {@code off}. */
    public static GameSteps aidl(String... off) { return new AidlStock(f -> !Arrays.asList(off).contains(f)).gameSteps(); }
}
