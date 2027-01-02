// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.LinkedHashMap;
import java.util.Map;

import org.lumen.projector.R;

/**
 * The options of the settings with their words. A setting names its list in {@link FeatureId}. Which of the options a model has stands
 * in its menu.json; a list may have more, for a value of the vendor that no model offers has a name too. An option that no list has is
 * shown as "Other".
 */
public enum Choices implements Fact {
    /** No options, or the projector names them itself. */
    NONE,

    // ------------------------------------------------------------------ strengths

    LEVELS(option("low", R.string.lumen_m_level_low), option("medium", R.string.lumen_m_level_medium), option("high", R.string.lumen_m_level_high)),
    OFF_LEVELS(LEVELS, option("off", R.string.lumen_m_panel_off)),
    NOISE(OFF_LEVELS, option("auto", R.string.lumen_m_panel_auto)),
    /** Motion smoothing. */
    MOTION(option("off", R.string.lumen_m_panel_off), option("low", R.string.lumen_m_panel_low), option("medium", R.string.lumen_m_panel_medium),
            option("high", R.string.lumen_m_panel_high), option("original", R.string.lumen_m_memc_original)),
    ANTI_RBE(option("standard", R.string.lumen_m_panel_pm_standard), option("enhanced", R.string.lumen_m_anti_rbe_enhanced)),
    IRIS(option("dynamic", R.string.lumen_m_iris_dynamic), option("f2", R.string.lumen_m_iris_f2), option("f3", R.string.lumen_m_iris_f3),
            option("f3_5", R.string.lumen_m_iris_f3_5), option("f4", R.string.lumen_m_iris_f4), option("f5", R.string.lumen_m_iris_f5),
            option("f5_5", R.string.lumen_m_iris_f5_5), option("f7", R.string.lumen_m_iris_f7)),

    // ------------------------------------------------------------------ the picture

