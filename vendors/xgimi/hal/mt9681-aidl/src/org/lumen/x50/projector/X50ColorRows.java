// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;

import java.util.ArrayList;
import java.util.List;

import static org.lumen.menu.utils.MenuValues.indexOf;
import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.x50.projector.X50MenuTokens.*;

/**
 * The X50 family's stock colour and screen pages (ModelMenu rows, rs30-parity-picture2): the 2-point and 11-point white
 * balance, the colour correction, the HDR enhancement page's screen size and gain, the Dolby Vision screen, the auto
 * mode switch and the style filter's way back to the original cube. The grey level and the colour the sliders edit are
 * this adapter's own state, as in stock's page (the level starts at 5 %, the colour at red; a reset brings both back).
 */
final class X50ColorRows extends X50Rows {
    private int level = ColorSequences.WB_LEVELS[0];
    private int color;

    X50ColorRows(X50RowsEnv env) { super(env); }

    /** Is {@code f} one of this model's rows, with a client to send it? */
    boolean has(FeatureId f) { return features.contains(f) && env.menu.has(f) && env.color != null; }

    /** The rows in the stock order of the picture page. */
    void readRows(MenuState.Builder b) {
        ColorHal c = env.color;
        if (has(FeatureId.PICTURE_DV_SCREEN)) {
            read(b, x -> { if (!ColorSequences.dvShown(c.hdrType())) x.disable(FeatureId.PICTURE_DV_SCREEN); });
            if (has(FeatureId.PICTURE_DV_SCREEN_SIZE)) read(b, x -> x.put(FeatureId.PICTURE_DV_SCREEN_SIZE, token(ColorSequences.DV_SIZES, c.dvSize())));
            if (has(FeatureId.PICTURE_DV_SCREEN_GAIN)) read(b, x -> x.put(FeatureId.PICTURE_DV_SCREEN_GAIN, gainToken(c.dvGain())));
        }
        if (has(FeatureId.PICTURE_AUTO_SWITCH)) {
            read(b, x -> {
                boolean on = c.autoSwitch() == ColorSequences.AUTO_ON;
                x.on(FeatureId.PICTURE_AUTO_SWITCH, on);
                x.hideIf(FeatureId.PICTURE_AUTO_SWITCH, !ColorSequences.autoSwitchShown(hal.pictureMode(), on, c.hdrType()));
            });
        }
        for (int i = 0; i < ColorSequences.WB2_ROWS.length; i++) {
            int item = i;
            if (has(ColorSequences.WB2_ROWS[i])) read(b, x -> x.number(ColorSequences.WB2_ROWS[item], ColorSequences.slider(c.wb2(item))));
        }
        if (has(FeatureId.PICTURE_WB11_LEVEL)) {
            b.put(FeatureId.PICTURE_WB11_LEVEL, String.valueOf(level));
            read(b, x -> {
                int[] v = c.wbPoint(level);
                for (int i = 0; v != null && i < ColorSequences.WB11_ROWS.length; i++) {
                    if (has(ColorSequences.WB11_ROWS[i])) x.number(ColorSequences.WB11_ROWS[i], ColorSequences.slider(v[i]));
                }
            });
        }
        if (has(FeatureId.PICTURE_CC_COLOR)) {
            b.put(FeatureId.PICTURE_CC_COLOR, ColorSequences.CC_COLORS[color]);
            for (int t = 0; t < ColorSequences.CC_ROWS.length; t++) {
                int type = t;
                if (!has(ColorSequences.CC_ROWS[t])) continue;
                read(b, x -> {
                    byte[] v = c.hsy(type);
                    if (v != null) x.number(ColorSequences.CC_ROWS[type], ColorSequences.slider(v[color]));
                });
            }
        }
        if (has(FeatureId.PICTURE_HDR)) {
            read(b, x -> {
                x.hideIf(FeatureId.PICTURE_HDR, !ColorSequences.hdrPageShown(c.hdrType()));
                int mode = hal.pictureMode();
                if (has(FeatureId.PICTURE_HDR_SCREEN_SIZE)) x.options(FeatureId.PICTURE_HDR_SCREEN_SIZE, tokens(ColorSequences.hdrSizes(mode)));
                int[] s = c.screen();
                if (s == null) return;
                if (has(FeatureId.PICTURE_HDR_SCREEN_SIZE)) x.put(FeatureId.PICTURE_HDR_SCREEN_SIZE, token(ColorSequences.HDR_SIZES, s[1]));
                if (has(FeatureId.PICTURE_HDR_SCREEN_GAIN)) {
                    x.put(FeatureId.PICTURE_HDR_SCREEN_GAIN, ColorSequences.hdrGainAllowed(mode) ? gainToken(s[0])
                            : String.valueOf(ColorSequences.GAIN_DEFAULT));
                }
            });
        }
        if (has(FeatureId.PICTURE_STYLE_FILTER)) {
            read(b, x -> {
                String t = ColorSequences.lutToken(c.lut(), env.bootModel);
                x.put(FeatureId.PICTURE_STYLE_FILTER, t);
                x.hideIf(FeatureId.PICTURE_STYLE_FILTER, ColorSequences.LUT_ORIGINAL.equals(t));
            });
        }
    }

