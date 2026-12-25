// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

import org.lumen.hdmi.SwitchBlank;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.projector.game.GameItem;
import org.lumen.projector.game.GameState;
import org.lumen.projector.panel.GameMenuIo;
import org.lumen.projector.panel.ProjectorMenu;

/** The game menu of an MT9681 projector: {@link GameMenuIo} with the VRR rule of the unit's own stock and the rows of the menu. */
public final class X50GameMenu implements GameMenuIo.Unit {
    /** The stock feature.xml key of the rule "VRR only at top speed" (xhplayer Feature, the vendor's game mode). */
    static final String VRR_TOP_SPEED = "support_vrr_only_at_top_speed";
    private final Context app;

    private X50GameMenu(Context app) { this.app = app; }

    public static GameMenuIo io(Context c) { return new GameMenuIo(X50Game.writes(), new X50GameMenu(c.getApplicationContext())); }

    /**
     * The key of the boot model's own feature.xml, which the stock reads at run time too (absent: false). The stock files differ by
     * version under one image: the RS30 Ultra Max Flagship says true on v1.1.42 and false from v1.1.66, with the same player and vendor.
     */
    @Override public Boolean vrrTopSpeed() { return vrrTopSpeed(RealCinema.featureXml(Unit.model())); }

    static Boolean vrrTopSpeed(String xml) { return xml == null ? null : SwitchBlank.featureOn(xml, VRR_TOP_SPEED, false); }

    /** What is a row of the menu too is told to everybody who reads that row. */
    @Override public void chosen(GameItem i, int value) {
        switch (i) {
            case SPEED: tell(FeatureId.GAME_SPEED, GameState.topSpeed(value) ? X50MenuTokens.SPEED_TOP : X50MenuTokens.SPEED_BASIC); break;
            case ASPECT: tell(FeatureId.PICTURE_ASPECT, X50HdmiRows.aspectToken(value)); break;
            case SUPER_RESOLUTION: tell(FeatureId.PICTURE_SUPER_RES, value == 1 ? "on" : "off"); break;
            case COLOR_SPACE: tell(FeatureId.PICTURE_GAMUT, PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, value)); break;
            default: break;
        }
    }

    private void tell(FeatureId f, String value) {
        FeatureStore store = ProjectorMenu.store(app);
        if (value != null && store.offers(f, FeatureStore.Origin.GAME_MENU)) store.wrote(f, value, FeatureStore.Origin.GAME_MENU);
    }
}
