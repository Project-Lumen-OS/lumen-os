// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.GmpfFirmware;
import org.lumen.hal.GmpfHash;
import org.lumen.hal.GmpfModel;
import org.lumen.menu.FeatureId;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * x50-1338-menu2: the stock colour uniformity adjustment of the keystone page (ColorUniformity, ColorUniformityEditor,
 * the firmware row X50FirmwareRows / GmpfFirmware.COLOR_UNIFORMITY, the guard of every call in Gmpf). The reply words
 * below are the answers of a stock X50 Ultra on v1.3.38 (a tester's unit, 2026-11-21, read-only service call of 217, 218,
 * 220 and 207 over adb, the exception word dropped as AidlTransport reads it).
 */
public final class ColorUniformityTest {
    private static final Check CHECK = new Check("ColorUniformityTest");

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    public static void main(String[] a) throws Exception {
        File gsi = new File(a[0]);
        parcels();
        model();
        editor();
        keystone();
        firmware();
        guards(gsi);
        CHECK.done();
    }

    static ColorUniformity.Reader words(int... w) {
        int[] i = {0};
        return new ColorUniformity.Reader(() -> w[i[0]++]);
    }

    static int[] liveGrid(int mode, int rows, int cols, int value, boolean user) {
        int[] w = new int[9 + 108 * 5 + 1];
        int k = 0;
        w[k++] = 0;
        w[k++] = 1;
        w[k++] = 2192;
        w[k++] = 1;
        w[k++] = 2180;
        w[k++] = mode;
        w[k++] = rows;
        w[k++] = cols;
        w[k++] = 108;
        for (int c = 0; c < 108; c++) {
            w[k++] = 1;
            w[k++] = 16;
            w[k++] = value;
            w[k++] = value;
            w[k++] = value;
        }
        w[k] = user ? 1 : 0;
        return w;
    }