    /** The modes that a mode of the user can be based on. */
    BASE_MODES(option("standard", R.string.lumen_m_panel_pm_standard), option("movie", R.string.lumen_m_pm_movie), option("sport", R.string.lumen_m_panel_pm_sport),
            option("color_accuracy", R.string.lumen_m_panel_pm_color_accuracy, R.string.lumen_m_panel_tileval_pm_color_accuracy),
            option("bright", R.string.lumen_m_pm_bright), option("soft", R.string.lumen_m_pm_soft), option("cinema", R.string.lumen_m_pm_cinema),
            option("gorgeous", R.string.lumen_m_pm_gorgeous), option("eye_care", R.string.lumen_m_pm_eye_care), option("filmmaker", R.string.lumen_m_pm_filmmaker),
            option("isf_day", R.string.lumen_m_pm_isf_day), option("isf_night", R.string.lumen_m_pm_isf_night)),
    PICTURE_MODES(BASE_MODES, option("ai", R.string.lumen_m_panel_pm_ai, R.string.lumen_m_panel_tileval_pm_ai),
            option("performance", R.string.lumen_m_panel_pm_performance, R.string.lumen_m_panel_tileval_pm_performance),
            option("office", R.string.lumen_m_panel_pm_office), option("tv", R.string.lumen_m_pm_tv), option("imax", R.string.lumen_m_pm_imax),
            option("hdr_vivid", R.string.lumen_m_panel_pm_hdr_vivid), option("custom", R.string.lumen_m_pm_custom),
            option("dv_bright", R.string.lumen_m_dv_bright, R.string.lumen_m_fmt_dolby), option("dv_dark", R.string.lumen_m_dv_dark, R.string.lumen_m_fmt_dolby),
            option(PictureNow.GAME, R.string.lumen_m_pm_game), option(PictureNow.OTHER, R.string.lumen_other)),
    STYLES(option("standard", R.string.lumen_m_panel_pm_standard), option("movie", R.string.lumen_m_style_movie_d65),
            option("office", R.string.lumen_m_panel_pm_office), option("custom", R.string.lumen_m_pm_custom)),
    STYLE_FILTERS(option("original", R.string.lumen_m_original), option("custom", R.string.lumen_m_filter_custom)),
    COLOR_TEMPS(option("standard", R.string.lumen_m_ct_standard), option("balanced", R.string.lumen_m_ct_balanced), option("cool", R.string.lumen_m_ct_cool),
            option("fresh", R.string.lumen_m_ct_fresh), option("warm", R.string.lumen_m_ct_warm), option("soft", R.string.lumen_m_ct_soft),
            option("movie", R.string.lumen_m_ct_movie), option("color_temp_1", R.string.lumen_m_panel_ct_1), option("color_temp_2", R.string.lumen_m_panel_ct_2),
            option("d65", R.string.lumen_m_panel_ct_d65), option("custom", R.string.lumen_m_ct_custom)),
    /** "auto" is a value of the vendor that no model offers. */
    GAMUTS(option("native", R.string.lumen_m_gamut_native), option("bt2020", R.string.lumen_m_gamut_bt2020), option("p3", R.string.lumen_m_gamut_p3),
            option("bt709", R.string.lumen_m_gamut_bt709), option("srgb", R.string.lumen_m_gamut_srgb), option("adobe", R.string.lumen_m_gamut_adobe),
            option("auto", R.string.lumen_m_panel_auto)),
    /** "other" is a curve that no model offers. */
    GAMMAS(option("bt1886", R.string.lumen_m_gamma_bt1886), option("st2084", R.string.lumen_m_gamma_st2084), option("hlg", R.string.lumen_m_gamma_hlg),
            option("manual", R.string.lumen_m_gamma_manual), option("other", R.string.lumen_other)),
    GAMMA_VALUES(LEVELS, option("g1_8", R.string.lumen_m_gamma_1_8), option("g1_9", R.string.lumen_m_gamma_1_9), option("g2_0", R.string.lumen_m_gamma_2_0),
            option("g2_1", R.string.lumen_m_gamma_2_1), option("g2_2", R.string.lumen_m_gamma_2_2), option("g2_3", R.string.lumen_m_gamma_2_3),
            option("g2_4", R.string.lumen_m_gamma_2_4), option("g2_5", R.string.lumen_m_gamma_2_5), option("g2_6", R.string.lumen_m_gamma_2_6)),
    COLORS(option("red", R.string.lumen_m_red), option("green", R.string.lumen_m_green), option("blue", R.string.lumen_m_blue), option("cyan", R.string.lumen_m_cyan),
            option("magenta", R.string.lumen_m_magenta), option("yellow", R.string.lumen_m_yellow), option("skin", R.string.lumen_m_skin)),
    /** The gain of the screen, x10. */
    GAINS(option("5", R.string.lumen_m_gain_0_5), option("6", R.string.lumen_m_gain_0_6), option("7", R.string.lumen_m_gain_0_7), option("8", R.string.lumen_m_gain_0_8),
            option("9", R.string.lumen_m_gain_0_9), option("10", R.string.lumen_m_gain_1_0), option("11", R.string.lumen_m_gain_1_1), option("12", R.string.lumen_m_gain_1_2),
            option("13", R.string.lumen_m_gain_1_3), option("14", R.string.lumen_m_gain_1_4), option("15", R.string.lumen_m_gain_1_5), option("16", R.string.lumen_m_gain_1_6),
            option("17", R.string.lumen_m_gain_1_7), option("18", R.string.lumen_m_gain_1_8), option("19", R.string.lumen_m_gain_1_9), option("20", R.string.lumen_m_gain_2_0)),
    STEREO(option("off", R.string.lumen_m_3d_off), option("sbs", R.string.lumen_m_3d_sbs), option("tb", R.string.lumen_m_3d_tb),
            option("sbs_2d", R.string.lumen_m_3d_sbs_2d), option("tb_2d", R.string.lumen_m_3d_tb_2d), option("frame_packing", R.string.lumen_m_3d_frame_packing)),
    ASPECTS(option("auto", R.string.lumen_m_panel_auto), option("original", R.string.lumen_m_panel_aspect_original), option("r16_9", R.string.lumen_m_panel_aspect_16_9),
            option("r4_3", R.string.lumen_m_panel_aspect_4_3)),
    PLACEMENTS(option("auto", R.string.lumen_m_panel_proj_auto), option("table", R.string.lumen_m_panel_proj_table), option("ceiling", R.string.lumen_m_panel_proj_ceiling)),
    EYE_MODES(option("off", R.string.lumen_m_panel_off), option("on", R.string.lumen_m_panel_on), option("follow", R.string.lumen_m_eye_follow), option("rest", R.string.lumen_m_eye_rest)),

