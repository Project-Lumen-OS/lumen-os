// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/** Why the stock refuses a change, and the text that Lumen shows for it (the meaning of the stock in our own words). */
public enum RefusalReason {
    NONE(null),
    GAME("blocked_game"),
    TOP_SPEED("rules_not_top_speed"),
    PERFORMANCE("rules_not_performance"),
    OFFICE("rules_not_office"),
    THREE_D("panel_ultra120_3d"),
    BOOST("rules_not_boost"),
    NATIVE_FPS("rules_not_native_fps"),
    ULTRA_120("rules_not_ultra120"),
    DOLBY_VISION("rules_dv_active"),
    HDR("rules_not_hdr"),
    NO_VIDEO("panel_3d_need_video"),
    HIGH_FRAME_RATE("rules_not_hfr"),
    CLOSE_HFR("rules_close_hfr"),
    NOT_HDMI("panel_game_hdmi_only");

    private final String text;

    RefusalReason(String text) { this.text = text; }

    /**
     * The name of the text, null for {@link #NONE}. The stock has two for 3D: "turn off 3D and try again" (picture mode, colour
     * temperature, Ultra 120, game, brightness: {@code turnOff3d}) and "not supported in 3D" (the keystone, the aspect ratio, the
     * original frame rate).
     */
    public String text(boolean turnOff3d) { return this == THREE_D && turnOff3d ? "panel_boost_3d" : text; }
}
