// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.uniformity;

import org.lumen.projector.geometry.Keystone;

import java.util.function.IntSupplier;

/**
 * The stock colour uniformity adjustment of the keystone page (XGIMI v1.3.38 newsettings keystone/coloruniformity:
 * ColorUniformityMode, ColorUniformityGainRange, ColorUniformityRgb, ColorUniformityPanelPlacement, the parcels of
 * DisplayManager 217..223 as com.xgimi.middle.DisplayManagerWrapper sends them), plain Java, host-tested:
 *  - two block sizes: basic 4 x 3 cells (vendor mode 0) and professional 12 x 9 (mode 1); the vendor keeps a grid of
 *    9 rows of 12 gains, cell (row, col) at row * 12 + col whatever the mode, the cells a mode does not use are sent 0;
 *  - a gain per channel within the vendor's range (getUserColorUniformityInfo min / max, 800..1023 when it gives no
 *    usable one), every new cell starts at the top of the range;
 *  - the parameter panel sits at the bottom of the screen unless the chosen cell is under it, then at the top.
 * Every reply is read word by word ({@link Reader}: the reply's readInt on the unit, an int array in the tests) and a
 * parcelable longer than the fields known here is skipped by its size, as the stock readFromParcel does.
 */
final class ColorUniformity {
    private ColorUniformity() {}

    static final int BASIC = 0, PROFESSIONAL = 1;
    static final int RED = 0, GREEN = 1, BLUE = 2;
    static final int DEFAULT_MIN = 800, DEFAULT_MAX = 1023;
    /** the vendor grid: 9 rows of 12 gains (DisplayManagerWrapper.toAidlColorUnifGrid) */
    static final int STRIDE = 12, GRID_ROWS = 9, GRID_CELLS = STRIDE * GRID_ROWS;
    /** resetUserColorUniformity scope: the current mode (the panel's reset row) */
    static final int RESET_CURRENT = 0;
    /** the parcel sizes in bytes (size word included) of GMHAL_COLOR_UNIF_GAIN_st, _CELL_st and _GRID_st */
    static final int GAIN_SIZE = 16, CELL_SIZE = 32, GRID_SIZE = 20 + GRID_CELLS * (4 + GAIN_SIZE);
    private static final float SCREEN_W = 1920f, SCREEN_H = 1080f;

    static int cols(int mode) { return mode == PROFESSIONAL ? 12 : 4; }

    static int rows(int mode) { return mode == PROFESSIONAL ? 9 : 3; }

    static int cells(int mode) { return cols(mode) * rows(mode); }

    static int toggle(int mode) { return mode == BASIC ? PROFESSIONAL : BASIC; }

    /** stock ColorUniformityMode.fromHardware: the mode of that grid size first, then the vendor mode, else basic */
    static int modeOf(int hardwareMode, int rows, int cols) {
        for (int m : new int[]{BASIC, PROFESSIONAL}) if (rows(m) == rows && cols(m) == cols) return m;
        return hardwareMode == PROFESSIONAL ? PROFESSIONAL : BASIC;
    }

    /** stock ColorUniformityGainRange.normalized: {min, max}, the default range when min is above max */
    static int[] range(int min, int max) {
        return min <= max ? new int[]{min, max} : new int[]{DEFAULT_MIN, DEFAULT_MAX};
    }

    static int clamp(int v, int[] range) { return Math.max(range[0], Math.min(range[1], v)); }

    static boolean inRange(int[] rgb, int[] range) {
        for (int v : rgb) if (v < range[0] || v > range[1]) return false;
        return true;
    }

    /** stock ColorUniformityRgb.withChannel: one channel moved by delta and clamped, the other two unchanged */
    static int[] withChannel(int[] rgb, int channel, int delta, int[] range) {
        int[] n = rgb.clone();
        n[channel] = clamp(rgb[channel] + delta, range);
        return n;
    }

