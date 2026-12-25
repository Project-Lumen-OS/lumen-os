// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import org.lumen.projector.hal.GameModeType;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;

/** {@link GameHal} of the Play 6: the game mode alone, this projector has no game menu. */
public final class Play6GameHal implements GameHal {
    private final Play6Gmpf g;
    private final Play6Gmpf2 g2;

    public Play6GameHal(Play6Gmpf g, Play6Gmpf2 g2) {
        this.g = g;
        this.g2 = g2;
    }

    @Override public int currentInputSource() throws Exception { return g.getCurrentInputSource(); }

    @Override public int gameOption() throws Exception { return g.getGameModeOptionRaw(); }

    @Override public boolean gameOptionSet(int option) throws Exception { return g.setGameModeOptionRaw(option); }

    @Override public int[] gameProp() throws Exception { return g2.getGameModeProp(); }

    @Override public boolean gameStateSet(boolean on) throws Exception { return g2.setGameModeState(on); }

    @Override public boolean gameTypeSet(boolean auto) throws Exception { return g2.setGameModeType(auto ? GameModeType.AUTO : GameModeType.MANUAL); }

    /** The speed is no part of the answer that Lumen compares here: it is neither shown nor written on this projector. */
    @Override public GameState gameNow() throws Exception { return GameState.of(gameProp()); }

    /** No such switch: the device decides. */
    @Override public boolean allm() { return false; }
}
