// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.uniformity;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.lumen.projector.geometry.Keystone;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The colour uniformity: a grid of gains over the picture, which the user changes cell by cell. The vendor's structures, and the editor over a vendor. */
public final class ColorUniformityTest {
    private static final int BASIC = ColorUniformity.BASIC, PRO = ColorUniformity.PROFESSIONAL, ROW = 12;
    private static final int[] RANGE = {800, 1023};

    private static ColorUniformity.Reader reply(int... words) {
        int[] at = {0};
        return new ColorUniformity.Reader(() -> words[at[0]++]);
    }

    /** The answer with a grid: twelve cells in a row whatever the mode is, each of them a structure of three gains. */
    private static int[] grid(int mode, int rows, int cols, int gain, boolean user) {
        List<Integer> w = new ArrayList<>(List.of(0, 1, 2192, 1, 2180, mode, rows, cols, 108));
        for (int i = 0; i < 108; i++) w.addAll(List.of(1, 16, gain, gain, gain));
        w.add(user ? 1 : 0);
        return w.stream().mapToInt(Integer::intValue).toArray();
    }

    // ------------------------------------------------------------------ the structures
    @Test
    void theAnswersOfAUnit() {
        assertThat(ColorUniformity.info(reply(0, 1, 36, 1, 0, 3, 4, 800, 1023, 0, 0))).isEqualTo(new int[] {0, 1, 0, 3, 4, 800, 1023, 0});
        assertWithMessage("a newer one is longer").that(ColorUniformity.info(reply(0, 1, 40, 1, 1, 9, 12, 800, 1023, 1, 0, 77))).isEqualTo(new int[] {0, 1, 1, 9, 12, 800, 1023, 1});
        assertThat(ColorUniformity.info(reply(-1, 0))).isNull();
        assertThat(ColorUniformity.cell(reply(0, 1, 44, 1, 32, 8, 11, 1, 16, 1023, 1022, 1021, 0))).isEqualTo(new int[] {0, 8, 11, 1023, 1022, 1021, 0});
        assertThat(ColorUniformity.cell(reply(0, 1, 48, 1, 36, 8, 11, 1, 20, 900, 901, 902, 55, 1))).isEqualTo(new int[] {0, 8, 11, 900, 901, 902, 1});
        assertThat(ColorUniformity.cell(reply(0, 1, 12, 0, 1))).isNull();
        assertThat(ColorUniformity.adjusted(reply(1, 12, 0, 0))).isEqualTo(new boolean[] {false, false});
        assertThat(ColorUniformity.adjusted(reply(0))).isNull();
    }

    @Test
    void aGridIsOneOfItsModeAndItsRange() {
        ColorUniformity.Grid g = ColorUniformity.grid(reply(grid(BASIC, 3, 4, 1023, false)));
        assertThat(g.hasUserData).isFalse();
        assertThat(g.values(BASIC, RANGE)).hasLength(12);
        assertThat(g.values(BASIC, RANGE)[11]).isEqualTo(new int[] {1023, 1023, 1023});
        assertThat(g.values(PRO, RANGE)).isNull();
        assertThat(ColorUniformity.grid(reply(grid(BASIC, 3, 4, 700, true))).values(BASIC, RANGE)).isNull();
        assertThat(ColorUniformity.grid(reply(grid(PRO, 9, 12, 900, true))).hasUserData).isTrue();
    }

    @Test
    void aCellAndAGridGoOutAsTheStockWritesThem() {
        assertThat(ColorUniformity.cellWords(PRO, 8, 11, new int[] {900, 901, 902})).isEqualTo(new int[] {1, 1, 32, 8, 11, 1, 16, 900, 901, 902});
        int[][] cells = ColorUniformityEditor.defaults(BASIC, RANGE);
        cells[5] = new int[] {810, 820, 830};                                       // the second of the second row of four
        int[] w = ColorUniformity.gridWords(BASIC, cells);
        assertThat(w).hasLength(7 + 108 * 5);
        assertThat(java.util.Arrays.copyOf(w, 7)).isEqualTo(new int[] {0, 1, 2180, 0, 3, 4, 108});
        int at = 7 + (ROW + 1) * 5, outside = 7 + 4 * 5;
        assertThat(java.util.Arrays.copyOfRange(w, at, at + 5)).isEqualTo(new int[] {1, 16, 810, 820, 830});
        assertThat(java.util.Arrays.copyOfRange(w, outside, outside + 5)).isEqualTo(new int[] {1, 16, 0, 0, 0});
    }