    /** stock ColorUniformityPanelPlacement.resolve: true = the panel goes to the top (the cell is under its place) */
    static boolean panelOnTop(int mode, int col, int row) {
        float w = SCREEN_W / cols(mode), h = SCREEN_H / rows(mode);
        float l = col * w, t = row * h;
        return l < 1332f && l + w > 588f && t < 1040f && t + h > 758f;
    }

    /** the next selection moving by (dc, dr), wrapping at the edges (stock ColorUniformityView.moveSelection) */
    static int wrap(int v, int d, int n) { return ((v + d) % n + n) % n; }

    // ------------------------------------------------------------------ the parcels

    /** setUserColorUniformityCell(mode, GMHAL_COLOR_UNIF_CELL_st): the argument words after the token */
    static int[] cellWords(int mode, int row, int col, int[] rgb) {
        return new int[]{mode, 1, CELL_SIZE, row, col, 1, GAIN_SIZE, rgb[RED], rgb[GREEN], rgb[BLUE]};
    }

    /**
     * setUserColorUniformityGrid(mode, GMHAL_COLOR_UNIF_GRID_st): mode, the typed grid (size, mode, rows, cols, then the
     * typed array of 108 gains, each non-null), values row by row in the mode's own cells, 0 elsewhere. IllegalArgumentException for
     * another mode and for a gain that the vendor has no step for, as the range of the cell call says.
     */
    static int[] gridWords(int mode, int[][] values) {
        if (mode != BASIC && mode != PROFESSIONAL) throw new IllegalArgumentException("colour uniformity mode " + mode);
        for (int[] g : values) if (!inRange(g, new int[]{0, DEFAULT_MAX})) throw new IllegalArgumentException("colour uniformity gain " + java.util.Arrays.toString(g));
        int[] w = new int[8 + GRID_CELLS * 5];
        int k = 0;
        w[k++] = mode;
        w[k++] = 1;
        w[k++] = GRID_SIZE;
        w[k++] = mode;
        w[k++] = rows(mode);
        w[k++] = cols(mode);
        w[k++] = GRID_CELLS;
        for (int i = 0; i < GRID_CELLS; i++) {
            int r = i / STRIDE, c = i % STRIDE;
            int[] g = r < rows(mode) && c < cols(mode) ? values[r * cols(mode) + c] : new int[3];
            w[k++] = 1;
            w[k++] = GAIN_SIZE;
            w[k++] = g[RED];
            w[k++] = g[GREEN];
            w[k++] = g[BLUE];
        }
        return java.util.Arrays.copyOf(w, k);
    }

    /** The reply words of one call, read in order; {@link #skipTo} jumps over the unknown tail of a parcelable. */
    static final class Reader {
        private final IntSupplier src;
        private int read;

        Reader(IntSupplier src) { this.src = src; }

        int next() {
            read += 4;
            return src.getAsInt();
        }

        int mark() { return read; }

        /** after a parcelable whose size word was read at {@code mark} (the mark before it) with {@code size} bytes */
        void skipTo(int mark, int size) {
            if (size < 4) throw new IllegalStateException("parcelable of " + size + " bytes");
            while (read < mark + size) next();
        }
    }

    /**
     * getUserColorUniformityInfo reply: {result, supported, activeMode, activeRows, activeCols, minGain, maxGain,
     * hasUserData}, null when the vendor sent no parcelable.
     */
    static int[] info(Reader r) {
        int result = r.next();
        if (r.next() == 0) return null;
        int m = r.mark(), size = r.next();
        int[] v = {result, r.next(), r.next(), r.next(), r.next(), r.next(), r.next(), r.next()};
        r.skipTo(m, size);
        return v;
    }

    /** getUserColorUniformityCell reply: {result, row, col, r, g, b, hasUserData}, null without a cell */
    static int[] cell(Reader r) {
        int result = r.next();
        if (r.next() == 0) return null;
        int m = r.mark(), size = r.next();
        int[] g = typedCell(r);
        int user = r.next();
        r.skipTo(m, size);
        return g == null ? null : new int[]{result, g[0], g[1], g[2], g[3], g[4], user};
    }

