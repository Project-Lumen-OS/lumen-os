// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.AutoSwitch;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GameState;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.power.MotionHold;

/** What the second interface of the vendor has for the menu of both gmpf families, in the order in which it is asked, after {@link GmpfSettings}. */
final class Gmpf2Settings extends GmpfRows {
    Gmpf2Settings(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        toggle(FeatureId.PICTURE_AI_CONTRAST).reads((g, g2) -> g2.getAiContrast()).tries((on, g, g2) -> {
            boolean yes = g2.setAiContrast(on);
            ContrastHold.chose(ContrastHold.AI, g, g2);
            return yes;
        });
        toggle(FeatureId.PICTURE_SUPER_RES).reads((g, g2) -> g2.getSuperResolution()).tries((on, g, g2) -> g2.setSuperResolution(on));
        toggle(FeatureId.PICTURE_NATIVE_FPS).reads((g, g2) -> g2.getNativeFrameRate()).writes(own::nativeFps);
        // written by GmpfGameRows
        reads((in, g, g2) -> in.put(FeatureId.GAME_ALLM, g2.getAllmAutoSwitch() ? 1 : 0));
        // one switch of the stock for both
        toggle(FeatureId.FOCUS_SMART).reads((g, g2) -> g2.getSmartAutofocus()).first(on -> MotionHold.userSetFocus()).tells((on, g, g2) -> {
            g2.setSmartAutofocus(on);
            g.setMoveAf(on);
        });
        toggle(FeatureId.PICTURE_AUTO_SWITCH).reads((g, g2) -> g2.getAutoSwitch()).writes((on, g, g2) -> {
            if (on && !AutoSwitch.shown(g.getPictureModeRaw(), false, g.getHdrType())) return Result.refused(null, null);
            g2.setAutoSwitch(on);
            return GmpfFeatures.SEE;
        });
        reads((in, g, g2) -> {
            if (in.gameOption == null) return;
            GameState game = GameState.of(g2.getGameModeProp(), in.gameOption);
            if (game == null) return;
            in.gameMode = game.mode();
            in.gameRuns = game.running;
        });
    }
}
