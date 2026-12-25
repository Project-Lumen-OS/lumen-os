// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/** A vendor for a test that says itself which calls it takes: every other one is an error. */
abstract class NoGameHal implements GameHal {
    @Override public int currentInputSource() { throw GameHal.none("getCurrentInputSource"); }
    @Override public int gameOption() { throw GameHal.none("getGameModeOption"); }
    @Override public boolean gameOptionSet(int option) { throw GameHal.none("setGameModeOption"); }
    @Override public int[] gameProp() { throw GameHal.none("getGameModeProp"); }
    @Override public boolean gameStateSet(boolean on) { throw GameHal.none("setGameModeState"); }
    @Override public boolean gameTypeSet(boolean auto) { throw GameHal.none("setGameModeType"); }
}
