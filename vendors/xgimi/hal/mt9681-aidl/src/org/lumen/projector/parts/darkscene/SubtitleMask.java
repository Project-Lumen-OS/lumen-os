// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

import org.lumen.menu.FeatureId;

/**
 * The stock subtitle mask editor of the dynamic black page (XGIMI v1.3.38 newsettings picture/dynamicblack:
 * DynamicBlackSubtitleRegionDialog, SubtitleRegionAdjustComponent, DynamicBlackSubtitleRegionBridge), plain Java:
 * the rectangles in the vendor's 1920 x 1080 space, the two modes and what each arrow does, and the words of
 * DisplayManager 233. A rectangle is {x1, y1, x2, y2}, normalized (x1 &lt;= x2, y1 &lt;= y2).
 *
 * Stock: the top mask lives in the upper half, the bottom one in the lower half, 40 from the screen edges, at least
 * 80 wide and high, every arrow moves 10. Resize (the start mode) moves the inner edges: on the top mask LEFT / RIGHT
 * the left edge and UP / DOWN the bottom edge, on the bottom mask LEFT / RIGHT the right edge and UP / DOWN the top
 * edge. Move shifts the whole mask inside its half. OK switches the mode, each arrow saves (233) after 100 ms of
 * quiet, BACK closes. Nothing saved yet: the default masks below.
 */
final class SubtitleMask {
    static final int TOP = 0, BOTTOM = 1;
    static final int WIDTH = 1920, HEIGHT = 1080, HALF = 540, MARGIN = 40, MIN = 80, STEP = 10, POINTS = 2;
    /** the parcelable size of one PointCoordinate (int size, int S16X, int S16Y) */
    static final int POINT_BYTES = 12;
    static final int[] TOP_DEFAULT = {230, 86, 1690, 389}, BOTTOM_DEFAULT = {230, 691, 1690, 994};
    /** android.view.KeyEvent DPAD codes (stock dispatchKeyEvent 19..22) */
    static final int UP = 19, DOWN = 20, LEFT = 21, RIGHT = 22;
    /** android.view.KeyEvent BACK, DPAD_CENTER and ENTER */
    static final int BACK = 4, CENTER = 23, ENTER = 66;

    private SubtitleMask() {}

    /**
     * A remote key in the editor (stock DynamicBlackSubtitleRegionDialog.dispatchKeyEvent): BACK closes it from every
     * state at its UP, whether its DOWN came here or not (the card, resize, move, the mask not read yet). OK starts
     * from the card, then swaps resize and move. An arrow steps the mask once it is read and the card is gone. Any
     * other key goes on as stock passes it to the dialog's own handling. {@code down} the key's DOWN half,
     * {@code repeat} its repeat count.
     */
    static SubtitleMaskKey route(int code, boolean down, int repeat, boolean intro, boolean ready) {
        switch (code) {
            case BACK:
                return down ? SubtitleMaskKey.NONE : SubtitleMaskKey.EXIT;
            case CENTER:
            case ENTER:
                if (!down || repeat != 0 || !ready) return SubtitleMaskKey.NONE;
                return intro ? SubtitleMaskKey.START : SubtitleMaskKey.TOGGLE;
            case UP:
            case DOWN:
            case LEFT:
            case RIGHT:
                return down && ready && !intro ? SubtitleMaskKey.STEP : SubtitleMaskKey.NONE;
            default:
                return SubtitleMaskKey.PASS;
        }
    }

    static void region(int region) {
        if (region != TOP && region != BOTTOM) throw new IllegalArgumentException("region " + region);
    }

    /** The menu row of a region (the guard of its calls). */
    static FeatureId row(int region) {
        region(region);
        return region == TOP ? FeatureId.PICTURE_DB_SUBTITLE_TOP : FeatureId.PICTURE_DB_SUBTITLE_BOTTOM;
    }

    static int[] defaults(int region) {
        region(region);
        return (region == TOP ? TOP_DEFAULT : BOTTOM_DEFAULT).clone();
    }

    static int[] normalized(int[] r) {
        return new int[]{Math.min(r[0], r[2]), Math.min(r[1], r[3]), Math.max(r[0], r[2]), Math.max(r[1], r[3])};
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /** The half the region's mask stays in: {top, bottom} (stock constrainToScreenMargin). */
    private static int[] band(int region) {
        return region == TOP ? new int[]{MARGIN, HALF} : new int[]{HALF, HEIGHT - MARGIN};
    }

    /** Resize by one arrow (stock scaleRectangle). */
    static int[] scale(int region, int[] src, int key) {
        region(region);
        int x1 = src[0], y1 = src[1], x2 = src[2], y2 = src[3];
        if (region == TOP) {
            if (key == UP) y2 -= STEP;
            else if (key == DOWN) y2 += STEP;
            else if (key == LEFT) x1 -= STEP;
            else if (key == RIGHT) x1 += STEP;
            return new int[]{clamp(x1, MARGIN, x2 - MIN), y1, x2, clamp(y2, y1 + MIN, HALF)};
        }
        if (key == UP) y1 -= STEP;
        else if (key == DOWN) y1 += STEP;
        else if (key == LEFT) x2 -= STEP;
        else if (key == RIGHT) x2 += STEP;
        return new int[]{x1, clamp(y1, HALF, y2 - MIN), clamp(x2, x1 + MIN, WIDTH - MARGIN), y2};
    }

    /** Move by one arrow inside the region's half (stock moveRectangle). */
    static int[] move(int region, int[] src, int key) {
        region(region);
        int dx = key == LEFT ? -STEP : key == RIGHT ? STEP : 0;
        int dy = key == UP ? -STEP : key == DOWN ? STEP : 0;
        int[] b = band(region);
        dx = clamp(dx, MARGIN - src[0], WIDTH - MARGIN - src[2]);
        dy = clamp(dy, b[0] - src[1], b[1] - src[3]);
        return new int[]{src[0] + dx, src[1] + dy, src[2] + dx, src[3] + dy};
    }

    /** The mask kept on screen inside its half, its size unchanged (stock constrainToScreenMargin, each draw). */
    static int[] constrained(int region, int[] src) {
        region(region);
        int w = src[2] - src[0], h = src[3] - src[1];
        int[] b = band(region);
        int x = clamp(src[0], MARGIN, WIDTH - MARGIN - w), y = clamp(src[1], b[0], b[1] - h);
        return new int[]{x, y, x + w, y + h};
    }

    /**
     * The words DisplayManager 233 sends after the interface token: the region, then the typed array of two
     * PointCoordinate (length 2, per point 1 for not null, its size 12, x, y), each coordinate held to the screen
     * (stock toKeyStonePoint coerceIn 0..1920 / 0..1080).
     */
    static int[] setWords(int region, int[] rect) {
        region(region);
        int[] r = normalized(rect);
        return new int[]{region, POINTS, 1, POINT_BYTES, clamp(r[0], 0, WIDTH), clamp(r[1], 0, HEIGHT),
                1, POINT_BYTES, clamp(r[2], 0, WIDTH), clamp(r[3], 0, HEIGHT)};
    }
}