    static void parcels() {
        ok("live 217: supported, basic 3 x 4, 800..1023, no user data",
                Arrays.equals(ColorUniformity.info(words(0, 1, 36, 1, 0, 3, 4, 800, 1023, 0, 0)), new int[]{0, 1, 0, 3, 4, 800, 1023, 0}));
        ok("217 without a parcelable", ColorUniformity.info(words(-1, 0)) == null);
        ok("217 with a longer, newer parcelable: the tail is skipped",
                Arrays.equals(ColorUniformity.info(words(0, 1, 40, 1, 1, 9, 12, 800, 1023, 1, 0, 77)), new int[]{0, 1, 1, 9, 12, 800, 1023, 1}));
        ok("live 218 (1, 8, 11): cell 8 / 11 at 1023",
                Arrays.equals(ColorUniformity.cell(words(0, 1, 44, 1, 32, 8, 11, 1, 16, 1023, 1023, 1023, 0)),
                        new int[]{0, 8, 11, 1023, 1023, 1023, 0}));
        ok("218 with a null cell", ColorUniformity.cell(words(0, 1, 12, 0, 1)) == null);
        ok("218 with a longer gain: its tail skipped, the user data flag read after it",
                Arrays.equals(ColorUniformity.cell(words(0, 1, 48, 1, 36, 8, 11, 1, 20, 900, 901, 902, 55, 1)),
                        new int[]{0, 8, 11, 900, 901, 902, 1}));
        ColorUniformity.Grid g = ColorUniformity.grid(words(liveGrid(0, 3, 4, 1023, false)));
        ok("live 220 (mode 0): 3 x 4, 108 gains, no user data", g != null && g.result == 0 && g.rows == 3 && g.cols == 4
                && g.gains.length == 108 && !g.hasUserData && g.gains[107][2] == 1023);
        int[][] v = g.values(ColorUniformity.BASIC, new int[]{800, 1023});
        ok("its basic values: 12 cells at 1023", v != null && v.length == 12 && Arrays.equals(v[11], new int[]{1023, 1023, 1023}));
        ok("a grid of the other size is no data for the mode", g.values(ColorUniformity.PROFESSIONAL, new int[]{800, 1023}) == null);
        ok("a gain outside the range is no data (stock toRgbList)",
                ColorUniformity.grid(words(liveGrid(0, 3, 4, 700, true))).values(ColorUniformity.BASIC, new int[]{800, 1023}) == null);
        ok("the user data flag after the grid", ColorUniformity.grid(words(liveGrid(1, 9, 12, 900, true))).hasUserData);
        ok("live 207 (0): result false, not adjusted", Arrays.equals(ColorUniformity.adjusted(words(1, 12, 0, 0)), new boolean[]{false, false}));
        ok("207 null", ColorUniformity.adjusted(words(0)) == null);
        int[] cw = ColorUniformity.cellWords(1, 8, 11, new int[]{900, 901, 902});
        ok("219 words: mode, typed cell of 32 bytes, typed gain of 16", Arrays.equals(cw, new int[]{1, 1, 32, 8, 11, 1, 16, 900, 901, 902})
                && ColorUniformity.CELL_SIZE == 4 * (cw.length - 2));
        int[][] basic = ColorUniformityEditor.defaults(ColorUniformity.BASIC, new int[]{800, 1000});
        basic[5] = new int[]{810, 820, 830};
        int[] gw = ColorUniformity.gridWords(ColorUniformity.BASIC, basic);
        ok("221 words: 108 typed gains, the parcel size 2180 as the live grid", gw.length == 7 + 108 * 5
                && gw[2] == 2180 && ColorUniformity.GRID_SIZE == 4 * (gw.length - 2) && gw[6] == 108);
        // cell (1, 1) of the basic grid = values index 5 = vendor index 1 * 12 + 1 = 13
        int at = 7 + 13 * 5;
        ok("221: cell (1, 1) at the vendor's row * 12 + col", gw[at] == 1 && gw[at + 1] == 16 && gw[at + 2] == 810 && gw[at + 4] == 830);
        int unused = 7 + 4 * 5;                                            // vendor (0, 4): outside the basic grid
        ok("221: cells outside the mode are sent 0 (stock toAidlColorUnifGain(null))", gw[unused + 2] == 0 && gw[unused + 4] == 0);
        ok("221 re-read: the parcel is the reply's grid", ColorUniformity.grid(words(concat(new int[]{0, 1, 2192},
                Arrays.copyOfRange(gw, 1, gw.length), new int[]{1}))).values(ColorUniformity.BASIC, new int[]{800, 1000})[5][1] == 820);
    }

    static int[] concat(int[]... parts) {
        int n = 0;
        for (int[] p : parts) n += p.length;
        int[] o = new int[n];
        int k = 0;
        for (int[] p : parts) for (int x : p) o[k++] = x;
        return o;
    }

