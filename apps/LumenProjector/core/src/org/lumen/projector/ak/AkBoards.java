// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import java.util.ArrayList;
import java.util.List;

/**
 * The measured board layouts of the auto keystone pattern, for the families whose stock screen draws them
 * ({@link AkHost#boards()}): {@link #AK4}, the four-marker board of 107 / 109 / 115, and the short-throw sequence
 * {@link #LCK1} .. {@link #LCK4} (107 by the vendor's value AK_Ui_LCK_P1 .. P4, 109 = {@link #LCK2}).
 *
 * Geometry in 1920 x 1080 design pixels, drawn by our own code (no picture is shipped): 35 px cells of a few boards
 * plus plain black bars. The numbers are facts measured on the stock screen's drawables (SystemUI release_838 of the
 * MT9681 firmwares, one APK for every model: ak4_bg, ak2_bg_lck1 .. 4) and, for {@link #AK4}, on the vendor's own
 * reference picture public/AK/2.png of the camera code (Autokst.ini AkClientPicBlackBg, AKZoomCaliPic), which ak4_bg
 * equals: drawing these rects gives the stock dark mask back to 280 anti-aliased edge pixels of 350350 (AK4) and
 * exactly (LCK1 .. 4). Every board carries the four ArUco markers DICT_4X4_50 ids 0 (top left), 1 (top right),
 * 2 (bottom right), 3 (bottom left) of 6 x 35 px; LCK1 and LCK4 draw them inverted (black data cells on white) inside
 * 32 px black frames. The camera finds those markers and the checker corners around them, so only black on white
 * goes into the picture: the stock's light blue corner marks and caption pill are left out, our caption is drawn
 * under AK4 (AkPatternRenderer.drawCaption, y 999 and below); the LCK drawables have no caption and neither do we.
 */
final class AkBoards implements AkLayout {
    static final String AK4 = "ak4", LCK1 = "lck1", LCK2 = "lck2", LCK3 = "lck3", LCK4 = "lck4";
    /** Cell size of every board, design pixels. */
    static final int CELL = 35;

    private final String key;
    private final int[][] rects;            // {l, t, r, b}: plain black bars
    private final Grid[] grids;

    private AkBoards(String key, int[][] rects, Grid... grids) {
        this.key = key;
        this.rects = rects;
        this.grids = grids;
    }

    /** A board of CELL px cells whose top left corner is (x, y); rows of '#' (black) and '.' (white). */
    static final class Grid {
        final int x, y;
        final String[] rows;

        Grid(int x, int y, String[] rows) {
            this.x = x;
            this.y = y;
            this.rows = rows;
        }
    }

    @Override public String key() { return key; }

    /** AK4 leaves y 999 and below free for the caption (stock ak4_bg has its caption there); the LCK boards reach 1020. */
    @Override public boolean caption() { return AK4.equals(key); }

    /** Black rects: the bars, then each grid row's runs of black cells as one rect. */
    @Override public void blackRects(AkPatternSpec.RectSink s) {
        for (int[] r : rects) s.rect(r[0], r[1], r[2], r[3]);
        for (Grid g : grids) {
            for (int row = 0; row < g.rows.length; row++) {
                String line = g.rows[row];
                int c = 0;
                while (c < line.length()) {
                    if (line.charAt(c) != '#') { c++; continue; }
                    int end = c;
                    while (end < line.length() && line.charAt(end) == '#') end++;
                    int t = g.y + row * CELL;
                    s.rect(g.x + c * CELL, t, g.x + end * CELL, t + CELL);
                    c = end;
                }
            }
        }
    }

    @Override public void whiteRects(AkPatternSpec.RectSink s) { }

    /** True when the design pixel (x, y) is black (host tests: the markers, the frame, the bounds). */
    boolean black(float x, float y) {
        for (int[] r : rects) if (x >= r[0] && x < r[2] && y >= r[1] && y < r[3]) return true;
        for (Grid g : grids) {
            int c = (int) Math.floor((x - g.x) / CELL), row = (int) Math.floor((y - g.y) / CELL);
            if (row >= 0 && row < g.rows.length && c >= 0 && c < g.rows[row].length() && g.rows[row].charAt(c) == '#') {
                return true;
            }
        }
        return false;
    }

    /** All black rects (host tests). */
    List<float[]> rectList() {
        List<float[]> out = new ArrayList<>();
        blackRects((l, t, r, b) -> out.add(new float[] {l, t, r, b}));
        return out;
    }

    @Override public String toString() { return "AkBoards[" + key + ", " + rectList().size() + " rects]"; }

    /**
     * LCK1 and LCK4: the 32 px black frame round each pair of inverted markers, left x 353..626 and right 940 px on
     * (1293..1566), y 282..797, bars at 282, 524 (between the markers) and 766.
     */
    private static final int[][] FRAMES = frames(353, 940);

    private static int[][] frames(int left, int shift) {
        int[][] one = {rect(left, 282, left + 274, 314), rect(left, 524, left + 274, 556), rect(left, 766, left + 274, 798),
                rect(left, 314, left + 32, 524), rect(left, 556, left + 32, 766), rect(left + 242, 314, left + 274, 524),
                rect(left + 242, 556, left + 274, 766)};
        int[][] both = new int[one.length * 2][];
        for (int i = 0; i < one.length; i++) {
            both[i] = one[i];
            both[one.length + i] = rect(one[i][0] + shift, one[i][1], one[i][2] + shift, one[i][3]);
        }
        return both;
    }

    /** The boards without bars. */
    private static final int[][] NO_BARS = {};

