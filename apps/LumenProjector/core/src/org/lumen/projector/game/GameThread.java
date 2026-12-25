// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import org.lumen.projector.SafeHandler;

/** "lumen-game": the CEC list and the preferences are read here, so neither the light nor the menu waits for them. */
public final class GameThread implements GameTimer {
    private final SafeHandler h = SafeHandler.newThread("lumen-game");

    @Override public void later(Runnable r, long ms) {
        h.removeCallbacks(r);
        h.postDelayed(r, ms);
    }

    @Override public void drop(Runnable r) { h.removeCallbacks(r); }
}
