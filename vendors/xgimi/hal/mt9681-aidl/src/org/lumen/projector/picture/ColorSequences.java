// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.AutoSwitch;
import org.lumen.aipq.DolbyScreen;
import org.lumen.aipq.HdrScreen;
import org.lumen.aipq.StyleFilter;
import org.lumen.control.Words;
import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.ColorGmpf;

/**
 * The family's stock colour and screen pages over {@link ColorGmpf} (plain Java, host-tested by ColorPagesTest): each write
 * as stock PictureViewModel sends it, then the stock read for the row, and the stock rules that hide, grey or refuse a
 * row for a content or a picture mode. The menu tokens of each row (devices/&lt;c&gt;/menu.json) map to the stock values
 * here and nowhere else.
 */
public final class ColorSequences {
    private ColorSequences() {}

    /** Every slider of these pages: 0..100 (type 54 progress rows, type 7 rows with min 0 max 100). */
    static final int MIN = 0, MAX = 100;

    /** The 2-point rows in the order of their setters 17 / 19 / 21 (gains) and 23 / 25 / 27 (offsets). */
    public static final FeatureId[] WB2_ROWS = {FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN,
            FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET,
            FeatureId.PICTURE_WB2_BLUE_OFFSET};
    /** The 11-point rows, index = the colour of stOneOfMultiPointWB after per_gain (red, green, blue). */
    public static final FeatureId[] WB11_ROWS = {FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN, FeatureId.PICTURE_WB11_BLUE};
    /** The grey levels in percent (image_segmentation map); the page opens at the first one. */
    public static final int[] WB_LEVELS = {5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100};

    /** The colours by the byte of each HSY array (ColorCorrection RED .. SKIN). */
    public static final Words CC_COLORS = Words.counted("red", "green", "blue", "cyan", "magenta", "yellow", "skin");
    private static final int COLORS = 7;
    /** The colour correction rows, index = the HSY model type (E_XGIMI_HSY_MODEL hue 0, saturation 1, lightness 2). */
    public static final FeatureId[] CC_ROWS = {FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION, FeatureId.PICTURE_CC_LIGHTNESS};

    /** ResetPictureToDefault(0, 0, class) of the three pages: 2-point 0x70000, 11-point 0x60000, colour correction 0xD0000. */
    public static final int RESET_WB2 = 0x70000, RESET_WB11 = 0x60000, RESET_CC = 0xD0000;

    public static boolean inRange(int v) { return v >= MIN && v <= MAX; }

    /** The value for a slider, null outside 0..100 (the row then shows none). */
    public static Integer slider(int v) { return inRange(v) ? v : null; }

    public static boolean contains(int[] list, int v) {
        for (int x : list) if (x == v) return true;
        return false;
    }

    // ------------------------------------------------------------------ 2-point white balance

    /** Stock MtkVideo.setWb*Gain / setColorTemp*Offset: the setter of the item, then its getter. */
    public static int wb2Set(ColorGmpf h, int item, int value) throws Exception {
        if (item < 0 || item >= WB2_ROWS.length || !inRange(value)) throw new IllegalArgumentException("white balance " + item + " " + value);
        h.wb2Set(item, value);
        return h.wb2(item);
    }

    // ------------------------------------------------------------------ 11-point white balance

    /**
     * Stock postArrowAbout on a colour of the 11-point page: 166 for the level (the other two colours), 165 with the
     * level as per_gain and one colour changed, then 166 again. -1 when the level reads nothing or a value out of
     * range (nothing sent).
     */
    public static int wbPointSet(ColorGmpf h, int level, int color, int value) throws Exception {
        if (!contains(WB_LEVELS, level) || color < 0 || color >= WB11_ROWS.length || !inRange(value)) {
            throw new IllegalArgumentException("11-point " + level + " " + color + " " + value);
        }
        int[] now = h.wbPoint(level);
        if (now == null || !inRange(now[0]) || !inRange(now[1]) || !inRange(now[2])) return -1;
        int[] next = now.clone();
        next[color] = value;
        h.wbPointSet(level, next[0], next[1], next[2]);
        int[] back = h.wbPoint(level);
        return back == null ? -1 : back[color];
    }

    // ------------------------------------------------------------------ colour correction

    /**
     * Stock colour correction step: the whole 7-byte array of that type with one byte changed (117), after reading it
     * (118), then 118 again. -1 when the array reads nothing or a value out of range (nothing sent).
     */
    public static int hsySet(ColorGmpf h, int type, int color, int value) throws Exception {
        if (type < 0 || type >= CC_ROWS.length || color < 0 || color >= COLORS || !inRange(value)) {
            throw new IllegalArgumentException("colour correction " + type + " " + color + " " + value);
        }
        byte[] now = h.hsy(type);
        if (now == null || now.length != COLORS) return -1;
        for (byte b : now) if (!inRange(b)) return -1;
        byte[] next = now.clone();
        next[color] = (byte) value;
        h.hsySet(type, next);
        byte[] back = h.hsy(type);
        return back == null || back.length != COLORS ? -1 : back[color];
    }

    // ------------------------------------------------------------------ HDR screen (picture_hdr_enhancement)

    /** The page and its two values; in IMAX Enhanced the stock of this line offers three sizes (imax_supported_screen_sizes). */
    public static final HdrScreen SCREEN = new HdrScreen(80, 120, 150);

    /** HLG too: capacity_hdr_screen has bit 8 on every model of this line. */
    public static boolean hdrPageShown(int hdrType) { return HdrScreen.shown(hdrType, true); }

    // ------------------------------------------------------------------ Dolby Vision screen (picture_dolby_curtain)

    /** Another size of the Dolby Vision screen, and Lumen Core hears of it. */
    public static int dvSizeSet(ColorGmpf h, int size) throws Exception {
        try {
            return DolbyScreen.size(h, size);
        } finally {
            afterDv();
        }
    }

    /** Another gain of it. */
    public static int dvGainSet(ColorGmpf h, int gain) throws Exception {
        try {
            return DolbyScreen.gain(h, gain);
        } finally {
            afterDv();
        }
    }

    /**
     * Lumen Core's dv_black (org.lumen.projector.modules.DvBlackFamily): told after every DV screen size or gain the menu
     * sends, so the RAM layer over the vendor's DV user files takes the new size (null: no dv_black on this unit).
     */
    public static volatile Runnable afterDvSet;

    private static void afterDv() {
        Runnable r = afterDvSet;
        if (r != null) r.run();
    }

    // ------------------------------------------------------------------ auto mode switch, style filter

    /** Stock image_set_mode_auto_switch: toggleAutoMode(0, on), then what the vendor has. */
    public static boolean autoSwitchSet(ColorGmpf h, boolean on) throws Exception {
        h.autoSwitchSet(on);
        return h.autoSwitch() == AutoSwitch.ON;
    }

    /** Back to the original cube: 154 with the model's original path, then the read. */
    public static String lutOriginalSet(ColorGmpf h, String model) throws Exception {
        h.lutOriginalSet();
        return StyleFilter.token(h.lut(), model);
    }
}
