// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** The text keys of the panel: each is the string resource lumen_signal_&lt;key&gt; (SignalTextsTest). */
public final class SignalText {
    private SignalText() {}

    public static final String TITLE = "title", PORT_HDMI = "port_hdmi", PORT_APPS = "port_apps", NO_SIGNAL = "no_signal",
            SEC_INPUT = "sec_input", SEC_PROJECTOR = "sec_projector", SEC_SOUND = "sec_sound",
            R_INPUT = "r_input", PROGRESSIVE = "progressive", INTERLACED = "interlaced", HZ = "hz",
            R_LINK = "r_link", LINK_HDMI = "link_hdmi", LINK_DVI = "link_dvi",
            R_HDR = "r_hdr", HDR_SDR = "hdr_sdr", HDR_HDR10 = "hdr_hdr10", HDR_DOLBY = "hdr_dolby", HDR_HLG = "hdr_hlg",
            HDR_HDR10_PLUS = "hdr_hdr10_plus", HDR_VIVID = "hdr_vivid", HDR_OTHER = "hdr_other",
            R_IMAX = "r_imax", R_FILMMAKER = "r_filmmaker", R_ASPECT = "r_aspect", ASPECT_SETTING = "aspect_setting",
            ASPECT_AUTO = "aspect_auto", ASPECT_ORIGINAL = "aspect_original",
            R_RANGE = "r_range", RANGE_AUTO = "range_auto", RANGE_FULL = "range_full", RANGE_LIMITED = "range_limited",
            R_EDID = "r_edid", EDID_14 = "edid_14", EDID_20 = "edid_20", EDID_21 = "edid_21", EDID_AUTO = "edid_auto",
            R_PORT = "r_port", PORT_ADDRESS = "port_address", PORT_CEC = "port_cec", PORT_ARC = "port_arc", PORT_PLAIN = "port_plain",
            R_ALLM = "r_allm", R_VRR = "r_vrr", R_FREESYNC = "r_freesync", YES = "yes", NO = "no",
            R_SOURCE = "r_source", SOURCE_APPS = "source_apps", R_SCREEN = "r_screen",
            R_VIDEO = "r_video", FPS = "fps", R_PANEL = "r_panel", UNKNOWN = "unknown",
            R_CHIP = "r_chip", R_CADENCE = "r_cadence", CADENCE_SMOOTH = "cadence_smooth", CADENCE_JUDDER = "cadence_judder",
            VERDICT_SMOOTH = "verdict_smooth", VERDICT_JUDDER = "verdict_judder", R_GAME_MODE = "r_game_mode",
            R_HGIG = "r_hgig", R_TONE_MAP = "r_tone_map", R_DV_MODE = "r_dv_mode", DV_BRIGHT = "dv_bright",
            DV_DARK = "dv_dark", R_TEMP_LIGHT = "r_temp_light", R_TEMP_SYSTEM = "r_temp_system", DEGREES = "degrees",
            ON = "on", OFF = "off", R_OUT = "r_out", OUT_SPEAKER = "out_speaker", OUT_ARC = "out_arc",
            OUT_EARC = "out_earc", OUT_BT = "out_bt", OUT_USB = "out_usb", OUT_WIRED = "out_wired",
            OUT_HDMI = "out_hdmi", OUT_OTHER = "out_other", R_SOUND_FORMAT = "r_sound_format", FMT_AUTO = "fmt_auto",
            FMT_PCM = "fmt_pcm", FMT_PASS = "fmt_pass", FMT_MANUAL = "fmt_manual", SOUND_LINE = "sound_line",
            POPUP_ROW = "popup_row", HINT_HOLD = "hint_hold", HINT_FOLD = "hint_fold", HINT_HIDE = "hint_hide",
            HINT_CLOSE = "hint_close", HINT_MORE = "hint_more", HINT_GONE = "hint_gone",
            R_COLOR_FORMAT = "r_color_format", R_COLORIMETRY = "r_colorimetry", COLOR_DEFAULT = "color_default",
            COLOR_PROJECTOR = "color_projector", COLOR_AUTO = "color_auto", COLOR_SOURCE = "color_source",
            R_DEPTH = "r_depth", DEPTH_BITS = "depth_bits", RANGE_AUTO_FULL = "range_auto_full",
            RANGE_AUTO_LIMITED = "range_auto_limited",
            R_DEVICE = "r_device", KIND_STB = "kind_stb", KIND_DVD = "kind_dvd", KIND_GAME = "kind_game",
            KIND_PC = "kind_pc", KIND_BLURAY = "kind_bluray", KIND_PLAYER = "kind_player", LINK_FRL = "link_frl",
            LINK_TMDS = "link_tmds", LINK_TMDS20 = "link_tmds20", R_MASTERING = "r_mastering", NITS = "nits",
            MASTER_MIN = "master_min", R_LIGHT = "r_light", LIGHT_BOTH = "light_both", LIGHT_CLL = "light_cll",
            LIGHT_FALL = "light_fall";

    /** The decimal separator that a language writes between the digits 0 to 9, which every value here has (Arabic has a second one for its own digits). */
    public static char decimal(Locale l) {
        return new DecimalFormatSymbols(new Locale.Builder().setLocale(l).setUnicodeLocaleKeyword("nu", "latn").build()).getDecimalSeparator();
    }

    /** The texts of the current language. */
    public interface Words {
        /** The text of {@code key}, its %1$s.. filled with {@code args}. */
        String get(String key, Object... args);

        /** The decimal separator of the current language ('.' English, ',' Russian). */
        char decimal();

        /** The menu's own name of a menu row ("picture.mode": Picture mode), null when the app gives none. */
        default String menuTitle(String feature) { return null; }

        /** The menu's own name of one option of that row ("picture.mode", "standard": Standard), null = none. */
        default String menuOption(String feature, String token) { return null; }
    }

}