    @Test
    void theSizeOfTheVendorsGridNamesItsMode() {
        int[][] known = {{1, 3, 4, BASIC}, {0, 9, 12, PRO}, {1, 5, 5, PRO}, {7, 5, 5, BASIC}};
        for (int[] k : known) assertThat(ColorUniformity.modeOf(k[0], k[1], k[2])).isEqualTo(k[3]);
        assertThat(ColorUniformity.cells(BASIC)).isEqualTo(12);
        assertThat(ColorUniformity.cells(PRO)).isEqualTo(108);
        assertThat(ColorUniformity.range(810, 1000)).isEqualTo(new int[] {810, 1000});
        assertWithMessage("a range upside down").that(ColorUniformity.range(900, 850)).isEqualTo(RANGE);
    }

    /** The panel lies below the picture and covers cells: it goes up only for one of those. */
    @Test
    void thePanelNeverCoversTheCellThatIsSet() {
        int[][] up = {{BASIC, 1, 2}, {BASIC, 2, 2}, {PRO, 3, 6}, {PRO, 4, 7}, {PRO, 6, 8}}, down = {{BASIC, 0, 2}, {BASIC, 1, 1}, {PRO, 3, 5}, {PRO, 9, 8}, {PRO, 2, 8}};
        for (int[] c : up) assertWithMessage(java.util.Arrays.toString(c)).that(ColorUniformity.panelOnTop(c[0], c[1], c[2])).isTrue();
        for (int[] c : down) assertWithMessage(java.util.Arrays.toString(c)).that(ColorUniformity.panelOnTop(c[0], c[1], c[2])).isFalse();
    }

    // ------------------------------------------------------------------ the editor
    private final class Vendor implements UniformityHal {
        final List<String> sent = new ArrayList<>();
        int[] info = {0, 1, 0, 3, 4, 800, 1023, 0};
        int gain = 1023, reset;
        boolean user, takesCells = true, gone;
        boolean[] adjusted = {false, false};
        final Keystone.Grid corners = new Keystone.Grid(Keystone.MODE_FOUR_POINT);

        private void call(String what) {
            if (gone) throw new IllegalStateException("gone");
            sent.add(what);
        }

        @Override public int[] uniformityInfo() {
            call("info");
            return info;
        }

        @Override public int[] uniformityCell(int mode, int row, int col) {
            call("cell " + mode + " " + row + " " + col);
            return new int[] {0, row, col, 1000, 1001, 1002, 1};
        }

        @Override public boolean uniformityCellSet(int mode, int row, int col, int[] rgb) {
            call("set " + mode + " " + row + " " + col + " " + java.util.Arrays.toString(rgb));
            return takesCells;
        }

        @Override public ColorUniformity.Grid uniformityGrid(int mode) {
            call("grid " + mode);
            return ColorUniformity.grid(reply(grid(mode, ColorUniformity.rows(mode), ColorUniformity.cols(mode), gain, user)));
        }

        @Override public boolean uniformityGridSet(int mode, int[][] values) {
            call("set grid " + mode + " of " + values.length);
            return true;
        }

        @Override public int uniformityMode(int mode) {
            call("mode " + mode);
            return 0;
        }

        @Override public int uniformityReset(int mode, int scope) {
            call("reset " + mode + " " + scope);
            return reset;
        }

        @Override public boolean[] keystoneAdjusted(int kstMode) {
            call("adjusted " + kstMode);
            return adjusted;
        }

        @Override public Keystone.Grid keystoneGet() {
            call("corners");
            return corners;
        }

        @Override public int[] outputSize() {
            call("size");
            return new int[] {3840, 2160};
        }

        List<String> sent() {
            List<String> out = new ArrayList<>(sent);
            sent.clear();
            return out;
        }
    }

    private final Vendor vendor = new Vendor();
    private final ColorUniformityEditor editor = new ColorUniformityEditor(vendor);