    private static int[] rect(int l, int t, int r, int b) { return new int[] {l, t, r, b}; }

    private static Grid grid(int x, int y, String... rows) { return new Grid(x, y, rows); }

    /** The layout of {@code key} ({@link #AK4}, {@link #LCK1} .. {@link #LCK4}), null for any other. */
    static AkBoards of(String key) {
        if (key == null) return null;
        switch (key) {
            case "ak4":
                return new AkBoards(key,
                        NO_BARS,
                        grid(175, 175,
                                ".#.#.#.#.#..",
                                "#.#.#.#.#.#.",
                                ".#.#.#.#.#..",
                                "#.#.#.......",
                                ".#.#..######",
                                "#.#.#.#.#..#",
                                ".#.#..##.#.#",
                                "#.#.#.###..#",
                                ".#.#..###.##",
                                "......######"),
                        grid(1325, 175,
                                "..#.#.#.#.#.",
                                ".#.#.#.#.#.#",
                                "..#.#.#.#.#.",
                                ".......#.#.#",
                                "######..#.#.",
                                "######.#.#.#",
                                "#....#..#.#.",
                                "#.##.#.#.#.#",
                                "#.#.##..#.#.",
                                "######......"),
                        grid(768, 365,
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#."),
                        grid(385, 554,
                                "######",
                                "#.##.#",
                                "#.##.#",
                                "##.###",
                                "##..##",
                                "######"),
                        grid(1325, 555,
                                "######......",
                                "###..#..#.#.",
                                "###..#.#.#.#",
                                "###.##..#.#.",
                                "#..#.#.#.#.#",
                                "######..#.#.",
                                ".......#.#.#",
                                "..#.#.#.#.#.",
                                ".#.#.#.#.#.#",
                                "..#.#.#.#.#."),
                        grid(175, 590,
                                ".#.#.......",
                                "#.#.#......",
                                ".#.#.......",
                                "#.#.#......",
                                ".#.#.......",
                                "#.#.#......",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#."));
            case "lck1":
                return new AkBoards(key,
                        FRAMES,
                        grid(128, 127,
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#..............."),
                        grid(1057, 127,
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#."),
                        grid(420, 349,
                                "#.##",
                                ".#.#",
                                "..##",
                                "..#."),
                        grid(1360, 349,
                                "....",
                                "####",
                                "#..#",
                                "#.#."),
                        grid(768, 417,
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#"),
                        grid(420, 591,
                                "#..#",
                                "#..#",
                                ".#..",
                                ".##."),
                        grid(1360, 591,
                                "..##",
                                "..##",
                                "..#.",
                                "##.#"),
                        grid(128, 603,
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#"),
                        grid(1057, 603,
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#"));
            case "lck2":
                return new AkBoards(key,
                        NO_BARS,
                        grid(128, 127,
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................"),
                        grid(1057, 127,
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#"),
                        grid(385, 314,
                                "######",
                                "#.#..#",
                                "##.#.#",
                                "###..#",
                                "###.##",
                                "######"),
                        grid(1325, 314,
                                "######",
                                "######",
                                "#....#",
                                "#.##.#",
                                "#.#.##",
                                "######"),
                        grid(768, 417,
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#"),
                        grid(385, 556,
                                "######",
                                "#.##.#",
                                "#.##.#",
                                "##.###",
                                "##..##",
                                "######"),
                        grid(1325, 556,
                                "######",
                                "###..#",
                                "###..#",
                                "###.##",
                                "#..#.#",
                                "######"),
                        grid(128, 603,
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#."),
                        grid(1057, 603,
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#."));
            case "lck3":
                return new AkBoards(key,
                        NO_BARS,
                        grid(60, 60,
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................"),
                        grid(1125, 60,
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#"),
                        grid(385, 314,
                                "######",
                                "#.#..#",
                                "##.#.#",
                                "###..#",
                                "###.##",
                                "######"),
                        grid(1325, 314,
                                "######",
                                "######",
                                "#....#",
                                "#.##.#",
                                "#.#.##",
                                "######"),
                        grid(768, 417,
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#"),
                        grid(385, 556,
                                "######",
                                "#.##.#",
                                "#.##.#",
                                "##.###",
                                "##..##",
                                "######"),
                        grid(1325, 556,
                                "######",
                                "###..#",
                                "###..#",
                                "###.##",
                                "#..#.#",
                                "######"),
                        grid(60, 670,
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#."),
                        grid(1125, 670,
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#."));
            case "lck4":
                return new AkBoards(key,
                        FRAMES,
                        grid(60, 60,
                                "..#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#..............."),
                        grid(1125, 60,
                                "#.#.#.#.#.#.#.#.#.#..",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#."),
                        grid(420, 349,
                                "#.##",
                                ".#.#",
                                "..##",
                                "..#."),
                        grid(1360, 349,
                                "....",
                                "####",
                                "#..#",
                                "#.#."),
                        grid(768, 417,
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#",
                                ".#.#.#.#.#.",
                                "#.#.#.#.#.#"),
                        grid(420, 591,
                                "#..#",
                                "#..#",
                                ".#..",
                                ".##."),
                        grid(1360, 591,
                                "..##",
                                "..##",
                                "..#.",
                                "##.#"),
                        grid(60, 670,
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#...............",
                                "#.#.#................",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "..#.#.#.#.#.#.#.#.#.#"),
                        grid(1125, 670,
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                "...............#.#.#.",
                                "................#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.#",
                                ".#.#.#.#.#.#.#.#.#.#.",
                                "#.#.#.#.#.#.#.#.#.#.."));
            default:
                return null;
        }
    }
}