    @Override Result set(FeatureId feature, String value) throws Exception {
        switch (feature) {
            case PICTURE_WB2_RED_GAIN: case PICTURE_WB2_GREEN_GAIN: case PICTURE_WB2_BLUE_GAIN:
            case PICTURE_WB2_RED_OFFSET: case PICTURE_WB2_GREEN_OFFSET: case PICTURE_WB2_BLUE_OFFSET:
            case PICTURE_WB11_LEVEL: case PICTURE_WB11_RED: case PICTURE_WB11_GREEN: case PICTURE_WB11_BLUE:
            case PICTURE_CC_COLOR: case PICTURE_CC_HUE: case PICTURE_CC_SATURATION: case PICTURE_CC_LIGHTNESS:
            case PICTURE_HDR_SCREEN_SIZE: case PICTURE_HDR_SCREEN_GAIN: case PICTURE_DV_SCREEN_SIZE:
            case PICTURE_DV_SCREEN_GAIN:
            case PICTURE_AUTO_SWITCH: case PICTURE_STYLE_FILTER:
                return has(feature) ? write(feature, value) : Result.refused(R_UNAVAILABLE, readNow());
            default:
                return null;
        }
    }

    private Result write(FeatureId feature, String value) throws Exception {
        ColorHal c = env.color;
        int wb2 = rowOf(ColorSequences.WB2_ROWS, feature);
        if (wb2 >= 0) {
            int v = number(value);
            return check(ColorSequences.wb2Set(c, wb2, v) == v);
        }
        int wb11 = rowOf(ColorSequences.WB11_ROWS, feature);
        if (wb11 >= 0) {
            int v = number(value);
            return check(ColorSequences.wbPointSet(c, level, wb11, v) == v);
        }
        int cc = rowOf(ColorSequences.CC_ROWS, feature);
        if (cc >= 0) {
            int v = number(value);
            return check(ColorSequences.hsySet(c, cc, color, v) == v);
        }
        switch (feature) {
            case PICTURE_WB11_LEVEL: {
                int l = Integer.parseInt(value.trim());
                if (!ColorSequences.contains(ColorSequences.WB_LEVELS, l)) throw new IllegalArgumentException("grey level " + value);
                level = l;
                return check(true);
            }
            case PICTURE_CC_COLOR: {
                int i = indexOf(ColorSequences.CC_COLORS, value);
                if (i < 0) throw new IllegalArgumentException("colour " + value);
                color = i;
                return check(true);
            }
            case PICTURE_HDR_SCREEN_SIZE: {
                int size = Integer.parseInt(value.trim());
                if (!ColorSequences.contains(ColorSequences.HDR_SIZES, size)) throw new IllegalArgumentException("screen size " + value);
                if (!ColorSequences.hdrPageShown(c.hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                if (!ColorSequences.contains(ColorSequences.hdrSizes(hal.pictureMode()), size)) return Result.refused(R_UNAVAILABLE, readNow());
                return check(ColorSequences.screenSizeSet(c, size) == size);
            }
            case PICTURE_HDR_SCREEN_GAIN: {
                int gain = Integer.parseInt(value.trim());
                if (!ColorSequences.gain(gain)) throw new IllegalArgumentException("screen gain " + value);
                if (!ColorSequences.hdrPageShown(c.hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                if (!ColorSequences.hdrGainAllowed(hal.pictureMode())) return Result.refused(R_IMAX_GAIN, readNow());
                return check(ColorSequences.screenGainSet(c, gain) == gain);
            }
            case PICTURE_DV_SCREEN_SIZE: {
                int size = Integer.parseInt(value.trim());
                if (!ColorSequences.contains(ColorSequences.DV_SIZES, size)) throw new IllegalArgumentException("Dolby Vision size " + value);
                if (!ColorSequences.dvShown(c.hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                return check(ColorSequences.dvSizeSet(c, size) == size);
            }
            case PICTURE_DV_SCREEN_GAIN: {
                int gain = Integer.parseInt(value.trim());
                if (!ColorSequences.gain(gain)) throw new IllegalArgumentException("Dolby Vision gain " + value);
                if (!ColorSequences.dvShown(c.hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                return check(ColorSequences.dvGainSet(c, gain) == gain);
            }
            case PICTURE_AUTO_SWITCH: {
                boolean want = onOff(value);
                if (want && !ColorSequences.autoSwitchShown(hal.pictureMode(), false, c.hdrType())) return Result.refused(R_UNAVAILABLE, readNow());
                return check(ColorSequences.autoSwitchSet(c, want) == want);
            }
            default: {                                                    // PICTURE_STYLE_FILTER
                if (!ColorSequences.LUT_ORIGINAL.equals(value)) {
                    if (ColorSequences.LUT_FILTER.equals(value)) return Result.refused(R_UNAVAILABLE, readNow());
                    throw new IllegalArgumentException("style filter " + value);
                }
                if (!ColorSequences.filterAllowed(hal.pictureMode())) return Result.refused(R_IMAX_FILTER, readNow());
                return check(ColorSequences.LUT_ORIGINAL.equals(ColorSequences.lutOriginalSet(c, env.bootModel)));
            }
        }
    }

    /**
     * The three resets (stock Reset to defaults, no question): 164 with the page's class, then the page as it opens.
     * The vendor's colour reset also resets the dynamic black (libxgimi resetDynamicBlackToDefault: switch off, level
     * low; TITAN Noir Max beta25 log), which is no row of these pages: the user's switch and level go back after it. In
     * game mode the page's values go out again through their setters (ColorSequences.reapply); with the HDR screen page
     * on screen its metadata goes out again (afterReset).
     */
    @Override Result run(FeatureId action) throws Exception {
        int param;
        if (FeatureId.PICTURE_WB2_RESET == action) param = ColorSequences.RESET_WB2;
        else if (FeatureId.PICTURE_WB11_RESET == action) param = ColorSequences.RESET_WB11;
        else if (FeatureId.PICTURE_CC_RESET == action) param = ColorSequences.RESET_CC;
        else return null;
        if (!has(action)) return Result.refused(R_UNAVAILABLE, readNow());
        int[] black = blackNow();
        boolean ok = env.color.colorReset(param);
        if (ok) {
            blackBack(black);
            afterReset(port -> ColorSequences.reapply(env.color, param));
        }
        if (FeatureId.PICTURE_WB11_RESET == action) level = ColorSequences.WB_LEVELS[0];
        if (FeatureId.PICTURE_CC_RESET == action) color = 0;
        return check(ok);
    }

    /** The dynamic black switch (172) and level (175) before a colour reset, null on a model without its row or unread. */
    private int[] blackNow() {
        boolean sw = features.contains(FeatureId.PICTURE_DB_SWITCH) || features.contains(FeatureId.PICTURE_DYNAMIC_BLACK);
        if (!sw) return null;
        try {
            int on = hal.dynamicBlack();
            int lv = features.contains(FeatureId.PICTURE_DB_LEVEL) ? hal.dynamicBlackLevel() : Integer.MIN_VALUE;
            return new int[] {on, lv};
        } catch (Exception e) {
            return null;
        }
    }

    /** The user's dynamic black switch and level back where the colour reset changed them (the stock setters). */
    private void blackBack(int[] before) {
        if (before == null) return;
        try {
            boolean was = Sequences.dynamicBlackOn(before[0]);
            if (Sequences.dynamicBlackOn(hal.dynamicBlack()) != was) Sequences.dynamicBlackUserSet(hal, was);
            if (before[1] != Integer.MIN_VALUE && hal.dynamicBlackLevel() != before[1]) hal.dynamicBlackLevelSet(before[1]);
        } catch (Exception e) {
            // the dynamic black rows read what the vendor has
        }
    }

    private static int rowOf(FeatureId[] rows, FeatureId f) {
        for (int i = 0; i < rows.length; i++) if (rows[i] == f) return i;
        return -1;
    }

    private static int number(String value) {
        int v = Integer.parseInt(value.trim());
        if (!ColorSequences.inRange(v)) throw new IllegalArgumentException("value " + value);
        return v;
    }

    /** The option token of a read value that is one of {@code list}, else null (the row marks none). */
    private static String token(int[] list, int v) {
        return ColorSequences.contains(list, v) ? String.valueOf(v) : null;
    }

    private static String gainToken(int v) {
        return ColorSequences.gain(v) ? String.valueOf(v) : null;
    }

    private static List<String> tokens(int[] list) {
        List<String> out = new ArrayList<>();
        for (int v : list) out.add(String.valueOf(v));
        return out;
    }
}
