// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.projector.game.GameItem;
import org.lumen.projector.game.GamePrefs;
import org.lumen.projector.game.GmpfGame;

/** The game menu of a gmpf projector: {@link GameMenuIo} with the console marks of the user and the rows of the common menu. */
public final class GmpfGameMenu implements GameMenuIo.Unit {
    private final Context app;
    private final GamePrefs prefs;

    private GmpfGameMenu(Context app) {
        this.app = app;
        this.prefs = new GamePrefs(app);
    }

    public static GameMenuIo io(Context c) {
        Context app = c.getApplicationContext();
        return new GameMenuIo(GmpfGame.writes(app), new GmpfGameMenu(app), () -> ProjectorMenu.store(app));
    }

    @Override public boolean console(int port) { return prefs.marked(port); }

    @Override public String option(GameItem i, int value) {
        GmpfStock stock = ((GmpfFeatures) ProjectorMenu.store(app).device()).stock;
        switch (i) {
            case SPEED: return stock.speeds().token(stock.speedShown(value));
            case ASPECT: return GmpfTables.ASPECT.token(value);
            case SUPER_RESOLUTION: return value == 1 ? "on" : "off";
            default: return null;
        }
    }
}
