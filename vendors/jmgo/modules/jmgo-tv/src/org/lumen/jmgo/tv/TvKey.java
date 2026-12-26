// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The allow list of the settings that Lumen reads and writes in the TV service of the chip, each with every value it may be sent: the only type
 * {@link TvConfig} accepts. Key and values are a row of vendors/jmgo/hal-tables/tvapi/keys.tsv (TvKeyTest keeps the two equal), which says where they
 * come from. The gains and offsets of the white balance, the EDID and what is measured in the factory have no row.
 */
public enum TvKey {
    /** Without the bright modes 4 and 11: the stock raises the currents of the lasers and the fans with them. */
    PICTURE_MODE("g_video__picture_mode", "3,5,6,7,8,9,15,17"),
    PC_MODE("g_fusion_picture__pc_mode", "0..1"),
    /** An action: the settings of the picture mode with this number are those of the factory again. */
    RESET("g_fusion_picture__pic_reset_def", "3,5,6,7,8,9,15,17"),
    BRIGHTNESS("g_video__brightness", "0..100"),
    CONTRAST("g_video__contrast", "0..100"),
    SATURATION("g_video__vid_sat", "0..100"),
    SHARPNESS("g_video__vid_shp", "0..20"),
    COLOR_TEMP("g_video__clr_temp", "1..3"),
    MOTION("g_video__vid_mjc_effect", "0..3"),
    GAMUT("g_video__vid_gamut_mapping_mode", "1,3,6,7"),
    GAMMA("g_disp__disp_gamma", "1..3"),
    LOCAL_CONTRAST("g_video__vid_local_contrast", "0..3"),
    DYNAMIC_CONTRAST("g_video__vid_luma", "0..3"),
    AI_CONTRAST("g_video__AI_contrast", "0..3"),
    /** The page of the stock hides the steps 1 and 3 and leaves off and this one. */
    SUPER_RES("g_video__vid_aisr", "0,2"),
    NOISE("g_video__vid_nr", "0..3"),
    HDR("g_video__vid_hdr", "0..1"),
    DOLBY_SIZE("g_video__vid_screen_size_of_home_projector", "60..300/10"),
    DOLBY_GAIN("g_video__vid_screen_gain_of_home_projector", "5..20"),
    HUE_RED("g_fusion_picture__color_tuner_hue_red", "0..100"),
    HUE_GREEN("g_fusion_picture__color_tuner_hue_green", "0..100"),
    HUE_BLUE("g_fusion_picture__color_tuner_hue_blue", "0..100"),
    HUE_CYAN("g_fusion_picture__color_tuner_hue_cyan", "0..100"),
    HUE_MAGENTA("g_fusion_picture__color_tuner_hue_magenta", "0..100"),
    HUE_YELLOW("g_fusion_picture__color_tuner_hue_yellow", "0..100"),
    HUE_SKIN("g_fusion_picture__color_tuner_hue_flesh", "0..100"),
    SATURATION_RED("g_fusion_picture__color_tuner_sat_red", "0..100"),
    SATURATION_GREEN("g_fusion_picture__color_tuner_sat_green", "0..100"),
    SATURATION_BLUE("g_fusion_picture__color_tuner_sat_blue", "0..100"),
    SATURATION_CYAN("g_fusion_picture__color_tuner_sat_cyan", "0..100"),
    SATURATION_MAGENTA("g_fusion_picture__color_tuner_sat_magenta", "0..100"),
    SATURATION_YELLOW("g_fusion_picture__color_tuner_sat_yellow", "0..100"),
    SATURATION_SKIN("g_fusion_picture__color_tuner_sat_flesh", "0..100");

    /** The name of the setting in the service. */
    public final String key;
    /** As the table writes them: {@code low..high}, with {@code /step} behind it, or each one. */
    final String text;
    /** Every value that may be sent, from the lowest. */
    public final List<Integer> values;

    TvKey(String key, String text) {
        this.key = key;
        this.text = text;
        this.values = parse(text);
    }

    private static List<Integer> parse(String text) {
        List<Integer> out = new ArrayList<>();
        int range = text.indexOf("..");
        if (range < 0) {
            for (String one : text.split(",")) out.add(Integer.valueOf(one));
        } else {
            String[] end = text.substring(range + 2).split("/");
            int step = end.length > 1 ? Integer.parseInt(end[1]) : 1;
            for (int v = Integer.parseInt(text.substring(0, range)); v <= Integer.parseInt(end[0]); v += step) out.add(v);
        }
        return Collections.unmodifiableList(out);
    }
}