    // ------------------------------------------------------------------ HDMI, games, sound

    HDMI_RANGES(option("auto", R.string.lumen_m_panel_auto), option("full", R.string.lumen_m_hdmi_range_full), option("limited", R.string.lumen_m_hdmi_range_limited)),
    EDID(option("hdmi_1_4", R.string.lumen_m_edid_hdmi_1_4), option("hdmi_2_0", R.string.lumen_m_edid_hdmi_2_0),
            option("compat", R.string.lumen_m_hdmi_mode_compat), option("enhanced", R.string.lumen_m_hdmi_mode_enhanced)),
    GAME_MODES(option("off", R.string.lumen_m_panel_off), option("on", R.string.lumen_m_panel_on), option("auto", R.string.lumen_m_panel_auto)),
    GAME_SPEEDS(option("basic", R.string.lumen_m_panel_speed_standard), option("basic_hfr", R.string.lumen_m_panel_speed_standard_hfr),
            option("top_speed", R.string.lumen_m_panel_speed_top), option("top_speed_hfr", R.string.lumen_m_panel_speed_top_hfr)),
    ALLM(option("device", R.string.lumen_m_panel_allm_device), option("signal", R.string.lumen_m_panel_allm_signal)),
    SOUND_MODES(option("standard", R.string.lumen_m_panel_sound_standard), option("ai", R.string.lumen_m_panel_sound_ai), option("movie", R.string.lumen_m_panel_sound_movie),
            option("music", R.string.lumen_m_panel_sound_music), option("sports", R.string.lumen_m_panel_sound_sports), option("karaoke", R.string.lumen_m_panel_sound_karaoke)),
    ENHANCEMENTS(option("dts_vx", R.string.lumen_m_panel_dts_vx), option("harman", R.string.lumen_m_panel_harman)),
    OUTPUTS(option("auto", R.string.lumen_m_sound_output_auto), option("speaker", R.string.lumen_m_sound_output_speaker), option("wired", R.string.lumen_m_out_wired),
            option("bt", R.string.lumen_m_out_bt), option("arc", R.string.lumen_m_out_arc), option("optical", R.string.lumen_m_out_optical), option("usb", R.string.lumen_m_out_usb)),
    SOUND_FORMATS(option("auto", R.string.lumen_m_sound_format_auto), option("pcm", R.string.lumen_m_sound_format_pcm), option("passthrough", R.string.lumen_m_sound_format_passthrough)),

    // ------------------------------------------------------------------ General

