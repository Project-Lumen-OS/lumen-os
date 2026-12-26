// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.panel.MenuTokens.*;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.picture.PicturePageSequences;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** What the menu refuses before anything is sent, with its note, and what the stock asks before a value. Plain Java. */
public final class Mt9681Rules {
    private Mt9681Rules() {}

    /**
     * The entries the stock refuses while the game mode runs at top speed (assets/platform/common.json: the
     * gameModeFast item of autoKeystone, manualKeystone, pictureZoom, zoomDisplacement and screenRotation, each with the
     * toast "游戏模式-极速下不支持...", gameFastText): GeometrySession.gameFast, read with every state read (blocked) and again on the
     * HAL thread right before Auto keystone now and in the corner and rotation pages.
     */
    static final Set<FeatureId> GAME_FAST_REFUSED = Collections.unmodifiableSet(EnumSet.of(FeatureId.KEYSTONE_AK_NOW,
            FeatureId.KEYSTONE_FIT_NOW, FeatureId.KEYSTONE_MANUAL, FeatureId.ZOOM, FeatureId.ZOOM_MOVE, FeatureId.KEYSTONE_ROTATION));

    /** The entries that move the picture or a motor: refused while something without a page has the motors (GeometryOwner). */
    static final Set<FeatureId> MOVES = Collections.unmodifiableSet(EnumSet.of(FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_FIT_NOW, FeatureId.KEYSTONE_MANUAL,
            FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_RESTORE, FeatureId.ZOOM, FeatureId.ZOOM_MOVE, FeatureId.ZOOM_MEMORY,
            FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_AF_NOW));

    /** The text of the note for {@code f}, null = it may move: an auto keystone runs, also the vendor's own, or the lens moves. */
    public static String taken(FeatureId f) {
        GeometryOwner.Refusal why = MOVES.contains(f) ? GeometryOwner.refusal() : null;
        return why == null ? null : why == GeometryOwner.Refusal.KEYSTONE ? "lumen_auto_keystone_is_running_try" : "lm_moving";
    }

    /**
     * The toast of a refused entry, by its stock mutex list (common.json gameModeFast toasts, "游戏模式-极速下不支持..."):
     * autoKeystone ("%s" = the auto keystone name), manualKeystone, pictureZoom and zoomDisplacement (both "zoom and
     * shift"), screenRotation; null for an entry the game mode does not refuse.
     */
    static String gameFastText(FeatureId f) {
        switch (f) {
            case KEYSTONE_AK_NOW: case KEYSTONE_FIT_NOW: return "game_fast_ak";
            case KEYSTONE_MANUAL: return "game_fast_keystone";
            case ZOOM: case ZOOM_MOVE: return "game_fast_zoom";
            case KEYSTONE_ROTATION: return "game_fast_rotation";
            default: return null;
        }
    }

    /** The features with a value whose stock menu asks first. */
    static final Set<FeatureId> ASKS = Collections.unmodifiableSet(EnumSet.of(FeatureId.EYE, FeatureId.GAME_SPEED,
            FeatureId.PROJECTION_MODE, FeatureId.PICTURE_MODE));

    /**
     * The stock question before a value, or null: eye protection off and on (newsettings MoreRepository dialogs, on with
     * the camera notice), top game speed (switchGameModeSpeed dialog: the corners go back to the full frame), ceiling
     * while not on the ceiling (ProjectionViewModel PROJECTION_SETTINGS_HOIST). The performance picture mode (RS30): the
     * stock overheating warning, which opens on its Switch button, unless the vendor already reports that mode (stock
     * returns before it). What could not be read (null) is asked.
     */
    public static Confirm question(FeatureId feature, String value, Boolean eyeOnNow, Integer putNow, Integer pictureNow) {
        if (FeatureId.EYE == feature) {
            if (EYE_OFF.equals(value)) {
                return Boolean.FALSE.equals(eyeOnNow) ? null : new Confirm("eye_off_title", "eye_off_desc", "eye_off_confirm");
            }
            return Boolean.TRUE.equals(eyeOnNow) ? null : new Confirm("eye_on_title", "eye_on_desc", "eye_on_confirm");
        }
        if (FeatureId.GAME_SPEED == feature && SPEED_TOP.equals(value)) {
            return new Confirm("speed_top", "speed_top_confirm", "speed_switch");
        }
        if (FeatureId.PICTURE_MODE == feature && PM_PERFORMANCE.equals(value)) {
            return pictureNow != null && pictureNow == PicturePageSequences.PERFORMANCE_MODE ? null
                    : new Confirm("pm_performance", "pm_performance_desc", "pm_performance_confirm", true);
        }
        if (FeatureId.PROJECTION_MODE == feature && Placement.CEILING.token.equals(value)) {
            return putNow != null && !GeometrySequences.ceilingNeedsConfirm(putNow) ? null
                    : new Confirm("ceiling_title", "ceiling_desc", "ceiling_confirm");
        }
        return null;
    }
}
