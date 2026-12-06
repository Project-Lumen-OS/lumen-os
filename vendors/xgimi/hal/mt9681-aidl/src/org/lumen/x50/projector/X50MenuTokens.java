// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;

import java.util.Locale;

/** Tokens of the X50 menu profiles and their stock wire values: plain data and pure mappings. */
final class X50MenuTokens {
    private X50MenuTokens() {}

    /** eye options (stock more_eye_state: switch, follow, be at ease; the RS30 old line more_eye: the switch only). */
    static final String EYE_OFF = "off", EYE_ON = "on", EYE_FOLLOW = "follow", EYE_REST = "rest";

    /** sound.mode tokens in the X50 tree order (sound_effect) and their values (Sequences.SOUND_MODES). */
    static final String[] SOUND_TOKENS = {"ai", "music", "movie", "karaoke", "sports", "standard"};

    /** sound.enhancement tokens in the stock sound_strong_effect order (Harman Kardon v5, DTS Virtual:X) and their process types. */
    static final String[] ENHANCEMENT_TOKENS = {"harman", "dts_vx"};
    static final int[] ENHANCEMENT_TYPES = {SoundHal.PROCESS_HARMAN, SoundHal.PROCESS_DTS_VX};

    /** The process type of a sound.enhancement token, -1 for none. */
    static int enhancementType(String token) {
        for (int i = 0; i < ENHANCEMENT_TOKENS.length; i++) if (ENHANCEMENT_TOKENS[i].equals(token)) return ENHANCEMENT_TYPES[i];
        return -1;
    }

    /**
     * The token of a read process type as stock SoundHelper.getDtsModeV5 names it: DTS Virtual:X for 5, nothing marked for
     * DTS (100), Dolby (3) or Histen (7), which these trees do not offer, Harman Kardon for every other value.
     */
    static String enhancementToken(int type) {
        if (type == SoundHal.PROCESS_DTS_VX) return ENHANCEMENT_TOKENS[1];
        if (type == SoundHal.PROCESS_DTS || type == STOCK_PROCESS_DOLBY || type == STOCK_PROCESS_HISTEN) return "";
        return ENHANCEMENT_TOKENS[0];
    }

    /** Stock DtsSoundEnum types that have no node on these trees. */
    private static final int STOCK_PROCESS_DOLBY = 3, STOCK_PROCESS_HISTEN = 7;

    /** sound.format tokens and the stock wire values (AudioRules.FORMATS: PCM, Passthrough, Auto). */
    static final String[] FORMAT_TOKENS = {"pcm", "passthrough", "auto"};

    static final String[] RANGE_TOKENS = {"auto", "full", "limited"};
    static final String EDID_14 = "hdmi_1_4", EDID_20 = "hdmi_2_0";
    static final String[] GAME_TOKENS = {"off", "on", "auto"};
    static final String SPEED_BASIC = "basic", SPEED_TOP = "top_speed";
    static final String ALLM_SIGNAL = "signal", ALLM_DEVICE = "device";
    static final String PUT_AUTO = "auto", PUT_TABLE = "table", PUT_CEILING = "ceiling";
    /** picture.mode token of the stock performance mode (RS30 only, behind the stock warning) */
    static final String PM_PERFORMANCE = "performance";
    /** picture.mode token of the stock IMAX Enhanced mode (vendor 2, offered for IMAX Enhanced and HDR10 content) */
    static final String PM_IMAX = "imax";
    /**
     * picture.aspect tokens in the stock image_ratio_info order (auto, 4:3, 16:9, original size) and the GmTvManager 35 /
     * 36 values stock sends for them (GmDisplayManager.getVideoRatioFromCommonVal on GMPF2: auto 3 -> 2, 4:3 2 -> 0,
     * 16:9 1 -> 1, original 5 -> 4).
     */
    static final String[] ASPECT_TOKENS = {"auto", "r4_3", "r16_9", "original"};
    static final int[] ASPECT_VALUES = {HdmiHal.ASPECT_AUTO, HdmiHal.ASPECT_4_3, HdmiHal.ASPECT_16_9, HdmiHal.ASPECT_ORIGINAL};

