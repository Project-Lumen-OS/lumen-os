// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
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
        return new GameMenuIo(GmpfGame.writes(app), new GmpfGameMenu(app));
    }

    @Override public boolean console(int port) { return prefs.marked(port); }

    /** What is a row of the common menu too is told to everybody who reads that row. */
    @Override public void chosen(GameItem i, int value) {
        FeatureStore store = ProjectorMenu.store(app);
        GmpfStock stock = ((GmpfFeatures) store.device()).stock;
        switch (i) {
            case SPEED: tell(store, FeatureId.GAME_SPEED, stock.speeds().token(stock.speedShown(value))); break;
            case ASPECT: tell(store, FeatureId.PICTURE_ASPECT, GmpfTables.ASPECT.token(value)); break;
            case SUPER_RESOLUTION: tell(store, FeatureId.PICTURE_SUPER_RES, value == 1 ? "on" : "off"); break;
            default: break;
        }
    }

    private static void tell(FeatureStore store, FeatureId f, String value) {
        if (value != null && store.offers(f, FeatureStore.Origin.GAME_MENU)) store.wrote(f, value, FeatureStore.Origin.GAME_MENU);
    }
}