    @Test
    void aStepIsOnTheWallAtOnce() {
        assertThat(editor.open()).isTrue();
        assertThat(vendor.sent()).containsExactly("info", "grid 0").inOrder();
        editor.move(-1, -1);
        assertWithMessage("around the edge to the last cell").that(editor.index()).isEqualTo(11);
        editor.openPanel();
        assertThat(vendor.sent()).containsExactly("info", "cell 0 2 3").inOrder();
        assertThat(editor.adjust(ColorUniformity.RED, -1)).isTrue();
        assertThat(vendor.sent()).containsExactly("set 0 2 3 [999, 1001, 1002]");
        assertThat(editor.hasUserData).isTrue();
        vendor.takesCells = false;
        editor.adjust(ColorUniformity.BLUE, 1);
        assertWithMessage("a vendor without the call for one cell").that(vendor.sent()).containsExactly("set 0 2 3 [999, 1001, 1003]", "set grid 0 of 12").inOrder();
        editor.values[editor.index()] = new int[] {1023, 1023, 800};
        assertThat(editor.adjust(ColorUniformity.GREEN, 1)).isFalse();
        assertThat(editor.adjust(ColorUniformity.BLUE, -1)).isFalse();
        assertThat(vendor.sent()).isEmpty();
    }

    /** The vendor drops the cells of the old grid with the switch. */
    @Test
    void theOtherGridAsksOnlyIfSomethingWouldBeLost() {
        editor.open();
        editor.move(1, 1);
        editor.adjust(ColorUniformity.RED, -1);
        vendor.sent();
        assertThat(editor.requestMode(PRO)).isEqualTo(ColorUniformityEditor.CONFIRM);
        assertThat(editor.requestMode(BASIC)).isEqualTo(ColorUniformityEditor.SAME);
        assertThat(vendor.sent()).isEmpty();
        editor.switchMode(PRO);
        assertThat(vendor.sent()).containsExactly("mode 1", "grid 1").inOrder();
        assertThat(editor.index()).isEqualTo(0);
        assertThat(editor.values).hasLength(108);
        assertThat(editor.requestMode(BASIC)).isEqualTo(ColorUniformityEditor.SWITCHED);
    }

    @Test
    void aResetShowsWhatTheVendorHasAfterIt() {
        editor.open();
        vendor.sent();
        vendor.gain = 900;
        vendor.user = true;
        editor.resetCurrent();
        assertThat(vendor.sent()).containsExactly("reset 0 0", "grid 0").inOrder();
        assertThat(editor.values[0][0]).isEqualTo(900);
        vendor.reset = -1;
        editor.resetCurrent();
        assertThat(editor.values[0][0]).isEqualTo(1023);
        assertThat(editor.hasUserData).isTrue();
    }

    @Test
    void aProjectorWithoutItHasNoEditor() {
        vendor.info = new int[] {0, 0, 0, 3, 4, 800, 1023, 0};
        assertThat(editor.open()).isFalse();
        vendor.info = new int[] {0, 1, 0, 3, 4, 800, 1023, 0};
        vendor.gain = 600;
        assertWithMessage("a grid out of its range opens with the full gains").that(editor.open()).isTrue();
        assertThat(editor.values[3][1]).isEqualTo(1023);
        vendor.gone = true;
        assertThat(new ColorUniformityEditor(vendor).open()).isFalse();
    }

    /** The grid lies over the whole panel, so a keystone moves it off the wall. The user is told before. */
    @Test
    void aMovedCornerIsToldBefore() {
        vendor.corners.x[1] = vendor.corners.x[10] = 3839;
        vendor.corners.y[9] = vendor.corners.y[10] = 2159;
        assertThat(ColorUniformityEditor.keystoneAdjusted(vendor)).isFalse();
        assertThat(vendor.sent()).containsExactly("adjusted 0", "corners", "size").inOrder();
        vendor.corners.x[0] = 2;
        assertThat(ColorUniformityEditor.keystoneAdjusted(vendor)).isTrue();
        vendor.sent();
        vendor.adjusted = new boolean[] {true, false};
        assertThat(ColorUniformityEditor.keystoneAdjusted(vendor)).isFalse();
        assertWithMessage("a vendor that knows is not doubted").that(vendor.sent()).containsExactly("adjusted 0");
        vendor.gone = true;
        assertThat(ColorUniformityEditor.keystoneAdjusted(vendor)).isFalse();
    }
}