    /**
     * picture.iris tokens, values Sequences.IRIS_LEVELS (dynamic 0, then f/2.0 .. f/7.0 = 20 .. 70, and the single
     * iris' f/3.5 and f/5.0 = 35 and 50).
     */
    static final String[] IRIS_TOKENS = {"dynamic", "f2", "f3", "f4", "f5_5", "f7", "f3_5", "f5"};
    /** The iris options in the map order of the stock tree node picture_iris_ring_adjustment_diana (X50, TITAN). */
    static final String[] IRIS_DIANA = {"dynamic", "f2", "f3", "f4", "f5_5", "f7"};
    /** The iris options in the map order of picture_iris_ring_adjustment_athena3ultramax (RS30): dynamic last. */
    static final String[] IRIS_ATHENA3_ULTRA_MAX = {"f2", "f3", "f4", "f5_5", "f7", "dynamic"};
    /** The single iris of picture_iris_ring_adjustment_athena3 (RS30 Ultra G0170) in its map order: dynamic last. */
    static final String[] IRIS_ATHENA3 = {"f2", "f3_5", "f5", "dynamic"};

    static int irisValue(String token) {
        for (int i = 0; i < IRIS_TOKENS.length; i++) if (IRIS_TOKENS[i].equals(token)) return Sequences.IRIS_LEVELS[i];
        return -1;
    }

    /** The token of a GetIrisLevel read, null outside the stock map (no value invented). */
    static String irisToken(int v) {
        for (int i = 0; i < Sequences.IRIS_LEVELS.length; i++) if (Sequences.IRIS_LEVELS[i] == v) return IRIS_TOKENS[i];
        return null;
    }

    /** picture.pq items as the menu names them and the X50 picture items. */

    /** Refusal notes (string resource names of this app). */
    static final String R_HDMI_ONLY = "hdmi_only", R_UNAVAILABLE = "unavailable", R_BOOST = "light_boost",
            R_AK = "ak_not_started", R_NOT_OFFICE = "black_not_office", R_DB_OFF = "db_off";
    /** The iris refused by the picture mode: office, performance (stock newsettings), another vendor mode (RS30). */
    static final String R_IRIS_OFFICE = "iris_not_office", R_IRIS_PERFORMANCE = "iris_not_performance",
            R_IRIS_PICTURE_MODE = "iris_not_picture_mode";
    /** Refusal notes of the family picture rows: the shared menu's own texts (apps/core/lumen-menu). */
    static final String R_GAMMA_MANUAL = "lumen_m_gamma_refused", R_HDR10 = "lumen_m_hdr10_only";
    /**
     * Refusal notes of the aspect ratio in the game mode and the gamut under Boost: this app's aliases of the shared
     * vocabulary (apps/core/lumen-common-strings). The picture settings page says the stock texts of the shared
     * PictureSettingsRule.
     */
    static final String R_GAME = "blocked_game", R_NOT_BOOST = "rules_not_boost";
    /** The stock Boost refusals (newsettings three_d_not_image_mode, imax_enhanced_dont_support), this app's strings. */
    static final String R_BOOST_3D = "boost_not_3d", R_BOOST_IMAX = "boost_not_imax";
    /** Refusal notes of the colour and screen pages and the original frame (rs30-parity-picture2), the shared menu's texts. */
    static final String R_ORIGINAL_120 = "lumen_m_original_120", R_ORIGINAL_3D = "lumen_m_original_3d",
            R_IMAX_GAIN = "lumen_m_imax_no_gain", R_IMAX_FILTER = "lumen_m_imax_no_filter";
    /**
     * The stock toasts after a refused timing step of the original frame (TITAN v1.2.99, PictureSequences.originalWrite):
     * video_not_imax and video_not_120 (that one says to switch during video playback), the shared menu's texts.
     */
    static final String R_ORIGINAL_IMAX = "lumen_m_original_imax", R_ORIGINAL_VIDEO = "lumen_m_original_video";

