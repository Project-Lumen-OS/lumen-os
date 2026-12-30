// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.panel.MenuTokens.EYE_OFF;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.projector.geometry.GeometryOwner;

import java.util.Map;
import java.util.Set;

/** What the menu refuses before anything is sent, with its note, and what the stock asks before a value. Plain Java. */
public final class Mt9681Rules {
    private Mt9681Rules() {}

    /**
     * The entries the stock refuses while the game mode runs at top speed, each with its toast (assets/platform/common.json, "游戏模式-极速下不支持...": the
     * gameModeFast item of autoKeystone, whose "%s" is the name of the auto keystone, manualKeystone, pictureZoom and zoomDisplacement, both "zoom and shift", and
     * screenRotation): GeometrySession.gameFast, read with every state read (blocked) and again on the HAL thread right before Auto keystone now and in the corner and
     * rotation pages.
     */
    static final Map<FeatureId, String> GAME_FAST = Map.of(FeatureId.KEYSTONE_AK_NOW, "game_fast_ak", FeatureId.KEYSTONE_FIT_NOW, "game_fast_ak",
            FeatureId.KEYSTONE_MANUAL, "game_fast_keystone", FeatureId.ZOOM, "game_fast_zoom", FeatureId.ZOOM_MOVE, "game_fast_zoom",
            FeatureId.ZOOM_SHIFT, "game_fast_zoom",
            FeatureId.KEYSTONE_ROTATION, "game_fast_rotation");

    /** The entries that move the picture or a motor: refused while something without a page has the motors (GeometryOwner). */
    static final Set<FeatureId> MOVES = Set.of(FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_FIT_NOW, FeatureId.KEYSTONE_MANUAL,
            FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_RESTORE, FeatureId.ZOOM, FeatureId.ZOOM_SHIFT, FeatureId.ZOOM_MOVE, FeatureId.ZOOM_MEMORY,
            FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_AF_NOW);

    /** The text of the note for {@code f}, null = it may move: an auto keystone runs, also the vendor's own, or the lens moves. */
    public static String taken(FeatureId f) {
        GeometryOwner.Refusal why = MOVES.contains(f) ? GeometryOwner.refusal() : null;
        return why == null ? null : why == GeometryOwner.Refusal.KEYSTONE ? "lumen_auto_keystone_is_running_try" : "lm_moving";
    }

    /** The stock asks before top game speed (switchGameModeSpeed dialog): the corners go back to the full frame. */
    static final Confirm TOP_SPEED = new Confirm("speed_top", "speed_top_confirm", "speed_switch");

    /** The stock questions before the eye protection goes off and on, that one with the camera notice (newsettings MoreRepository dialogs). {@code on}: the switch now, null when unread. */
    public static Confirm eyeQuestion(String value, Boolean on) {
        if (EYE_OFF.equals(value)) return Boolean.FALSE.equals(on) ? null : new Confirm("eye_off_title", "eye_off_desc", "eye_off_confirm");
        return Boolean.TRUE.equals(on) ? null : new Confirm("eye_on_title", "eye_on_desc", "eye_on_confirm");
    }
}
