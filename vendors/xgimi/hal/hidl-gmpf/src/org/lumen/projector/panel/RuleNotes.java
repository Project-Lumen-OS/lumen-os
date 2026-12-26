// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.R;

/**
 * The note of each {@link RefusalReason} (our words, stock meaning). Stock has two 3D
 * texts: "turn off 3D and try again" (picture mode, colour temperature, Ultra 120, game, brightness) and "not
 * supported in 3D" (keystone family, aspect ratio, original frame rate); the caller says which one.
 */
public final class RuleNotes {
    private RuleNotes() {}

    public static int note(RefusalReason w, boolean turnOff3d) {
        switch (w) {
            case GAME: return R.string.blocked_game;
            case TOP_SPEED: return R.string.rules_not_top_speed;
            case PERFORMANCE: return R.string.rules_not_performance;
            case OFFICE: return R.string.rules_not_office;
            case THREE_D: return turnOff3d ? R.string.panel_boost_3d : R.string.panel_ultra120_3d;
            case BOOST: return R.string.rules_not_boost;
            case NATIVE_FPS: return R.string.rules_not_native_fps;
            case ULTRA_120: return R.string.rules_not_ultra120;
            case DOLBY_VISION: return R.string.rules_dv_active;
            case HDR: return R.string.rules_not_hdr;
            case NO_VIDEO: return R.string.panel_3d_need_video;
            case HIGH_FRAME_RATE: return R.string.rules_not_hfr;
            case CLOSE_HFR: return R.string.rules_close_hfr;
            case NOT_HDMI: return R.string.panel_game_hdmi_only;
            default: return 0;
        }
    }
}
