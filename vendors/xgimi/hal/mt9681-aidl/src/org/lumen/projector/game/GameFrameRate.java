// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import org.lumen.aipq.GameOriginalFrame;
import org.lumen.aipq.PictureHold;
import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.Mt9681Features;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.picture.PictureSequences;
import org.lumen.projector.picture.ProPictureHal;
import org.lumen.projector.source.HdmiHal;
import org.lumen.projector.source.HdmiRules;

import java.util.Set;
import java.util.function.Consumer;

/**
 * The MT9681 driver of org.lumen.aipq.GameOriginalFrame, the option Allow original frame rate in game mode (Game page
 * row game.native_fps, off = stock), on the units whose motion compensation offers the original frame (Mt9681Features:
 * ModelMenu.originalFrame, the game mode row). The vendor keeps the original frame per picture key and
 * game mode switches to the game picture's own key (xgimipq.db settings_field_info, DispDispatchV4::_setGameModeState;
 * the working notes). Calls, each only while the option is on or a game picture is owed its own
 * value: DM 148 getGameModeProp (state 0 = on), TV 4 the input on screen (an HDMI port, else nothing more), TV 78
 * getHdrType, then the motion compensation row's own stock calls (PictureSequences.frame3d: 161 / 32 read, 160(0, 1)
 * the original frame and DM 49 setOutputTiming(6) after it where the unit needs the stock timing step (the TITAN
 * v1.2.99, RealCinema.timingStep), 160(0, 0) + 31(0, level) any other level, Ultra 120 Hz on = DM 57 user timing 4 the
 * stock refusal). Looks: core GameKeep's moments (after the re-send of the style) and before a start by Mt9681Game, the
 * game mode row before its write, the option row after its write. HAL thread only.
 */
public final class GameFrameRate {
    private static volatile Consumer<String> sLog = s -> { };

    private GameFrameRate() {}

    /** Where the log lines go (Mt9681Game: logcat). */
    static void log(Consumer<String> sink) { sLog = sink == null ? s -> { } : sink; }

    /** This unit offers the option row: the model's rows (no vendor call). */
    public static Set<FeatureId> rows(String bootModel) {
        return Mt9681Features.featuresOf(bootModel);
    }

    /** The picture key on screen: the HDMI port (TV 4) and the HDR type (TV 78); null when no HDMI port is on screen. */
    private static String where(HdmiHal hdmi, ProPictureHal pro) throws Exception {
        int src = hdmi.currentInputSource();                                                       // TV 4
        if (!HdmiRules.isHdmi(src)) return null;
        return GameOriginalFrame.where(src, pro == null ? PictureHolds.SDR : pro.hdrType());         // TV 78
    }

    /**
     * One look at the picture on screen ({@code rows}: this unit's rows). Nothing read without the row, or while the
     * option is off and no game picture is owed its own value. Returns the log line.
     */
    public static String look(HdmiHal hdmi, ProPictureHal pro, PictureHal pic, Set<FeatureId> rows) {
        if (hdmi == null || pic == null || rows == null || !rows.contains(FeatureId.GAME_NATIVE_FPS)) return "kept: no row";
        GameOriginalFrame e = PictureHolds.frameGame();
        if (!e.busy()) return "kept: option off";
        String r;
        try {
            boolean game = GameState.running(hdmi.gameProp());                                   // DM 148
            String where = where(hdmi, pro);
            if (where == null) return "kept: no HDMI input on screen";
            int x = e.look(game, where, PictureSequences.frame3d(pic));
            r = (game ? "game mode, " : "outside game mode, ") + where + ": " + name(x)
                    + (e.keeps(where) ? " (original frame kept)" : "") + (e.owes(where) ? " (owed)" : "");
        } catch (Exception t) {
            r = "nothing read: " + t;
        }
        sLog.accept("original frame in game mode: " + r);
        return r;
    }

    private static String name(int result) {
        switch (result) {
            case PictureHold.WRITTEN: return "written";
            case PictureHold.SAME: return "as it is";
            case PictureHold.FAILED: return "not taken";
            default: return "nothing to do";
        }
    }
}