    /** The level angles as the old menu and the stock dialog show them (Menu.angleText), or null when not read. */
    static MenuState anglesState(float[] a) {
        if (a == null || a.length < 2) return null;
        return MenuState.builder().put(FeatureId.KEYSTONE_ANGLE_H, Menu.angleText(a[0]))
                .put(FeatureId.KEYSTONE_ANGLE_V, Menu.angleText(a[1])).build();
    }

    static int soundValue(String token) {
        for (int i = 0; i < SOUND_TOKENS.length; i++) if (SOUND_TOKENS[i].equals(token)) return Sequences.SOUND_MODES[i];
        return -1;
    }

    static String soundToken(int v) {
        for (int i = 0; i < Sequences.SOUND_MODES.length; i++) if (Sequences.SOUND_MODES[i] == v) return SOUND_TOKENS[i];
        return null;
    }

    static String formatWire(String token) {
        for (int i = 0; i < FORMAT_TOKENS.length; i++) if (FORMAT_TOKENS[i].equals(token)) return AudioRules.FORMATS[i];
        return null;
    }

    static String formatToken(String wire) {
        for (int i = 0; i < AudioRules.FORMATS.length; i++) if (AudioRules.FORMATS[i].equals(wire)) return FORMAT_TOKENS[i];
        return null;
    }

    /** sound.output token of an AudioRules kind (lower case), and back; null when not an X50 kind. */
    static String outputToken(String kind) {
        if (kind == null) return null;
        for (String k : new String[]{AudioRules.AUTO, AudioRules.SPEAKER, AudioRules.OPTICAL, AudioRules.ARC, AudioRules.BT, AudioRules.WIRED,
                AudioRules.USB}) {
            if (k.equals(kind)) return k.toLowerCase(Locale.ROOT);
        }
        return null;
    }

    static String outputKind(String token) {
        if (token == null) return null;
        String k = token.toUpperCase(Locale.ROOT);
        return outputToken(k) != null && outputToken(k).equals(token) ? k : null;
    }

    /** eye token of a model whose eye row is one switch (its profile's eye options are off / on, {@link #eyeModes}). */
    static String eyeSwitchToken(Boolean on) {
        return on == null ? null : on ? EYE_ON : EYE_OFF;
    }

    /**
     * Does the eye row of this model's menu profile offer the vendor modes (follow / rest: DisplayManager 126 / 127)?
     * The menu layers say it (vendors/xgimi/lines/x50 and lines/rs30: off / follow / rest; the RS30 old line rs30-v1:
     * off / on); no options or the switch = only the switch calls 61 / 62.
     */
    static boolean eyeModes(java.util.List<String> options) {
        return options != null && (options.contains(EYE_FOLLOW) || options.contains(EYE_REST));
    }

    static String eyeToken(Boolean on, Integer mode) {
        if (on == null) return null;
        if (!on) return EYE_OFF;
        if (mode == null) return null;
        if (mode == Hal.EYE_MODE_FOLLOW) return EYE_FOLLOW;
        if (mode == Hal.EYE_MODE_FULL) return EYE_REST;
        return null;
    }

    static String placementToken(Placement p) {
        if (p == null) return null;
        switch (p) {
            case AUTO: return PUT_AUTO;
            case DESK: return PUT_TABLE;
            case CEILING: return PUT_CEILING;
            default: return null;
        }
    }

    static HalToggle toggleOf(FeatureId feature) {
        switch (feature) {
            case KEYSTONE_REALTIME: return HalToggle.MOVE_AK;
            case KEYSTONE_ON_POWER: return HalToggle.POWER_ON_AK;
            case KEYSTONE_CURTAIN: return HalToggle.SCREEN_ALIGN;
            case KEYSTONE_OBSTACLE: return HalToggle.OBSTACLE;
            case FOCUS_SMART: return HalToggle.SMART_AF;
            default: return null;
        }
    }

    static PictureItem pqItem(FeatureId key) {
        if (key == null || key.parent != FeatureId.PICTURE_PQ) return null;
        switch (key.item) {
            case "brightness": return PictureItem.BRIGHTNESS;
            case "contrast": return PictureItem.CONTRAST;
            case "saturation": return PictureItem.SATURATION;
            case "sharpness": return PictureItem.SHARPNESS;
            default: return null;
        }
    }
}
