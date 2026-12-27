// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.control.Words;
import org.lumen.hdmi.EdidModes;
import org.lumen.projector.hal.HdmiGmpf;
import org.lumen.projector.hal.SoundGmpf;
import org.lumen.projector.picture.PicturePageSequences;

/** The tokens of the rows as the menu profiles name them, and their stock wire values: plain data and pure mappings. */
public final class MenuTokens {
    private MenuTokens() {}

    /** eye options (stock more_eye_state: switch, follow, be at ease; the RS30 old line more_eye: the switch only). */
    public static final String EYE_OFF = "off", EYE_ON = "on", EYE_FOLLOW = "follow", EYE_REST = "rest";

    /** The strong effects in the stock sound_strong_effect order (Harman Kardon v5, DTS Virtual:X) by their process types. */
    static final Words ENHANCEMENT = Words.of("harman", SoundGmpf.PROCESS_HARMAN, "dts_vx", SoundGmpf.PROCESS_DTS_VX);

    /**
     * The token of a read process type as stock SoundHelper.getDtsModeV5 names it: DTS Virtual:X for 5, nothing marked for
     * DTS (100), Dolby (3) or Histen (7), which these trees do not offer, Harman Kardon for every other value.
     */
    static String enhancementToken(int type) {
        if (type == SoundGmpf.PROCESS_DTS_VX) return ENHANCEMENT.word(type);
        if (type == SoundGmpf.PROCESS_DTS || type == STOCK_PROCESS_DOLBY || type == STOCK_PROCESS_HISTEN) return "";
        return ENHANCEMENT.word(SoundGmpf.PROCESS_HARMAN);
    }

    /** Stock DtsSoundEnum types that have no node on these trees. */
    private static final int STOCK_PROCESS_DOLBY = 3, STOCK_PROCESS_HISTEN = 7;

    /** Stock SignalEnum COLOR_RANGE. */
    public static final Words RANGE = Words.counted("auto", "full", "limited");
    static final Words EDID = Words.of("hdmi_1_4", EdidModes.COMPATIBLE, "hdmi_2_0", EdidModes.ENHANCED);
    static final String[] GAME_TOKENS = {"off", "on", "auto"};
    public static final String SPEED_BASIC = "basic", SPEED_TOP = "top_speed";
    static final String ALLM_SIGNAL = "signal", ALLM_DEVICE = "device";
    /** picture.mode token of the stock performance mode (RS30 only, behind the stock warning) */
    static final String PM_PERFORMANCE = "performance";
    /** picture.mode token of the stock IMAX Enhanced mode (vendor 2, offered for IMAX Enhanced and HDR10 content) */
    static final String PM_IMAX = "imax";
    /**
     * picture.aspect tokens in the stock image_ratio_info order (auto, 4:3, 16:9, original size) and the GmTvManager 35 /
     * 36 values stock sends for them (GmDisplayManager.getVideoRatioFromCommonVal on GMPF2: auto 3 -> 2, 4:3 2 -> 0,
     * 16:9 1 -> 1, original 5 -> 4).
     */
    public static final Words ASPECT = Words.of("auto", HdmiGmpf.ASPECT_AUTO, "r4_3", HdmiGmpf.ASPECT_4_3, "r16_9", HdmiGmpf.ASPECT_16_9, "original", HdmiGmpf.ASPECT_ORIGINAL);

    /**
     * The stock iris values (picture.json map of the iris tree nodes picture_iris_ring_adjustment_diana and _athena3ultramax,
     * the same keys, StockLight holds each model's order): 0 dynamic, f/2.0, f/3.0, f/4.0, f/5.5, f/7.0, then the
     * single iris of picture_iris_ring_adjustment_athena3 (f/2.0, f/3.5, f/5.0, dynamic): f/3.5, f/5.0. The vendor
     * keeps one value for every picture mode but performance and office
     * (pq database settings_sto_mapping aperture_f_num_general, settings_field_info), factory default 0.
     */
    public static final Words IRIS = Words.of("dynamic", 0, "f2", PicturePageSequences.IRIS_F2, "f3", 30, "f4", 40, "f5_5", PicturePageSequences.IRIS_F5_5,
            "f7", PicturePageSequences.IRIS_F7, "f3_5", 35, "f5", 50);

    /** Refusal notes (string resource names of this app). */
    public static final String R_HDMI_ONLY = "hdmi_only", R_UNAVAILABLE = "unavailable", R_BOOST = "light_boost",
            R_AK = "ak_not_started", R_FIT_SWITCH = "fit_needs_switch", R_NOT_OFFICE = "black_not_office", R_DB_OFF = "db_off";
    /** The iris refused by the picture mode: office, performance (stock newsettings), another vendor mode (RS30). */
    public static final String R_IRIS_OFFICE = "iris_not_office", R_IRIS_PERFORMANCE = "iris_not_performance",
            R_IRIS_PICTURE_MODE = "iris_not_picture_mode";
    /** Refusal notes of the family picture rows: the shared menu's own texts (apps/core/lumen-menu). */
    static final String R_GAMMA_MANUAL = "lumen_m_gamma_refused", R_HDR10 = "lumen_m_hdr10_only";
    /**
     * Refusal notes of the aspect ratio in the game mode and the gamut under Boost: this app's aliases of the shared
     * vocabulary (apps/core/lumen-common-strings). The picture settings page says the stock texts of the shared
     * PictureSettingsRule.
     */
    public static final String R_GAME = "blocked_game", R_NOT_BOOST = "rules_not_boost";
    /** The stock Boost refusals (newsettings three_d_not_image_mode, imax_enhanced_dont_support), this app's strings. */
    public static final String R_BOOST_3D = "boost_not_3d", R_BOOST_IMAX = "boost_not_imax";
    /** Refusal notes of the colour and screen pages and the original frame, the shared menu's texts. */
    public static final String R_ORIGINAL_120 = "lumen_m_original_120", R_ORIGINAL_3D = "lumen_m_original_3d",
            R_IMAX_GAIN = "lumen_m_imax_no_gain", R_IMAX_FILTER = "lumen_m_imax_no_filter";
    /**
     * The stock toasts after a refused timing step of the original frame (TITAN v1.2.99, PictureSequences.originalWrite):
     * video_not_imax and video_not_120 (that one says to switch during video playback), the shared menu's texts.
     */
    public static final String R_ORIGINAL_IMAX = "lumen_m_original_imax", R_ORIGINAL_VIDEO = "lumen_m_original_video";

    /**
     * Does the eye row of this model's menu profile offer the vendor modes (follow / rest: DisplayManager 126 / 127)?
     * The menu layers say it (vendors/xgimi/lines/x50 and lines/rs30: off / follow / rest; the RS30 old line rs30-v1:
     * off / on); no options or the switch = only the switch calls 61 / 62.
     */
    static boolean eyeModes(java.util.List<String> options) {
        return options != null && (options.contains(EYE_FOLLOW) || options.contains(EYE_REST));
    }
}
