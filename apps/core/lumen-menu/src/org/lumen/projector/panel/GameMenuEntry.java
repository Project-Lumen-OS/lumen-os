// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

/**
 * The way from the projector menu to the game menu. The game menu is a module of its own (apps/core/lumen-gamemenu), only in
 * the app of a model whose profile has it, and it enters itself here when this unit can show it. Main thread.
 */
abstract class GameMenuEntry {
    private static GameMenuEntry sEntry;

    /** The game menu of this unit, null without one. */
    static GameMenuEntry get() { return sEntry; }

    static void set(GameMenuEntry entry) { sEntry = entry; }

    /** The gear is held: the game menu while game mode runs on the HDMI input on screen, else {@code fallback}. */
    abstract void onGearLong(Context c, Runnable fallback);

    /** A key of the remote asks for it: the game menu, or the stock note why not now. */
    abstract void onRequest(Context c);
}
