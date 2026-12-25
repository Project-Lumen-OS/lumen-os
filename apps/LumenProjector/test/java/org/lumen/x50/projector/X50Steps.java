// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.projector.game.GameSteps;

/** The game steps of the MT9681 stock, for the tests of the game mode. */
public final class X50Steps {
    private X50Steps() {}

    public static GameSteps steps() { return X50GameSteps.steps(); }
}