    static void model() {
        ok("basic 4 x 3, professional 12 x 9", ColorUniformity.cols(0) == 4 && ColorUniformity.rows(0) == 3
                && ColorUniformity.cols(1) == 12 && ColorUniformity.rows(1) == 9 && ColorUniformity.cells(1) == 108);
        ok("fromHardware: the size first, then the vendor mode, else basic",
                ColorUniformity.modeOf(1, 3, 4) == 0 && ColorUniformity.modeOf(0, 9, 12) == 1 && ColorUniformity.modeOf(1, 5, 5) == 1
                        && ColorUniformity.modeOf(7, 5, 5) == 0);
        ok("range: min above max = 800..1023", Arrays.equals(ColorUniformity.range(900, 850), new int[]{800, 1023})
                && Arrays.equals(ColorUniformity.range(810, 1000), new int[]{810, 1000}));
        ok("withChannel clamps one channel", Arrays.equals(ColorUniformity.withChannel(new int[]{1023, 900, 800}, 0, 1, new int[]{800, 1023}),
                new int[]{1023, 900, 800}) && Arrays.equals(ColorUniformity.withChannel(new int[]{1023, 900, 800}, 2, -1,
                new int[]{800, 1023}), new int[]{1023, 900, 800}) && Arrays.equals(ColorUniformity.withChannel(new int[]{1023, 900, 800}, 1, -1,
                new int[]{800, 1023}), new int[]{1023, 899, 800}));
        ok("the panel goes up only over its own place (stock placement)",
                ColorUniformity.panelOnTop(0, 1, 2) && ColorUniformity.panelOnTop(0, 2, 2) && !ColorUniformity.panelOnTop(0, 0, 2)
                        && !ColorUniformity.panelOnTop(0, 1, 1) && !ColorUniformity.panelOnTop(1, 3, 5) && ColorUniformity.panelOnTop(1, 3, 6) && ColorUniformity.panelOnTop(1, 4, 7)
                        && ColorUniformity.panelOnTop(1, 6, 8) && !ColorUniformity.panelOnTop(1, 9, 8) && !ColorUniformity.panelOnTop(1, 2, 8));
        ok("selection wraps", ColorUniformity.wrap(0, -1, 4) == 3 && ColorUniformity.wrap(3, 1, 4) == 0 && ColorUniformity.wrap(1, 1, 9) == 2);
    }

    /** a vendor that answers like the live unit and records every call */
    static final class Fake implements UniformityHal {
        final List<String> log = HalTrace.list();
        int[] info = {0, 1, 0, 3, 4, 800, 1023, 0};
        boolean cellOk = true, user;
        int reset = 0, gridValue = 1023;
        boolean[] adjusted = {false, false};
        Keystone.Grid corners = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
        int[] size = {3840, 2160};
        boolean throwAll;

        void t() throws Exception { if (throwAll) throw new IllegalStateException("refused"); }

        @Override public int[] uniformityInfo() throws Exception { t(); log.add("217"); return info; }

        @Override public int[] uniformityCell(int mode, int row, int col) throws Exception {
            t();
            log.add("218 " + mode + " " + row + " " + col);
            return new int[]{0, row, col, 1000, 1001, 1002, 1};
        }

        @Override public boolean uniformityCellSet(int mode, int row, int col, int[] rgb) throws Exception {
            t();
            log.add("219 " + mode + " " + row + " " + col + " " + Arrays.toString(rgb));
            return cellOk;
        }

        @Override public ColorUniformity.Grid uniformityGrid(int mode) throws Exception {
            t();
            log.add("220 " + mode);
            return ColorUniformity.grid(words(liveGrid(mode, ColorUniformity.rows(mode), ColorUniformity.cols(mode), gridValue, user)));
        }

        @Override public boolean uniformityGridSet(int mode, int[][] values) throws Exception {
            t();
            log.add("221 " + mode + " " + values.length);
            return true;
        }

        @Override public int uniformityMode(int mode) throws Exception { t(); log.add("222 " + mode); return 0; }

        @Override public int uniformityReset(int mode, int scope) throws Exception { t(); log.add("223 " + mode + " " + scope); return reset; }

        @Override public boolean[] keystoneAdjusted(int kstMode) throws Exception { t(); log.add("207 " + kstMode); return adjusted; }

        @Override public Keystone.Grid keystoneGet() throws Exception { t(); log.add("16"); return corners; }

        @Override public int[] outputSize() throws Exception { t(); log.add("57"); return size; }
    }

