// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameMode;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.GameSwitch;
import org.lumen.projector.game.Play6GameHal;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Values;

import java.util.function.Consumer;


/** HDMI colour range, aspect ratio, HDMI mode and game mode: HDMI on screen only, checked right before the write. */
final class Play6HdmiRows extends Play6Rows {
    Play6HdmiRows(Play6Features menu) { super(menu); }

    @Override
    String writeHal(FeatureId feature, String value, boolean on, Play6Gmpf g, Play6Gmpf2 g2) throws Exception {
        switch (feature) {
            case HDMI_RANGE: {
                Integer w = Play6MenuGates.HDMI_RANGE.wire(value);
                if (w == null) throw new IllegalArgumentException("range " + value);
                if (!InputWindow.get().onHdmi(g::getCurrentInputSource, "635")) return "panel_game_hdmi_only";
                if (!g.setHdmiRange(Play6Values.hdmiRange(w))) throw new IllegalStateException("635 returned false");
                return null;
            }
            case PICTURE_ASPECT: {
                Integer w = Play6MenuGates.ASPECT.wire(value);
                if (w == null) throw new IllegalArgumentException("aspect " + value);
                if (!InputWindow.get().onHdmi(g::getCurrentInputSource, "665")) return "panel_game_hdmi_only";
                if (w == Play6MenuGates.ASPECT_ORIGINAL && !Play6MenuGates.originalFits(g.getHdmiInfo())) return "";
                if (!g.setAspectRatio(Play6Values.aspectRatio(w))) throw new IllegalStateException("665 returned false");
                return null;
            }
            case GAME_MODE: {
                Integer mode = Play6MenuGates.GAME_MODE.wire(value);
                if (mode == null) throw new IllegalArgumentException("game mode " + value);
                if (!InputWindow.get().onHdmi(g::getCurrentInputSource, "game mode")) return "panel_game_hdmi_only";
                if (!g2.isIdentityOpen()) return "toast_not_ready";
                GameHal h = new Play6GameHal(g, g2);
                // what the vendor reads afterwards counts more than its answer
                if (!GameSwitch.set(h, mode) && GameState.mode(GameState.of(h.gameProp())) != mode) throw new IllegalStateException("the vendor said no");
                GameMode.chosen(app, h, mode);
                return null;
            }
            default:
                return OTHER;
        }
    }

    /** HDMI mode (asked by the menu: the source reconnects): 660, HDMI on screen only. */
    void setEdid(String value, Play6MenuGates.Read r, Consumer<Result> cb) {
        Integer v = Play6MenuGates.EDID.wire(value);
        if (v == null || v.equals(r.edid)) { refuse(cb, null); return; }
        write("660 edid " + v, cb, (g, g2) -> {
            if (!InputWindow.get().onHdmi(g::getCurrentInputSource, "660")) return "panel_game_hdmi_only";
            if (!g.setEdidVersion(v)) throw new IllegalStateException("660 returned false");
            return null;
        });
    }
}
