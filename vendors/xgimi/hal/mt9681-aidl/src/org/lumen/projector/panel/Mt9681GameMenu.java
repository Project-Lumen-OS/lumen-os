// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.hdmi.SwitchBlank;
import org.lumen.projector.game.GameItem;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.Mt9681Game;
import org.lumen.projector.model.RealCinema;
import org.lumen.projector.model.Unit;
import org.lumen.projector.picture.PictureSequences;

/** The game menu of an MT9681 projector: {@link GameMenuIo} with the VRR rule of the unit's own stock and the rows of the menu. */
public final class Mt9681GameMenu implements GameMenuIo.Unit {
    /** The stock feature.xml key of the rule "VRR only at top speed" (xhplayer Feature, the vendor's game mode). */
    static final String VRR_TOP_SPEED = "support_vrr_only_at_top_speed";
    private Mt9681GameMenu() {}

    public static GameMenuIo io(Context c) {
        final Context app = c.getApplicationContext();
        return new GameMenuIo(Mt9681Game.writes(app), new Mt9681GameMenu(), () -> ProjectorMenu.store(app));
    }

    /**
     * The key of the boot model's own feature.xml, which the stock reads at run time too (absent: false). The stock files differ by
     * version under one image: the RS30 Ultra Max Flagship says true on v1.1.42 and false from v1.1.66, with the same player and vendor.
     */
    @Override public Boolean vrrTopSpeed() { return vrrTopSpeed(RealCinema.featureXml(Unit.model())); }

    static Boolean vrrTopSpeed(String xml) { return xml == null ? null : SwitchBlank.featureOn(xml, VRR_TOP_SPEED, false); }

    @Override public String option(GameItem i, int value) {
        switch (i) {
            case SPEED: return GameState.topSpeed(value) ? MenuTokens.SPEED_TOP : MenuTokens.SPEED_BASIC;
            case ASPECT: return Mt9681HdmiRows.aspectToken(value);
            case SUPER_RESOLUTION: return value == 1 ? "on" : "off";
            case COLOR_SPACE: return PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, value);
            default: return null;
        }
    }
}