    static void editor() {
        Fake f = new Fake();
        ColorUniformityEditor e = new ColorUniformityEditor(f);
        ok("opens on the live answer: basic, 800..1023, the grid read", e.open() && e.mode == 0 && e.range[1] == 1023
                && f.log.equals(Arrays.asList("217", "220 0")) && !e.hasUserData && e.values.length == 12);
        e.move(-1, -1);
        ok("arrows wrap to the last cell", e.col == 3 && e.row == 2 && e.index() == 11);
        f.log.clear();
        e.openPanel();
        ok("OK reads the range and the cell again", f.log.equals(Arrays.asList("217", "218 0 2 3"))
                && Arrays.equals(e.selected(), new int[]{1000, 1001, 1002}));
        f.log.clear();
        ok("one step down saves the cell at once", e.adjust(ColorUniformity.RED, -1) && e.hasUserData
                && f.log.equals(Arrays.asList("219 0 2 3 [999, 1001, 1002]")));
        f.cellOk = false;
        f.log.clear();
        e.adjust(ColorUniformity.BLUE, 1);
        ok("a refused cell write falls back to the grid", f.log.equals(Arrays.asList("219 0 2 3 [999, 1001, 1003]", "221 0 12")));
        f.cellOk = true;
        e.values[e.index()] = new int[]{1023, 1023, 1023};
        f.log.clear();
        ok("at the top no step and no call", !e.adjust(ColorUniformity.GREEN, 1) && f.log.isEmpty());
        ok("with user data the switch asks first", e.requestMode(1) == ColorUniformityEditor.CONFIRM && e.mode == 0 && f.log.isEmpty());
        ok("the same mode does nothing", e.requestMode(0) == ColorUniformityEditor.SAME);
        e.switchMode(1);
        ok("switch: 222, the new grid, the selection at the top left", f.log.equals(Arrays.asList("222 1", "220 1"))
                && e.mode == 1 && e.col == 0 && e.row == 0 && e.values.length == 108 && !e.hasUserData);
        f.log.clear();
        ok("without user data it switches straight away", e.requestMode(0) == ColorUniformityEditor.SWITCHED && e.mode == 0);
        f.gridValue = 900;
        f.user = true;
        f.log.clear();
        e.resetCurrent();
        ok("reset: 223 scope 0, then the mode read again", f.log.equals(Arrays.asList("223 0 0", "220 0")) && e.hasUserData
                && e.values[0][0] == 900);
        f.reset = -1;
        e.resetCurrent();
        ok("a refused reset shows the defaults with user data (stock)", e.values[0][0] == 1023 && e.hasUserData);
        Fake off = new Fake();
        off.info = new int[]{0, 0, 0, 3, 4, 800, 1023, 0};
        ok("not supported: the editor is refused", !new ColorUniformityEditor(off).open());
        Fake dead = new Fake();
        dead.throwAll = true;
        ok("a vendor that refuses every call: the editor is refused", !new ColorUniformityEditor(dead).open());
        Fake bad = new Fake();
        bad.gridValue = 600;
        ColorUniformityEditor b = new ColorUniformityEditor(bad);
        ok("a grid outside the range opens with the defaults", b.open() && b.values[3][1] == 1023 && !b.hasUserData);
    }

    static void keystone() {
        Fake f = new Fake();
        f.corners.x[1] = 3839;
        f.corners.y[9] = 2159;
        f.corners.x[10] = 3839;
        f.corners.y[10] = 2159;
        ok("207 result false: the corners on the frame = not adjusted",
                !ColorUniformityEditor.keystoneAdjusted(f) && f.log.equals(Arrays.asList("207 0", "16", "57")));
        f.corners.x[0] = 2;                                                // the live unit: top left at x 2, top right 3822
        ok("a moved corner = adjusted", ColorUniformityEditor.keystoneAdjusted(f));
        f.adjusted = new boolean[]{true, false};
        f.log.clear();
        ok("207 result true: its answer, no corner read", !ColorUniformityEditor.keystoneAdjusted(f) && f.log.equals(Arrays.asList("207 0")));
        f.throwAll = true;
        ok("every read refused: not adjusted (stock simpleCatch)", !ColorUniformityEditor.keystoneAdjusted(f));
        ok("the 4K frame checks w - 1 and h - 1", !ColorUniformity.cornersMoved(new int[]{0, 3840, 0, 0, 0, 0, 0, 0, 0, 0, 3840},
                new int[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 2160, 2160}, 3840, 2160));
    }