    THEMES(option("light", R.string.lumen_qpd_theme_light), option("dark", R.string.lumen_qpd_theme_dark), option("auto", R.string.lumen_qpd_theme_auto)),
    SIDES(option("left", R.string.lumen_m_menu_left), option("right", R.string.lumen_m_menu_right)),
    DENSITIES(option("normal", R.string.lumen_m_menu_normal), option("compact", R.string.lumen_m_menu_compact)),
    ARROWS(option("at_once", R.string.lumen_m_menu_arrows_at_once), option("after_ok", R.string.lumen_m_menu_arrows_after_ok)),
    REFRESH(option("normal", R.string.lumen_m_signal_refresh_normal), option("fast", R.string.lumen_m_signal_refresh_fast)),
    ANIMATIONS(REFRESH, option("off", R.string.lumen_m_panel_off)),
    POWER_KEY(option("power_menu", R.string.lumen_m_power_key_menu), option("sleep", R.string.lumen_m_power_key_sleep)),
    GEAR_KEY(option("quick_menu", R.string.lumen_m_gear_key_quick), option("picture", R.string.lumen_m_gear_key_picture)),
    LAUNCHERS(option("lumen", R.string.lumen_m_launcher_lumen), option("classic", R.string.lumen_m_launcher_classic)),
    COLOUR_VISION(option("off", R.string.lumen_m_panel_off), option("gray", R.string.lumen_m_colour_vision_gray), option("red_green", R.string.lumen_m_colour_vision_red_green),
            option("green_red", R.string.lumen_m_colour_vision_green_red), option("blue_yellow", R.string.lumen_m_colour_vision_blue_yellow)),
    SAVERS(option("sky", R.string.lumen_m_dream_sky), option("gallery", R.string.lumen_m_dream_gallery), option("photos", R.string.lumen_m_dream_photos),
            option("clock", R.string.lumen_m_dream_clock)),
    SAVER_LIGHT(option("lowest", R.string.lumen_m_dream_light_lowest), option("low", R.string.lumen_m_dream_light_low), option("unchanged", R.string.lumen_m_dream_light_unchanged)),
    LANGUAGES(option("system", R.string.lumen_m_voice_lang_system), option("ru", R.string.lumen_m_lang_ru), option("en", R.string.lumen_m_lang_en),
            option("uk", R.string.lumen_m_lang_uk), option("kk", R.string.lumen_m_lang_kk), option("de", R.string.lumen_m_lang_de), option("fr", R.string.lumen_m_lang_fr),
            option("es", R.string.lumen_m_lang_es), option("it", R.string.lumen_m_lang_it), option("pt", R.string.lumen_m_lang_pt), option("pl", R.string.lumen_m_lang_pl),
            option("tr", R.string.lumen_m_lang_tr), option("zh", R.string.lumen_m_lang_zh), option("ja", R.string.lumen_m_lang_ja), option("ko", R.string.lumen_m_lang_ko),
            option("ar", R.string.lumen_m_lang_ar)),

    // ------------------------------------------------------------------ options without a word of their own

    /** The size of the screen. */
    INCHES(R.string.lumen_m_inches),
    PERCENT(R.string.lumen_m_wb_level),
    /** Times as org.lumen.system.ScreensaverDelay writes them ("m5", "never"). */
    TIMES,
    /** A letter or a number that is its own name. */
    AS_WRITTEN;

    /** An option by its token; {@code brief}: its name on a square tile, where the full one does not fit. */
    private record Option(String token, int text, int brief) {}

    /** The words around an option that is a number, a format with %1$d; 0: the number alone. */
    public final int number;
    private final Map<String, Option> options = new LinkedHashMap<>();

    Choices(int number) { this.number = number; }

    Choices(Option... options) { this(null, options); }

    /** The options of {@code list} and these. */
    Choices(Choices list, Option... more) {
        number = 0;
        if (list != null) options.putAll(list.options);
        for (Option o : more) options.put(o.token, o);
    }

    private static Option option(String token, int text) { return option(token, text, 0); }

    private static Option option(String token, int text, int brief) { return new Option(token, text, brief); }

    public boolean has(String token) { return options.containsKey(token); }

    /** The name of an option, a string resource; 0: it has none. */
    public int text(String token) {
        Option o = options.get(token);
        return o == null ? 0 : o.text;
    }

    /** Its name on a square tile, 0: the one of everywhere. */
    public int brief(String token) {
        Option o = options.get(token);
        return o == null ? 0 : o.brief;
    }
}