    /** {row, col, r, g, b} of a typed GMHAL_COLOR_UNIF_CELL_st, null for a null one */
    private static int[] typedCell(Reader r) {
        if (r.next() == 0) return null;
        int m = r.mark(), size = r.next();
        int row = r.next(), col = r.next();
        int[] g = typedGain(r);
        r.skipTo(m, size);
        return g == null ? null : new int[]{row, col, g[0], g[1], g[2]};
    }

    private static int[] typedGain(Reader r) {
        if (r.next() == 0) return null;
        int m = r.mark(), size = r.next();
        int[] g = {r.next(), r.next(), r.next()};
        r.skipTo(m, size);
        return g;
    }

    /** A getUserColorUniformityGrid reply: the call's result, the grid's size and gains, the vendor's user data flag. */
    static final class Grid {
        final int result, mode, rows, cols;
        final int[][] gains;
        final boolean hasUserData;

        Grid(int result, int mode, int rows, int cols, int[][] gains, boolean hasUserData) {
            this.result = result;
            this.mode = mode;
            this.rows = rows;
            this.cols = cols;
            this.gains = gains;
            this.hasUserData = hasUserData;
        }

        /**
         * stock ColorUniformityRepository.toRgbList: the mode's cells row by row, null when the grid is not that size
         * or a gain lies outside the range (the stock then shows the defaults).
         */
        int[][] values(int m, int[] range) {
            if (result != 0 || rows != rows(m) || cols != cols(m) || gains.length < GRID_CELLS) return null;
            int[][] out = new int[cells(m)][];
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    int[] g = gains[r * STRIDE + c];
                    if (g == null || !inRange(g, range)) return null;
                    out[r * cols + c] = g.clone();
                }
            }
            return out;
        }
    }

    static Grid grid(Reader r) {
        int result = r.next();
        if (r.next() == 0) return null;
        int m = r.mark(), size = r.next();
        Grid g = null;
        if (r.next() != 0) {
            int gm = r.mark(), gsize = r.next();
            int mode = r.next(), rows = r.next(), cols = r.next(), n = r.next();
            int[][] gains = new int[Math.max(0, n)][];
            for (int i = 0; i < n; i++) gains[i] = typedGain(r);
            r.skipTo(gm, gsize);
            g = new Grid(result, mode, rows, cols, gains, false);
        }
        boolean user = r.next() != 0;
        r.skipTo(m, size);
        return g == null ? null : new Grid(g.result, g.mode, g.rows, g.cols, g.gains, user);
    }

    /** isKeystoneAdjusted reply (KeystoneAdjustedResult_st): {result, adjusted}, null without a parcelable */
    static boolean[] adjusted(Reader r) {
        if (r.next() == 0) return null;
        int m = r.mark(), size = r.next();
        boolean[] v = {r.next() != 0, r.next() != 0};
        r.skipTo(m, size);
        return v;
    }

    /**
     * stock GmTrapzoidUtils.checkKeystoneCorrection on a hardware keystone in the four-point mode: the picture is
     * corrected unless the four corners sit on the frame of the output timing (top left 0, 0, the others at or past
     * width - 1 / height - 1). Corners in Keystone.CORNER order: top left, top right, bottom right, bottom left.
     */
    static boolean cornersMoved(int[] x, int[] y, int width, int height) {
        int tl = Keystone.CORNER[0], tr = Keystone.CORNER[1], br = Keystone.CORNER[2], bl = Keystone.CORNER[3];
        int w = width - 1, h = height - 1;
        return x[tl] != 0 || y[tl] != 0 || x[tr] < w || y[tr] != 0 || x[bl] != 0 || y[bl] < h || x[br] < w || y[br] < h;
    }
}