    static void firmware() {
        GmpfFirmware f = GmpfFirmware.COLOR_UNIFORMITY;
        ok("the hashes with 217..223: X50 v1.2.64 and v1.3.38, TITAN v1.2.99", f.on(GmpfHash.X50) && f.on(GmpfHash.X50_V1338)
                && f.on(GmpfHash.TITAN_V1299) && !f.on(GmpfHash.X50_V1254) && !f.on(GmpfHash.RS30) && !f.on(null));
        for (String m : new String[]{"G0111", "G0100"}) {
            for (String fw : new String[]{"v1.2.64", "v1.3.38", ""}) {
                ok(m + " " + fw + " offers it", Mt9681Features.featuresOf(m, fw).contains(FeatureId.KEYSTONE_COLOR_UNIFORMITY));
            }
            ok(m + " v1.2.54 does not (no 217..223)", !Mt9681Features.featuresOf(m, GmpfHash.X50_V1254_FIRMWARE)
                    .contains(FeatureId.KEYSTONE_COLOR_UNIFORMITY));
        }
        for (String m : new String[]{"H0061", "H0062", "H0063"}) {
            ok(m + " v1.2.99 offers it", Mt9681Features.featuresOf(m, GmpfHash.TITAN_V1299_FIRMWARE).contains(FeatureId.KEYSTONE_COLOR_UNIFORMITY));
        }
        ok("the RS30 never", !Mt9681Features.featuresOf("G0155", "v1.1.42").contains(FeatureId.KEYSTONE_COLOR_UNIFORMITY)
                && !GmpfFirmware.COLOR_UNIFORMITY.offered(GmpfModel.ruleOf("G0155"), "v1.1.42"));
        ok("it is a firmware row, not a dynamic black one", X50FirmwareRows.firmwareOf(FeatureId.KEYSTONE_COLOR_UNIFORMITY) == f
                && !X50FirmwareRows.dynamicBlack(FeatureId.KEYSTONE_COLOR_UNIFORMITY));
        Set<FeatureId> noBlack = new java.util.LinkedHashSet<>(Mt9681Features.featuresOf("G0111", "v1.3.38"));
        noBlack.remove(FeatureId.PICTURE_DYNAMIC_BLACK);
        ok("it does not need the dynamic black", X50FirmwareRows.offered(noBlack, "G0111", "v1.3.38").contains(FeatureId.KEYSTONE_COLOR_UNIFORMITY));
        ok("an opened screen of the X50 and TITAN models", Arrays.asList(Mt9681Features.OPENED).contains(FeatureId.KEYSTONE_COLOR_UNIFORMITY)
                && ModelMenu.of("G0111").has(FeatureId.KEYSTONE_COLOR_UNIFORMITY) && ModelMenu.of("H0063").has(FeatureId.KEYSTONE_COLOR_UNIFORMITY)
                && !ModelMenu.of("G0155").has(FeatureId.KEYSTONE_COLOR_UNIFORMITY));
    }

    /** every colour uniformity call of Gmpf passes its firmware guard before the transact */
    static void guards(File gsi) throws Exception {
        String src = new String(Files.readAllBytes(new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Gmpf.java").toPath()),
                StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("@Override public \\S+ (uniformity\\w*)\\(([^)]*)\\) throws RemoteException \\{\\s*\\n\\s*(\\S+)").matcher(src);
        int n = 0;
        while (m.find()) {
            n++;
            ok("Gmpf." + m.group(1) + " guards first", m.group(3).startsWith("uniformityGuard(\"" + m.group(1) + "\")"));
        }
        ok("seven guarded calls", n == 7);
        ok("the guard names the row and the firmware", src.contains(
                "firmwareGuard(FeatureId.KEYSTONE_COLOR_UNIFORMITY, GmpfFirmware.COLOR_UNIFORMITY, GmpfIface.DISPLAY, what)"));
    }
}
