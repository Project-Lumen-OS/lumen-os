// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;

/**
 * The X50 family's stock colour and screen pages over {@link ColorHal} (plain Java, host-tested by X50ColorPagesTest): each write
 * as stock PictureViewModel sends it, then the stock read for the row, and the stock rules that hide, grey or refuse a
 * row for a content or a picture mode. The menu tokens of each row (devices/&lt;c&gt;/menu.json) map to the stock values
 * here and nowhere else.
 */
final class ColorSequences {
    private ColorSequences() {}

    /** Every slider of these pages: 0..100 (type 54 progress rows, type 7 rows with min 0 max 100). */
    static final int MIN = 0, MAX = 100;

    /** The 2-point rows in the order of their setters 17 / 19 / 21 (gains) and 23 / 25 / 27 (offsets). */
    static final FeatureId[] WB2_ROWS = {FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN,
            FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET,
            FeatureId.PICTURE_WB2_BLUE_OFFSET};
    /** The 11-point rows, index = the colour of stOneOfMultiPointWB after per_gain (red, green, blue). */
    static final FeatureId[] WB11_ROWS = {FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN, FeatureId.PICTURE_WB11_BLUE};
    /** The grey levels in percent (image_segmentation map); the page opens at the first one. */
    static final int[] WB_LEVELS = {5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100};

    /** picture.cc.color tokens, index = the byte of each HSY array (ColorCorrection RED .. SKIN). */
    static final String[] CC_COLORS = {"red", "green", "blue", "cyan", "magenta", "yellow", "skin"};
    /** The colour correction rows, index = the HSY model type (E_XGIMI_HSY_MODEL hue 0, saturation 1, lightness 2). */
    static final FeatureId[] CC_ROWS = {FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION, FeatureId.PICTURE_CC_LIGHTNESS};

    /** ResetPictureToDefault(0, 0, class) of the three pages: 2-point 0x70000, 11-point 0x60000, colour correction 0xD0000. */
    static final int RESET_WB2 = 0x70000, RESET_WB11 = 0x60000, RESET_CC = 0xD0000;

    /** getHdrType of Dolby Vision content (PictureUtils). */
    static final int HDR_DOLBY = 2;
    /** HDR screen sizes in inches (picture_hdr_curtain_size), and the only ones in IMAX Enhanced (imax_supported_screen_sizes). */
    static final int[] HDR_SIZES = {80, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200, 250, 300};
    static final int[] IMAX_SIZES = {80, 120, 150};
    /** Dolby Vision screen sizes (picture_dolby_curtain_size map). */
    static final int[] DV_SIZES = {80, 88, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200, 250, 300};
    /** Screen gain x10, 0.5 .. 2.0 (picture_hdr_curtain_gain, picture_dolby_curtain_gain); stock's fallbacks 10 and 100. */
    static final int GAIN_MIN = 5, GAIN_MAX = 20, GAIN_DEFAULT = 10, DV_SIZE_DEFAULT = 100;

    /** getExtDecInfo answers 1 while the auto mode switch is on. */
    static final int AUTO_ON = 1;
    /** picture.style_filter tokens: the original cube, or a filter set on stock. */
    static final String LUT_ORIGINAL = "original", LUT_FILTER = "custom";

    static boolean inRange(int v) { return v >= MIN && v <= MAX; }

    /** The value for a slider, null outside 0..100 (the row then shows none). */
    static Integer slider(int v) { return inRange(v) ? v : null; }

    static boolean contains(int[] list, int v) {
        for (int x : list) if (x == v) return true;
        return false;
    }

    static boolean gain(int v) { return v >= GAIN_MIN && v <= GAIN_MAX; }

    // ------------------------------------------------------------------ 2-point white balance

    /** Stock MtkVideo.setWb*Gain / setColorTemp*Offset: the setter of the item, then its getter. */
    static int wb2Set(ColorHal h, int item, int value) throws Exception {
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
    static int wbPointSet(ColorHal h, int level, int color, int value) throws Exception {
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
    static int hsySet(ColorHal h, int type, int color, int value) throws Exception {
        if (type < 0 || type >= CC_ROWS.length || color < 0 || color >= CC_COLORS.length || !inRange(value)) {
            throw new IllegalArgumentException("colour correction " + type + " " + color + " " + value);
        }
        byte[] now = h.hsy(type);
        if (now == null || now.length != CC_COLORS.length) return -1;
        for (byte b : now) if (!inRange(b)) return -1;
        byte[] next = now.clone();
        next[color] = (byte) value;
        h.hsySet(type, next);
        byte[] back = h.hsy(type);
        return back == null || back.length != CC_COLORS.length ? -1 : back[color];
    }

    // ------------------------------------------------------------------ HDR screen (picture_hdr_enhancement)

    /**
     * Stock PictureFactory: the HDR enhancement page shows while HDR content plays and it is not Dolby Vision (HLG
     * too: feature capacity_hdr_screen has bit 8 on every family model).
     */
    static boolean hdrPageShown(int hdrType) {
        return hdrType > ProPictureSequences.HDR_SDR && hdrType != HDR_DOLBY;
    }

    /** The sizes offered: in IMAX Enhanced only its own three. */
    static int[] hdrSizes(int pictureMode) {
        return pictureMode == ProPictureSequences.MODE_IMAX ? IMAX_SIZES : HDR_SIZES;
    }

    /** Stock mutex picture_hdr_curtain_gain + isIMAXImageMode: no gain in IMAX Enhanced. */
    static boolean hdrGainAllowed(int pictureMode) {
        return pictureMode != ProPictureSequences.MODE_IMAX;
    }

    /** Stock size step: 186 for the gain, 185 with that gain and the new size, then 186. -1 when nothing was sent. */
    static int screenSizeSet(ColorHal h, int size) throws Exception {
        if (!contains(HDR_SIZES, size)) throw new IllegalArgumentException("screen size " + size);
        int[] now = h.screen();
        if (now == null || !gain(now[0])) return -1;
        h.screenSet(now[0], size);
        int[] back = h.screen();
        return back == null ? -1 : back[1];
    }

    /** Stock gain step: 186 for the size, 185 with the new gain and that size, then 186. -1 when nothing was sent. */
    static int screenGainSet(ColorHal h, int gain) throws Exception {
        if (!gain(gain)) throw new IllegalArgumentException("screen gain " + gain);
        int[] now = h.screen();
        if (now == null || !contains(HDR_SIZES, now[1])) return -1;
        h.screenSet(gain, now[1]);
        int[] back = h.screen();
        return back == null ? -1 : back[0];
    }

    /**
     * After a picture reset with the HDR screen page on screen: 186, then 185 with the gain and size it read (the
     * vendor's reset re-applies the screen metadata per HDR type and leaves HDR10 with none; TITAN Noir Max beta25 log
     * "Cleared HDR panel nits for type 1", while 186 still reads the user's values). False when nothing was sent.
     */
    static boolean screenAgain(ColorHal h) throws Exception {
        int[] now = h.screen();
        if (now == null || !gain(now[0]) || !contains(HDR_SIZES, now[1])) return false;
        h.screenSet(now[0], now[1]);
        return true;
    }

    // ------------------------------------------------------------------ a colour page reset in game mode

    /**
     * After a colour page reset in game mode: the vendor stored the page's defaults but refused its own picture reload
     * ("Independent Game mode should NOT use this API", TITAN Noir Max beta25 log), so each value of the page goes out
     * again through its own setter with what its getter reads (those setters work in game mode): the 2-point gains and
     * offsets (15 / 16 each), the 11 grey levels (166 then 165), the three HSY arrays (118 then 117). A value out of
     * range is not sent. Returns the number of setters sent.
     */
    static int reapply(ColorHal h, int paramClass) throws Exception {
        int n = 0;
        if (paramClass == RESET_WB2) {
            for (int i = 0; i < WB2_ROWS.length; i++) {
                int v = h.wb2(i);
                if (!inRange(v)) continue;
                h.wb2Set(i, v);
                n++;
            }
        } else if (paramClass == RESET_WB11) {
            for (int level : WB_LEVELS) {
                int[] p = h.wbPoint(level);
                if (p == null || p.length < 3 || !inRange(p[0]) || !inRange(p[1]) || !inRange(p[2])) continue;
                h.wbPointSet(level, p[0], p[1], p[2]);
                n++;
            }
        } else if (paramClass == RESET_CC) {
            for (int type = 0; type < CC_ROWS.length; type++) {
                byte[] b = h.hsy(type);
                if (b == null || b.length != CC_COLORS.length) continue;
                boolean ok = true;
                for (byte x : b) ok &= inRange(x);
                if (!ok) continue;
                h.hsySet(type, b);
                n++;
            }
        } else {
            throw new IllegalArgumentException("colour reset " + paramClass);
        }
        return n;
    }

    // ------------------------------------------------------------------ Dolby Vision screen (picture_dolby_curtain)

    /**
     * The Dolby Vision picture modes of the stock picture mode list (support DOLBY, nodes image_mode_picture_dolby_bright
     * other 0 and image_mode_picture_dolby_soft other 1, \"Dolby Vision Bright\" / \"Dolby Vision Dark\"); the tree of this
     * family has no Dolby custom node (other 2).
     */
    static final int DV_MODE_BRIGHT = 0, DV_MODE_DARK = 1;

    static boolean dvMode(int mode) {
        return mode == DV_MODE_BRIGHT || mode == DV_MODE_DARK;
    }

    /** The picture.mode tokens of the Dolby Vision picture modes, at their stock other value (DV_MODE_BRIGHT, DV_MODE_DARK). */
    static final String[] DV_PICTURE_MODES = {"dv_bright", "dv_dark"};

    /** The picture.mode token of a 75 read, null for a value outside the stock list. */
    static String dvPictureToken(int mode) {
        return dvMode(mode) ? DV_PICTURE_MODES[mode] : null;
    }

    /** The stock other value of a picture.mode token, -1 when it is no Dolby Vision mode. */
    static int dvPictureMode(String token) {
        for (int i = 0; i < DV_PICTURE_MODES.length; i++) if (DV_PICTURE_MODES[i].equals(token)) return i;
        return -1;
    }

    /** Stock PictureViewModel: setDolbyVisionPicMode(other), then the 75 read back is what shows. */
    static int dvModeSet(ColorHal c, int mode) throws Exception {
        if (!dvMode(mode)) throw new IllegalArgumentException("Dolby Vision picture mode " + mode);
        c.dvModeSet(mode);
        return c.dvMode();
    }

    /** Stock PictureFactory setEnabled(isDolbyVideo): the page works only while Dolby Vision plays. */
    static boolean dvShown(int hdrType) {
        return hdrType == HDR_DOLBY;
    }

    /**
     * Stock picture_dolby_curtain_size: setDolbyVisionTmax(the gain shown or 10, size), then 76. (The (12, size) calls
     * of the picture_dolby_88_size / _100_size nodes are in no tree of this family.)
     */
    static int dvSizeSet(ColorHal h, int size) throws Exception {
        if (!contains(DV_SIZES, size)) throw new IllegalArgumentException("Dolby Vision size " + size);
        int g = h.dvGain();
        h.dvSet(gain(g) ? g : GAIN_DEFAULT, size);
        afterDv();
        return h.dvSize();
    }

    /** Stock picture_dolby_curtain_gain: setDolbyVisionTmax(gain, the size shown or 100), then 77. */
    static int dvGainSet(ColorHal h, int gain) throws Exception {
        if (!gain(gain)) throw new IllegalArgumentException("Dolby Vision gain " + gain);
        int s = h.dvSize();
        h.dvSet(gain, contains(DV_SIZES, s) ? s : DV_SIZE_DEFAULT);
        afterDv();
        return h.dvGain();
    }

    /**
     * Lumen Core's dv_black (org.lumen.projector.dv.DvBlackFamily): told after every DV screen size or gain the menu
     * sends, so the RAM layer over the vendor's DV user files takes the new size (null: no dv_black on this unit).
     */
    static volatile Runnable afterDvSet;

    private static void afterDv() {
        Runnable r = afterDvSet;
        if (r != null) r.run();
    }

    /**
     * dv_black's vendor rebuild: the stock DV screen size call (TV 73) with the current gain (77) and size (76), as the
     * stock DV screen page sends it: the vendor writes its table into the user files and regenerates its DM target.
     * The caller hands the HAL (the app's vendor transport), so this file stays free of the transport class.
     */
    static boolean dvRebuild(ColorHal h) throws Exception {
        int gain = h.dvGain(), size = h.dvSize();
        return h.dvSet(gain(gain) ? gain : GAIN_DEFAULT, contains(DV_SIZES, size) ? size : DV_SIZE_DEFAULT);
    }

    // ------------------------------------------------------------------ auto mode switch, style filter

    /**
     * The picture modes the stock auto mode switch belongs to: the tree node image_set_mode_auto_switch has the support
     * list IMAX, HdrVivid, Filmmaker (every X50 family tree), so stock shows the row only while one of these modes is
     * the current one (IMAX Enhanced 2, HDR Vivid 26, Filmmaker 27).
     */
    static final int[] AUTO_SWITCH_MODES = {ProPictureSequences.MODE_IMAX, 26, 27};

    /**
     * The auto mode switch row is shown in an auto switch mode, as on stock, and also while the vendor reads it on in
     * any other mode (an older Lumen build offered the row in every mode), so it can be turned off there. Never while
     * Dolby Vision plays (the node's support list has no DOLBY).
     */
    static boolean autoSwitchShown(int pictureMode, boolean on, int hdrType) {
        return !dvShown(hdrType) && (on || contains(AUTO_SWITCH_MODES, pictureMode));
    }

    /** Stock image_set_mode_auto_switch: toggleAutoMode(0, on), then getExtDecInfo == 1. */
    static boolean autoSwitchSet(ColorHal h, boolean on) throws Exception {
        h.autoSwitchSet(on);
        return h.autoSwitch() == AUTO_ON;
    }

    /** The stock Original style filter (lens id -1): the model's own cube in its vendor config. */
    static String lutOriginal(String model) {
        return "/mnt/vendor/xgimiconfig/" + model + "/HDR/3dlut0.cube";
    }

    /** The style filter token of a cube path: a filter set on stock, else (original, empty, nothing read) the original. */
    static String lutToken(String path, String model) {
        return path == null || path.isEmpty() || path.equals(lutOriginal(model)) ? LUT_ORIGINAL : LUT_FILTER;
    }

    /** Stock: IMAX Enhanced does not take a style filter. */
    static boolean filterAllowed(int pictureMode) {
        return pictureMode != ProPictureSequences.MODE_IMAX;
    }

    /** Back to the original cube: 154 with the model's original path, then the read. */
    static String lutOriginalSet(ColorHal h, String model) throws Exception {
        h.lutOriginalSet();
        return lutToken(h.lut(), model);
    }
}
