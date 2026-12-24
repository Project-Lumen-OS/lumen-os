// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.aipq.PictureHold;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.testkit.Check;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The option "Allow lowering brightness at F5.5 and F7" (picture.iris_light, IrisLight; off = stock) on the X50 family
 * adapter, against a fake vendor that runs the aperture chain as a tester's X50 G0111 V1.3.38 did live on 2026-11-30:
 * f/5.5, f/7 and dynamic force the light level 10 without storing it (7 keeps reading the stored level), 6 stores and
 * applies a level at any iris, an open iris puts the stored level on, a picture mode reload runs the chain again.
 * Checks what the light really does (the fake's applied level), the calls, the stored values and the top level of
 * each narrow stop: never above the stock light (this unit's own laser tables, UnitLaserTables). The reader runs on
 * a tester's X50 Ultra tables as its vendor keeps them (fixtures/iris_light/g0111_tester: f/5.5 5, f/7 7 over its five
 * zoom segments); the behaviour runs on a unit whose every zoom segment holds that unit's 1.2x tables (f/5.5 8, f/7 7,
 * the tables the live run of 2026-11-30 drove level by level).
 */
public final class IrisLightTest {
    private static final Check CHECK = new Check("IrisLightTest");

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    static final String X50 = "G0111";
    private static final File TREE = new File(System.getProperty("lumen.gsi", "."));
    private static final File FIXTURES = new File(TREE, "apps/LumenProjector/host/activity/test/fixtures/iris_light");
    /**
     * The tables of both narrow stops of one X50 Ultra in its five zoom segments, its aperture.ini (V1.3.38). They are files of
     * the vendor and not in this repository: without them only what needs no table is checked.
     */
    static final File TESTER = new File(FIXTURES, "g0111_tester");
    /** The live run of 2026-11-30 on that unit: the level 1..10 entries the vendor drove at zoom segment 1.2x. */
    static final File LIVE = new File(FIXTURES, "live_g0111_1130.tsv");

    public static void main(String[] a) throws Exception {
        if (!TESTER.isDirectory()) {
            System.out.println("IrisLightTest: no laser tables of a projector in " + TESTER + ", only the rules without them are checked");
            notOffered("H0063", tmp());
            notOffered(X50, tmp());
            menuRule();
            appStore();
            CHECK.done();
            return;
        }
        unitReader();
        unitRefusals();
        perMilleNames();
        Mt9681FeaturesTest.unitDir = TESTER;
        for (String m : new String[]{"G0111", "G0100", "H0061", "H0062", "H0063", "G0155", "G0115", "G0104", "G0170",
                "G0114", "G0109"}) {
            offered(m);
        }
        caps();
        Mt9681FeaturesTest.unitDir = sameSegments();
        notOffered("G0155", TESTER);
        notOffered("H0063", tmp());
        notOffered(X50, tmp());
        stock(X50);
        option(X50);
        tops(X50);
        modes(X50);
        holds(X50);
        openOrder(X50);
        staleGetter(X50);
        off(X50);
        edges(X50);
        menuRule();
        appStore();
        CHECK.done();
    }

    /** A map store (the app's preferences on a unit) behind both picture options. */
    static Map<String, Integer> store() {
        Map<String, Integer> m = new HashMap<>();
        PictureHold.Store s = new PictureHold.Store() {
            @Override public int get(String key, int none) { return m.getOrDefault(key, none); }

            @Override public boolean put(String key, int v) { m.put(key, v); return true; }
        };
        PictureHolds.use(s);
        IrisLight.use(s);
        return m;
    }

    static void noStore() {
        PictureHolds.use((PictureHold.Store) null);
        IrisLight.use(null);
    }

    /** A rig on {@code m} with the vendor's aperture chain: iris f/4.0, stored and applied level 4. */
    static Mt9681FeaturesTest.Rig rig(String m) {
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, new Rs30RowsTest.FakePicture(), new ProPictureTest.FakePro());
        r.hal.irisChain = true;
        r.hal.iris = 40;
        r.hal.light = 4;
        r.hal.applied = 4;
        r.hal.picMode = r.hal.menu.pictureModes()[0];
        return r;
    }

    static boolean has(List<String> log, String s) {
        for (String l : log) if (l.contains(s)) return true;
        return false;
    }

    static int count(List<String> log, String s) {
        int n = 0;
        for (String l : log) if (l.contains(s)) n++;
        return n;
    }

    /**
     * Offered exactly where the model's stock forces the 10 at both stops, the model reads its units' tables and this
     * unit's tables read (a tester's here, for any model: the reader does not look at the model).
     */
    static void offered(String m) {
        noStore();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m);
        StockLight l = StockLight.of(m);
        boolean want = StockIrisLight.has(m) && l != null && l.narrowIris();
        ok(m + ": the option row " + (want ? "is" : "is not") + " the model's", r.f.implemented()
                .contains(FeatureId.PICTURE_IRIS_LIGHT) == want);
        ok(m + ": this unit's tops (f/5.5 5, f/7 7) exactly where offered", (IrisLight.top(IrisLight.F5_5) == (want ? 5 : 0))
                && (IrisLight.top(IrisLight.F7) == (want ? 7 : 0)) && IrisLight.top(40) == 0 && IrisLight.top(0) == 0);
    }

    /** A new empty folder (a unit without copies). */
    static File tmp() throws java.io.IOException { return Files.createTempDirectory("unit").toFile(); }

    /** A copy of {@code from} (a unit folder) to change in a test. */
    static File copy(File from) throws java.io.IOException {
        File d = tmp();
        for (File f : from.listFiles()) Files.copy(f.toPath(), new File(d, f.getName()).toPath());
        return d;
    }

    /**
     * The behaviour's unit: a tester's aperture.ini with his 1.2x tables (zoom segment 1200, the ones the live run drove)
     * under every zoom segment's name, so its tops are those of that segment alone: f/5.5 8, f/7 7.
     */
    static File sameSegments() throws java.io.IOException {
        File d = copy(TESTER);
        UnitLaserTables.Aperture ap = UnitLaserTables.Aperture.parse(new String(Files.readAllBytes(new File(TESTER,
                UnitLaserTables.APERTURE).toPath()), java.nio.charset.StandardCharsets.UTF_8));
        for (int at : new int[]{3, 4}) {                                  // f/5.5 and f/7 in aperturePerMillCurve
            String from = null;
            for (UnitLaserTables.Aperture.Segment s : ap.segments) if (s.zoom == 1200) from = s.name(at);
            for (UnitLaserTables.Aperture.Segment s : ap.segments) {
                Files.copy(new File(TESTER, from).toPath(), new File(d, s.name(at)).toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return d;
    }

    /**
     * The reader on a tester's X50 Ultra (the files as its vendor keeps them, V1.3.38): five zoom segments, three lumens
     * modes and three table types per stop; the tops over all of them f/5.5 5, f/7 7; per zoom segment the shape is the
     * unit's, not the model's (f/5.5 10, 10, 8, 5, 8 and f/7 7, 10, 7, 10, 8); the 1.2x tables hold, entry for entry,
     * every level the vendor drove in the live run of 2026-11-30.
     */
    static void unitReader() throws Exception {
        UnitLaserTables u = UnitLaserTables.read(TESTER);
        ok("unit: a tester's X50 Ultra tables read", u != null);
        if (u == null) return;
        ok("unit: 5 zoom segments x 3 lumens modes x 3 table types at each stop, modes 0 16 24 " + u.modes(),
                u.at(IrisLight.F5_5).size() == 45 && u.at(IrisLight.F7).size() == 45
                && u.modes().equals(new HashSet<>(Arrays.asList(0, 16, 24))) && u.at(40).isEmpty());
        ok("unit: tops over every zoom segment, mode and type: f/5.5 5, f/7 7", IrisLight.cap(u.at(IrisLight.F5_5)) == 5
                && IrisLight.cap(u.at(IrisLight.F7)) == 7);
        int[] seg55 = new int[5], seg70 = new int[5];
        for (int i = 0; i < 5; i++) {
            seg55[i] = IrisLight.cap(u.at(IrisLight.F5_5).subList(9 * i, 9 * i + 9));
            seg70[i] = IrisLight.cap(u.at(IrisLight.F7).subList(9 * i, 9 * i + 9));
        }
        ok("unit: per zoom segment 1.0x..1.8x f/5.5 10 10 8 5 8, f/7 7 10 7 10 8 " + Arrays.toString(seg55)
                + Arrays.toString(seg70), Arrays.equals(seg55, new int[]{10, 10, 8, 5, 8})
                && Arrays.equals(seg70, new int[]{7, 10, 7, 10, 8}));
        Map<String, int[][]> live = new HashMap<>();                     // "iris mode" -> levels 1..10
        for (String l : Files.readAllLines(LIVE.toPath())) {
            if (l.startsWith("#") || l.trim().isEmpty()) continue;
            String[] f = l.split("\t");
            int[][] t = live.computeIfAbsent(f[1] + " " + f[2], k -> new int[10][]);
            t[Integer.parseInt(f[3]) - 1] = new int[]{Integer.parseInt(f[4]), Integer.parseInt(f[5]), Integer.parseInt(f[6])};
        }
        boolean all = live.size() == 6;
        for (Map.Entry<String, int[][]> e : live.entrySet()) {
            int iris = Integer.parseInt(e.getKey().split(" ")[0]);
            boolean found = false;
            for (int[][] t : u.at(iris).subList(18, 27)) found |= Arrays.deepEquals(t, e.getValue());
            all &= found;
        }
        ok("unit: every live table (2 stops x 3 modes, 60 levels the vendor drove) is a 1.2x table entry for entry", all);
        UnitLaserTables same = UnitLaserTables.read(sameSegments());
        ok("unit: the behaviour's unit (the 1.2x tables everywhere): f/5.5 8, f/7 7", same != null
                && IrisLight.cap(same.at(IrisLight.F5_5)) == 8 && IrisLight.cap(same.at(IrisLight.F7)) == 7);
    }

    /** The red current of level 1 of the first table of a wbElecs file (after the level 0 entry), as group 1. */
    private static final String LEVEL1 = "(\\},\\{\"luminance\":[^,]*,\"electric\":\\{\"s16R\":)";

    /**
     * a unit of the RS30 Flagship line names its tables by the stop's per mille
     * (G0171 a user report: wbElecsEN_LENS_THREE_SEG_iris0LvL0_iris1LvL400.json, zoom segments 0 and 1.35 of its
     * aperture.ini). The reader takes those where the step name is absent, from the same aperture.ini data (segments,
     * per mille curve), never a model check; a missing segment still refuses. Here a tester's 1.2x tables stand in for the
     * contents (f/5.5 8, f/7 7), with the G0171 aperture.ini curves.
     */
    static void perMilleNames() throws Exception {
        File d = tmp();
        String ini = "[APERTURE_TYPE]\napertureType = 3;\n[APERTURE_MODE_INFORMATION]\n"
                + "apertureBasedOnZoomRatioSegNums = 2;\napertureOnZoomRatio_1 = 0;\n"
                + "aperturePerMillCurve =              {1000,  800,    600,    400,    200};\n"
                + "apertureStepIris1CurveZoomSeg_1 =   {37,    13,     9,      6,      1};\n"
                + "apertureStepIris2CurveZoomSeg_1 =   {0,     0,     18,      28,     45};\n"
                + "apertureOnZoomRatio_2 = 1.35;\n"
                + "apertureStepIris1CurveZoomSeg_2 =  {37,    13,     9,       8,      0};\n"
                + "apertureStepIris2CurveZoomSeg_2 =  {0,     0,     18,      25,     45};\n";
        Files.write(new File(d, UnitLaserTables.APERTURE).toPath(), ini.getBytes("UTF-8"));
        File f55 = new File(TESTER, "wbElecsEN_LENS_THREE_SEG_iris0LvL1200_iris1LvL4_iris2LvL25.json");
        File f70 = new File(TESTER, "wbElecsEN_LENS_THREE_SEG_iris0LvL1200_iris1LvL0_iris2LvL27.json");
        for (String zoom : new String[]{"0", "1350"}) {
            Files.copy(f55.toPath(), new File(d, "wbElecsEN_LENS_THREE_SEG_iris0LvL" + zoom + "_iris1LvL400.json").toPath());
            Files.copy(f70.toPath(), new File(d, "wbElecsEN_LENS_THREE_SEG_iris0LvL" + zoom + "_iris1LvL200.json").toPath());
        }
        Files.write(new File(d, UnitLaserTables.DONE).toPath(), new byte[0]);
        UnitLaserTables u = UnitLaserTables.read(d);
        ok("per mille names: read from the aperture.ini segments 0 and 1350", u != null
                && u.at(IrisLight.F5_5).size() == 2 * UnitLaserTables.read(TESTER).at(IrisLight.F5_5).size() / 5);
        ok("per mille names: the tops of those tables (f/5.5 8, f/7 7)", u != null && IrisLight.cap(u.at(IrisLight.F5_5)) == 8
                && IrisLight.cap(u.at(IrisLight.F7)) == 7);
        new File(d, "wbElecsEN_LENS_THREE_SEG_iris0LvL1350_iris1LvL200.json").delete();
        ok("per mille names: a stop missing in one zoom segment still refuses", UnitLaserTables.read(d) == null);
    }

    /** Any gap or another shape: no tables, so the option is not offered (the stock lock). */
    static void unitRefusals() throws Exception {
        ok("refused: no folder, an empty folder", UnitLaserTables.read(null) == null
                && UnitLaserTables.read(new File(tmp(), "none")) == null && UnitLaserTables.read(tmp()) == null);
        File d = copy(TESTER);
        new File(d, UnitLaserTables.DONE).delete();
        ok("refused: a copy without its done mark (the helper did not finish)", UnitLaserTables.read(d) == null);
        d = copy(TESTER);
        new File(d, "wbElecsEN_LENS_THREE_SEG_iris0LvL1500_iris1LvL4_iris2LvL22.json").delete();
        ok("refused: one zoom segment's f/5.5 table missing", UnitLaserTables.read(d) == null);
        d = copy(TESTER);
        new File(d, UnitLaserTables.APERTURE).delete();
        ok("refused: no aperture.ini", UnitLaserTables.read(d) == null);
        d = copy(TESTER);
        Files.write(new File(d, UnitLaserTables.APERTURE).toPath(), "aperturePerMillCurve = {1000, 800, 600, 400, 200};\n"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ok("refused: an aperture.ini without zoom segments", UnitLaserTables.read(d) == null);
        d = copy(TESTER);
        Files.write(new File(d, UnitLaserTables.APERTURE).toPath(), ("aperturePerMillCurve = {1000, 800, 600, 300, 100};\n"
                + "apertureOnZoomRatio_1 = 0;\napertureStepIris1CurveZoomSeg_1 = {34, 14, 8, 4, 0};\n"
                + "apertureStepIris2CurveZoomSeg_1 = {0, 17, 26, 39, 48};\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ok("refused: a curve without the stops' per mille values (400, 200)", UnitLaserTables.read(d) == null);
        d = copy(TESTER);
        for (File f : d.listFiles()) {                                    // the RS30 Ultra Max V1.1.42 names
            String n = f.getName();
            if (n.startsWith("wbElecs")) f.renameTo(new File(d, n.replaceAll("_iris1LvL0_iris2LvL[0-9]+", "_iris1LvL200")
                    .replaceAll("_iris1LvL4_iris2LvL[0-9]+", "_iris1LvL400")));
        }
        // the reader now takes the RS30 Flagship per mille names too (perMilleNames);
        // the option stays off on that line by its model data (StockIrisLight: G0155 / G0169 / G0171 not listed)
        // until a live vendor log shows it drives these files. a tester's X50 renamed this way therefore reads.
        ok("per mille names read; the RS30 Flagship models stay without the option (model data)",
                UnitLaserTables.read(d) != null && !StockIrisLight.has("G0155") && !StockIrisLight.has("G0171")
                        && !StockIrisLight.has("G0169"));
        d = copy(TESTER);
        Files.write(new File(d, UnitLaserTables.OTA).toPath(), "[{\"key\": \"EN_LENS_FIVE_SEG+EN_LUMENS_MOVIE\"}]"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ok("read: an OTA current for the FIVE_SEG lens only (TITAN Noir Max) does not touch the narrow stops",
                UnitLaserTables.read(d) != null);
        Files.write(new File(d, UnitLaserTables.OTA).toPath(), "[{\"key\": \"EN_LENS_THREE_SEG+EN_LUMENS_MOVIE\"}]"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ok("refused: an OTA current for the THREE_SEG lens (it would replace a table entry)", UnitLaserTables.read(d) == null);
        String f12 = "wbElecsEN_LENS_THREE_SEG_iris0LvL1200_iris1LvL0_iris2LvL27.json";
        String json = new String(Files.readAllBytes(new File(TESTER, f12).toPath()), java.nio.charset.StandardCharsets.UTF_8);
        String[][] bad = {
            {"a table of 10 entries", json.replaceFirst("\\[\\{\"luminance\":[^}]*\\}[^}]*\\},", "[")},
            {"a table of 12 entries", json.replaceFirst("\\[(\\{\"luminance\":[^}]*\\}[^}]*\\}),", "[$1,$1,")},
            {"a zero current at level 1", json.replaceFirst(LEVEL1 + "([0-9]+,\"s16G\":)[0-9]+", "$1$20")},
            {"a current as text at level 1", json.replaceFirst(LEVEL1 + "([0-9]+,\"s16G\":[0-9]+,\"s16B\":)[0-9]+",
                    "$1$2\"9\"")},
            {"a second red laser current at level 1", json.replaceFirst(LEVEL1 + "([0-9]+,\"s16G\":[0-9]+,\"s16B\":[0-9]+,"
                    + "\"s16C\":0,\"s16R_2nd\":)0", "$1$2120")},
            {"a cyan current at level 1", json.replaceFirst(LEVEL1 + "([0-9]+,\"s16G\":[0-9]+,\"s16B\":[0-9]+,\"s16C\":)0",
                    "$1$27")},
            {"no electricTablesMap", json.replace("electricTablesMap", "otherMap")},
            {"not JSON", json.substring(0, json.length() / 2)},
            {"another lumens mode set", json.replaceFirst("\"16\":", "\"17\":")},
        };
        for (String[] b : bad) {
            d = copy(TESTER);
            Files.write(new File(d, f12).toPath(), b[1].getBytes(java.nio.charset.StandardCharsets.UTF_8));
            ok("refused: " + b[0], !b[1].equals(json) && UnitLaserTables.read(d) == null);
        }
        d = copy(TESTER);
        char[] pad = new char[1 << 20];
        Arrays.fill(pad, ' ');
        Files.write(new File(d, f12).toPath(), (json + new String(pad)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ok("refused: a table file above 1 MiB (still valid JSON)", UnitLaserTables.read(d) == null);
        d = copy(TESTER);                                                  // level 1 above the 10: the read is fine,
        Files.write(new File(d, f12).toPath(), json.replaceFirst(LEVEL1 + "[0-9]+", "$1999")   // level 1 red 999 (its 10: 981)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));             // but no level stays at or below it
        UnitLaserTables top0 = UnitLaserTables.read(d);
        ok("a table whose level 1 is above its 10: read, no top at f/7, the unit offers nothing", top0 != null
                && IrisLight.cap(top0.at(IrisLight.F7)) == 0);
        Mt9681FeaturesTest.unitDir = d;
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(X50);
        ok("a unit with no level at or below the stock light at f/7: no option row, no top", !r.f.implemented()
                .contains(FeatureId.PICTURE_IRIS_LIGHT) && IrisLight.top(IrisLight.F5_5) == 0 && IrisLight.top(IrisLight.F7) == 0);
    }

    /**
     * The cap rule on a tester's tables: the highest level whose red, green and blue are all at or below the level 10
     * entry of its table, every level under it too, in every table of the stop; synthetic shapes.
     */
    static void caps() {
        UnitLaserTables u = UnitLaserTables.read(TESTER);
        List<int[][]> t55 = u.at(IrisLight.F5_5), t70 = u.at(IrisLight.F7);
        for (List<int[][]> ts : Arrays.asList(t55, t70)) {
            int c = IrisLight.cap(ts);
            boolean under = true, above = false;
            for (int[][] t : ts) {
                for (int lv = 1; lv <= c; lv++) for (int k = 0; k < 3; k++) under &= t[lv - 1][k] <= t[9][k];
                for (int k = 0; k < 3; k++) above |= t[c][k] > t[9][k];
            }
            ok("a tester's unit: every level 1.." + c + " at or below the stock 10 on R, G and B, level " + (c + 1)
                    + " above it in some table", under && above);
        }
        int[][] up = new int[10][3];
        for (int lv = 1; lv <= 10; lv++) up[lv - 1] = new int[]{lv * 90, lv * 80, lv * 70};
        ok("a table rising to its 10: the cap is 10", IrisLight.cap(Collections.singletonList(up)) == 10);
        for (int k = 0; k < 3; k++) {                       // level 4 above the 10 on one laser: 5..9 are not reachable
            int[][] gap = new int[10][3];
            for (int lv = 1; lv <= 10; lv++) gap[lv - 1] = up[lv - 1].clone();
            gap[3][k] = 1000;
            ok("level 4 above the 10 on laser " + "RGB".charAt(k) + " alone: the cap is 3",
                    IrisLight.cap(Collections.singletonList(gap)) == 3 && IrisLight.cap(Arrays.asList(up, gap)) == 3);
        }
        ok("no table: no cap (0)", IrisLight.cap(Collections.emptyList()) == 0 && IrisLight.cap(null) == 0);
    }

    /**
     * The stock lock stays and the option row is refused on {@code m} with the unit's copies in {@code unit}: a model
     * whose units' tables are not read (G0155), or a unit whose tables cannot be read (an empty folder).
     */
    static void notOffered(String m, File unit) throws Exception {
        store();
        File was = Mt9681FeaturesTest.unitDir;
        Mt9681FeaturesTest.unitDir = unit;
        Mt9681FeaturesTest.Rig r = rig(m);
        Mt9681FeaturesTest.unitDir = was;
        r.hal.log.clear();
        ok(m + ": the option refused, nothing sent", r.set(FeatureId.PICTURE_IRIS_LIGHT, "on").kind == ResultKind.REFUSED
                && !has(r.hal.log, "setDlpLumensLevel") && r.read().get(FeatureId.PICTURE_IRIS_LIGHT) == null);
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": the light level at f/5.5 refused as stock, the vendor's 10 stays", r.set(FeatureId.LAMP, "6").kind
                == ResultKind.REFUSED && r.hal.applied == 10 && r.read().top(FeatureId.LAMP) == null);
        noStore();
    }

    /** Option off (the default): the stock calls only, the light level refused at f/5.5, the vendor's 10 stays. */
    static void stock(String m) throws Exception {
        store();
        Mt9681FeaturesTest.Rig r = rig(m);
        ok(m + ": the option reads off by default", "off".equals(r.read().get(FeatureId.PICTURE_IRIS_LIGHT)));
        r.hal.log.clear();
        Result sent = r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": off: the iris to f/5.5 is the stock send alone " + r.hal.log, sent.kind == ResultKind.DONE
                && r.hal.log.subList(0, 3).equals(Arrays.asList("getPictureMode(0)", "SetIrisLevel(55)", "GetIrisLevel()"))
                && !has(r.hal.log, "setDlpLumensLevel"));
        ok(m + ": off: the vendor's forced 10 stays", r.hal.applied == 10 && r.hal.light == 4);
        r.hal.log.clear();
        Result x = r.set(FeatureId.LAMP, "6");
        ok(m + ": off: the light level is refused at f/5.5, nothing sent", x.kind == ResultKind.REFUSED
                && !has(r.hal.log, "setDlpLumensLevel") && r.hal.applied == 10);
        MenuState s = r.read();
        ok(m + ": off: the row reads the stored level, no top", "4".equals(s.get(FeatureId.LAMP)) && s.top(FeatureId.LAMP) == null);
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f4");
        ok(m + ": off: back at f/4.0 the stock send alone, the stored level on " + r.hal.log, r.hal.log.subList(0, 3)
                .equals(Arrays.asList("getPictureMode(0)", "SetIrisLevel(40)", "GetIrisLevel()"))
                && !has(r.hal.log, "setDlpLumensLevel") && r.hal.applied == 4);
        ok(m + ": off: a hold check does nothing", IrisLight.check(r.hal, false) == PictureHold.SKIPPED);
        noStore();
    }

    /** Option on: the narrow level sent after the vendor's 10, kept, the open level put back when the iris opens. */
    static void option(String m) throws Exception {
        Map<String, Integer> st = store();
        Mt9681FeaturesTest.Rig r = rig(m);
        r.hal.log.clear();
        ok(m + ": on: stored, read back on, nothing sent at f/4.0 without a narrow level", r.set(FeatureId.PICTURE_IRIS_LIGHT,
                "on").kind == ResultKind.DONE && Integer.valueOf(1).equals(st.get(IrisLight.OPTION))
                && "on".equals(r.read().get(FeatureId.PICTURE_IRIS_LIGHT)) && !has(r.hal.log, "setDlpLumensLevel"));
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": on, no narrow level yet: the vendor's 10 stays (stock), the open level kept", r.hal.applied == 10
                && !has(r.hal.log, "setDlpLumensLevel") && Integer.valueOf(4).equals(st.get(IrisLight.OPEN)));
        MenuState s = r.read();
        ok(m + ": on, no narrow level yet: the row at its top 8 (the stock light), not the stored 4 " + s,
                "8".equals(s.get(FeatureId.LAMP)) && Integer.valueOf(8).equals(s.top(FeatureId.LAMP))
                && "f5_5".equals(s.get(FeatureId.PICTURE_IRIS)));
        r.hal.log.clear();
        Result x = r.set(FeatureId.LAMP, "6");
        ok(m + ": on: the light level 6 at f/5.5 is sent with the stock setter and read back", x.kind == ResultKind.DONE
                && has(r.hal.log, "setDlpLumensLevel(6)") && r.hal.applied == 6 && r.hal.light == 6);
        ok(m + ": on: 6 kept as the narrow level, the open level stays 4", Integer.valueOf(6).equals(st.get(IrisLight.NARROW))
                && Integer.valueOf(4).equals(st.get(IrisLight.OPEN)));
        ok(m + ": on: the row shows 6", "6".equals(r.read().get(FeatureId.LAMP)));
        r.hal.lightTakes = false;                                 // the vendor does not take a 5
        ok(m + ": on: a level the vendor does not take is not done and not kept", r.set(FeatureId.LAMP, "5").kind
                != ResultKind.DONE && Integer.valueOf(6).equals(st.get(IrisLight.NARROW)) && r.hal.applied == 6);
        r.hal.lightTakes = true;
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f7");
        List<String> l = r.hal.log;
        ok(m + ": on: f/5.5 to f/7: the iris, then the narrow level after the vendor's 10 " + l, r.hal.applied == 6
                && l.indexOf("SetIrisLevel(70)") >= 0 && l.indexOf("setDlpLumensLevel(6)") > l.indexOf("SetIrisLevel(70)"));
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f4");
        ok(m + ": on: back at f/4.0 the open level 4 put back (sent before the iris opens), read back, forgotten",
                r.hal.applied == 4 && r.hal.light == 4 && has(r.hal.log, "setDlpLumensLevel(4)")
                && Integer.valueOf(0).equals(st.get(IrisLight.OPEN)));
        ok(m + ": on: at f/4.0 the full range (no top)", r.read().top(FeatureId.LAMP) == null);
        r.hal.light = 5;                                          // the user's open level moves at f/4.0
        r.hal.applied = 5;
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": on: f/4.0 to f/5.5 again: the open level 5 kept fresh, the narrow 6 on the light", r.hal.applied == 6
                && Integer.valueOf(5).equals(st.get(IrisLight.OPEN)));
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f3");
        ok(m + ": on: f/5.5 to f/3.0: 5 back", r.hal.applied == 5 && r.hal.light == 5);
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f2");
        ok(m + ": on: f/3.0 to f/2.0: open to open, no light write", !has(r.hal.log, "setDlpLumensLevel") && r.hal.applied == 5);
        // the open level could not be put back (the vendor did not take it), then the user moves it at the open iris:
        // the next narrow stop keeps the new open level, not the old one
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        r.hal.lightTakes = false;
        r.set(FeatureId.PICTURE_IRIS, "f4");
        ok(m + ": on: an open level the vendor did not take stays kept", Integer.valueOf(5).equals(st.get(IrisLight.OPEN))
                && r.hal.applied == 6);
        r.hal.lightTakes = true;
        r.set(FeatureId.LAMP, "7");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": on: into f/5.5 the open level 7 the user set replaces the old 5", Integer.valueOf(7).equals(st.get(IrisLight.OPEN))
                && r.hal.applied == 6);
        r.set(FeatureId.PICTURE_IRIS, "f4");
        ok(m + ": on: back at f/4.0 the 7", r.hal.applied == 7 && r.hal.light == 7);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        noStore();
    }

    /** Never above the stock light: the top of each stop on the row, a level above it lowered, a kept one too. */
    static void tops(String m) throws Exception {
        Map<String, Integer> st = store();
        Mt9681FeaturesTest.Rig r = rig(m);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.PICTURE_IRIS, "f7");
        ok(m + ": top: f/7 offers 1..7", Integer.valueOf(7).equals(r.read().top(FeatureId.LAMP)) && IrisLight.top(IrisLight.F7) == 7);
        r.hal.log.clear();
        Result x = r.set(FeatureId.LAMP, "9");
        ok(m + ": top: 9 asked at f/7 goes on as its top 7, kept as 7 " + r.hal.log, x.kind == ResultKind.DONE
                && r.hal.applied == 7 && !has(r.hal.log, "setDlpLumensLevel(9)") && Integer.valueOf(7).equals(st.get(IrisLight.NARROW)));
        ok(m + ": top: 10 asked at f/7 never reaches the laser", r.set(FeatureId.LAMP, "10").kind == ResultKind.DONE
                && r.hal.applied == 7 && !has(r.hal.log, "setDlpLumensLevel(10)"));
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": top: f/5.5 offers 1..8, the kept 7 on", Integer.valueOf(8).equals(r.read().top(FeatureId.LAMP))
                && r.hal.applied == 7);
        r.set(FeatureId.LAMP, "8");
        ok(m + ": top: 8 at f/5.5 sent and kept", r.hal.applied == 8 && Integer.valueOf(8).equals(st.get(IrisLight.NARROW)));
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f7");
        ok(m + ": top: the kept 8 into f/7 goes on as 7, the row shows 7 " + r.hal.log, r.hal.applied == 7
                && has(r.hal.log, "setDlpLumensLevel(7)") && !has(r.hal.log, "setDlpLumensLevel(8)")
                && "7".equals(r.read().get(FeatureId.LAMP)));
        r.hal.reload();
        r.hal.log.clear();
        ok(m + ": top: a hold check at f/7 sends the 7, not the kept 8", IrisLight.check(r.hal, StockLight.boost(m))
                == PictureHold.WRITTEN && r.hal.applied == 7 && !has(r.hal.log, "setDlpLumensLevel(8)"));
        st.put(IrisLight.NARROW, 10);                             // a level an older build kept
        r.hal.log.clear();
        IrisLight.check(r.hal, StockLight.boost(m));
        ok(m + ": top: a kept 10 (older build) goes on as 7 at f/7, shown as 7", r.hal.applied == 7
                && "7".equals(r.read().get(FeatureId.LAMP)) && !has(r.hal.log, "setDlpLumensLevel(10)"));
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": top: and as 8 at f/5.5", r.hal.applied == 8 && "8".equals(r.read().get(FeatureId.LAMP)));
        st.put(IrisLight.NARROW, 0);
        r.set(FeatureId.PICTURE_IRIS, "f7");
        ok(m + ": top: no level kept: the row at f/7 shows its top 7, the vendor's 10 stays", "7".equals(r.read()
                .get(FeatureId.LAMP)) && r.hal.applied == 10);
        r.set(FeatureId.PICTURE_IRIS, "f4");
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        noStore();
    }

    /**
     * Only in a picture mode whose lumens mode (StockIrisLight.lumensMode, stock_lumens_mode.tsv) has tables on the unit
     * (0, 16, 24): in the PC mode 6 (lumens mode 15, no table) and in a user mode the data does not name, the vendor's
     * 10 stays.
     */
    static void modes(String m) throws Exception {
        Map<String, Integer> st = store();
        Mt9681FeaturesTest.Rig r = rig(m);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.PICTURE_IRIS, "f7");
        r.set(FeatureId.LAMP, "5");
        ok(m + ": modes: 5 at f/7 in the AI mode (lumens mode 0, read)", r.hal.applied == 5
                && StockIrisLight.lumensMode(m, 10) == 0 && StockIrisLight.lumensMode(m, 29) == 16
                && StockIrisLight.lumensMode(m, 38) == 24);
        Set<Integer> tabled = new HashSet<>(Arrays.asList(0, 16, 24));
        boolean menuModes = true;
        for (int pic : r.hal.menu.pictureModes()) menuModes &= tabled.contains(StockIrisLight.lumensMode(m, pic)) == (pic != 25);
        ok(m + ": modes: every picture mode of the X50 menu but office has its lumens mode's tables on the unit", menuModes
                && r.hal.menu.pictureModes().length >= 9);
        ok(m + ": modes: performance 5 and PC 6 in lumens mode 15, office 25 in 12 (no tables), a user mode in none",
                StockIrisLight.lumensMode(m, 5) == 15 && StockIrisLight.lumensMode(m, 6) == 15
                && StockIrisLight.lumensMode(m, 25) == 12 && StockIrisLight.lumensMode(m, 100) == -1
                && StockIrisLight.lumensMode("G0155", 10) == -1);
        for (String titan : new String[]{"H0061", "H0062", "H0063"}) {
            // TITAN Movie (29): its settings_default row has no value, the vendor uses lumens mode 16 there (a user report:
            // "GetDispLumensMode result=16" in picture mode 29 on a TITAN Noir), so the option frees the light in Movie
            ok(titan + ": Movie 29 is lumens mode 16 (tables on the unit), not held", StockIrisLight.lumensMode(titan, 29) == 16
                    && StockIrisLight.lumensMode(titan, 35) == 0 && StockIrisLight.lumensMode(titan, 2) == 16);
        }
        lumensModes();
        for (int pic : new int[]{6, 100}) {
            r.hal.picMode = pic;
            r.hal.reload();
            r.hal.log.clear();
            ok(m + ": modes: picture mode " + pic + ": a hold check sends nothing, the vendor's 10 stays",
                    IrisLight.check(r.hal, StockLight.boost(m)) == PictureHold.SKIPPED && r.hal.applied == 10
                    && !has(r.hal.log, "setDlpLumensLevel"));
            MenuState s = r.read();
            ok(m + ": modes: picture mode " + pic + ": no top, the row held as stock " + s, s.top(FeatureId.LAMP) == null
                    && r.set(FeatureId.LAMP, "3").kind == ResultKind.REFUSED && r.hal.applied == 10);
            r.set(FeatureId.PICTURE_IRIS, "f5_5");
            ok(m + ": modes: picture mode " + pic + ": into f/5.5 the vendor's 10 stays", r.hal.applied == 10
                    && Integer.valueOf(5).equals(st.get(IrisLight.NARROW)));
            r.set(FeatureId.PICTURE_IRIS, "f7");
        }
        r.hal.picMode = 38;
        r.hal.reload();
        ok(m + ": modes: back in ISF day (lumens mode 24, read) the check sends the 5 again",
                IrisLight.check(r.hal, StockLight.boost(m)) == PictureHold.WRITTEN && r.hal.applied == 5
                && Integer.valueOf(7).equals(r.read().top(FeatureId.LAMP)));
        r.set(FeatureId.PICTURE_IRIS, "f4");
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        noStore();
    }

    /**
     * StockIrisLight.lumensMode against the data it is generated from: every picture mode of every row of
     * devices/_menu/stock_lumens_mode.tsv of an offered model has that row's lumens mode, no other picture mode has one.
     */
    static void lumensModes() throws Exception {
        Map<String, Set<Integer>> named = new HashMap<>();
        int rows = 0;
        boolean right = true;
        StringBuilder wrong = new StringBuilder();
        for (String l : Files.readAllLines(new File(TREE, "devices/_menu/stock_lumens_mode.tsv").toPath())) {
            if (l.startsWith("#") || l.trim().isEmpty()) continue;
            String[] f = l.split("\t");
            int want = StockIrisLight.has(f[0]) ? Integer.parseInt(f[1]) : -1;
            for (String p : f[2].split(",")) {
                int pic = Integer.parseInt(p.trim());
                named.computeIfAbsent(f[0], k -> new HashSet<>()).add(pic);
                if (StockIrisLight.lumensMode(f[0], pic) != want) {
                    right = false;
                    wrong.append(' ').append(f[0]).append(':').append(pic);
                }
            }
            rows++;
        }
        ok("modes: every picture mode of stock_lumens_mode.tsv has its row's lumens mode" + wrong, right && rows >= 25
                && named.keySet().containsAll(Arrays.asList(X50, "G0100", "H0061", "H0062", "H0063")));
        boolean extra = false;
        for (Map.Entry<String, Set<Integer>> e : named.entrySet()) {
            for (int pic = -1; pic <= 255; pic++) {
                extra |= StockIrisLight.lumensMode(e.getKey(), pic) >= 0 && !e.getValue().contains(pic);
            }
        }
        ok("modes: no picture mode outside stock_lumens_mode.tsv has a lumens mode", !extra);
    }

    /** The vendor's reloads: each trigger's checks send the narrow level again (no read shows the forced 10). */
    static void holds(String m) throws Exception {
        Map<String, Integer> st = store();
        Mt9681FeaturesTest.Rig r = rig(m);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        r.set(FeatureId.LAMP, "6");
        ok(m + ": hold: holding with a narrow level", IrisLight.holding() && PictureChecks.holding());
        List<Long> later = new ArrayList<>();
        PictureChecks.onTvEvent(5, "picturemode:39", later::add);
        ok(m + ": hold: a picture mode event schedules the checks", later.equals(Arrays.asList(300L, 1500L)));
        later.clear();
        PictureChecks.onTvEvent(0, "status:3", later::add);
        PictureChecks.screenOn(later::add);
        ok(m + ": hold: a stable signal and the screen on too", later.size() == 4);
        later.clear();
        PictureChecks.onTvEvent(0, "status:1", later::add);
        PictureChecks.onTvEvent(5, null, later::add);
        ok(m + ": hold: other events are no triggers", later.isEmpty());
        r.hal.reload();                                           // the vendor's picture mode callback: 10 again
        ok(m + ": hold: the vendor's reload forced 10 while 7 still reads 6", r.hal.applied == 10 && r.hal.light == 6);
        r.hal.log.clear();
        ok(m + ": hold: the check reads the iris, sends 6 again and reads it back " + r.hal.log, IrisLight.check(r.hal,
                StockLight.boost(m)) == PictureHold.WRITTEN && r.hal.applied == 6 && "GetIrisLevel()".equals(r.hal.log.get(0))
                && count(r.hal.log, "setDlpLumensLevel(6)") == 1
                && r.hal.log.lastIndexOf("getDlpLumensLevel()") > r.hal.log.indexOf("setDlpLumensLevel(6)"));
        r.hal.log.clear();
        ok(m + ": hold: a check with the light already right sends again (it cannot know)", IrisLight.check(r.hal,
                StockLight.boost(m)) == PictureHold.WRITTEN && count(r.hal.log, "setDlpLumensLevel(6)") == 1);
        r.hal.lightTakes = false;
        r.hal.light = 9;
        ok(m + ": hold: a vendor that does not take the level reads back as failed", IrisLight.check(r.hal,
                StockLight.boost(m)) == PictureHold.FAILED);
        r.hal.lightTakes = true;
        r.hal.light = 6;
        r.set(FeatureId.PICTURE_IRIS, "dynamic");
        r.hal.log.clear();
        ok(m + ": hold: dynamic stays the vendor's: no check write, the light row refused",
                IrisLight.check(r.hal, false) == PictureHold.SKIPPED && !has(r.hal.log, "setDlpLumensLevel")
                && r.set(FeatureId.LAMP, "6").kind == ResultKind.REFUSED && r.hal.applied == 10);
        MenuState dyn = r.read();
        ok(m + ": hold: dynamic with the option on: the row reads the stored 6, no top " + dyn,
                "6".equals(dyn.get(FeatureId.LAMP)) && dyn.top(FeatureId.LAMP) == null);
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f4");
        ok(m + ": hold: dynamic to f/4.0: the open level 4 back", r.hal.applied == 4 && r.hal.light == 4);
        ok(m + ": hold: at f/4.0 a check does nothing", IrisLight.check(r.hal, false) == PictureHold.SKIPPED);
        r.set(FeatureId.PICTURE_IRIS, "f7");
        ok(m + ": hold: into f/7 the narrow 6 sent after the vendor's 10", r.hal.applied == 6
                && Integer.valueOf(6).equals(st.get(IrisLight.NARROW)));
        if (StockLight.boost(m)) {
            r.hal.lensDisp = 1;                                   // Boost on: the stock setter sends no level then
            r.hal.log.clear();
            ok(m + ": hold: under Boost no level is sent", IrisLight.check(r.hal, true) == PictureHold.FAILED
                    && !has(r.hal.log, "setDlpLumensLevel"));
            r.hal.lensDisp = 0;
        }
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        noStore();
    }

    /**
     * an earlier change (X50 Ultra beta 27, a tester: flashes only when the level at F2..F4 is below 5 and F5.5 / F7 has
     * another level): opening the iris from f/5.5 with a narrow level above the open one must never run the light above
     * the open level at the open iris. The vendor puts its STORED level on when the iris opens, and that is the narrow
     * level the light row stored; so the open level goes to the store first (at the narrow stop), then the iris opens.
     * The other way round (open level above the narrow one) needs no extra write: the light only goes up.
     */
    static void openOrder(String m) throws Exception {
        Map<String, Integer> st = store();
        Mt9681FeaturesTest.Rig r = rig(m);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.LAMP, "3");                               // the open level, below the f/5.5 top
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        r.set(FeatureId.LAMP, "5");                               // the narrow level, above the open one
        ok(m + ": order: at f/5.5 the narrow 5 runs, the open 3 kept", r.hal.applied == 5 && r.hal.iris == 55
                && Integer.valueOf(3).equals(st.get(IrisLight.OPEN)) && Integer.valueOf(5).equals(st.get(IrisLight.NARROW)));
        r.hal.lightTrace.clear();
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f4");
        int maxOpen = 0;
        StringBuilder t = new StringBuilder();
        for (int[] e : r.hal.lightTrace) {
            t.append(e[0]).append(':').append(e[1]).append(' ');
            if (IrisLight.open(e[0])) maxOpen = Math.max(maxOpen, e[1]);
        }
        ok(m + ": order: f/5.5 -> f/4.0 never runs the light above the open 3 at the open iris (" + t + ")",
                maxOpen == 3 && r.hal.applied == 3 && r.hal.light == 3 && r.hal.iris == 40);
        ok(m + ": order: the open level went to the store before the iris opened " + r.hal.log,
                r.hal.log.indexOf("setDlpLumensLevel(3)") >= 0
                        && r.hal.log.indexOf("setDlpLumensLevel(3)") < r.hal.log.indexOf("SetIrisLevel(40)")
                        && count(r.hal.log, "setDlpLumensLevel(") == 1);
        ok(m + ": order: the user's narrow 5 is still kept, the open level forgotten as put back",
                Integer.valueOf(5).equals(st.get(IrisLight.NARROW)) && st.getOrDefault(IrisLight.OPEN, 0) == 0);
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": order: back into f/5.5 the narrow 5 again", r.hal.applied == 5);
        r.set(FeatureId.PICTURE_IRIS, "f7");
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": order: narrow to narrow writes no open level first", count(r.hal.log, "setDlpLumensLevel(3)") == 0);
        // the other way round: an open level above the narrow one, the light only goes up when the iris opens
        r.set(FeatureId.PICTURE_IRIS, "f4");
        r.set(FeatureId.LAMP, "7");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        r.hal.lightTrace.clear();
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS, "f4");
        int max = 0;
        for (int[] e : r.hal.lightTrace) if (IrisLight.open(e[0])) max = Math.max(max, e[1]);
        ok(m + ": order: open 7 above narrow 5: no write before the iris, light up to 7 " + r.hal.log,
                max == 7 && r.hal.applied == 7 && r.hal.log.indexOf("SetIrisLevel(40)") < r.hal.log.indexOf("setDlpLumensLevel(7)")
                        && count(r.hal.log, "setDlpLumensLevel(") == 1);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        noStore();
    }

    /**
     * The live finding (X50 G0111, 2026-11-30 15:04:48): after a picture mode change the vendor drove the laser at 10
     * again while 7 still read 6. A hold that reads first would see its own 6 and do nothing; the triggers' checks send 6
     * whatever 7 says. The same after the user's own iris change, where the vendor's own threads apply the light once
     * more after the aperture moved.
     */
    static void staleGetter(String m) throws Exception {
        store();
        Mt9681FeaturesTest.Rig r = rig(m);
        List<Long> later = new ArrayList<>();
        PictureChecks.checks(later::add);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        later.clear();
        r.set(FeatureId.LAMP, "6");
        ok(m + ": stale: the light row itself schedules no check", later.isEmpty() && r.hal.applied == 6);
        r.hal.reload();                                           // picture mode 39: 6 stored, then the aperture's 10
        r.hal.log.clear();
        ok(m + ": stale: 7 reads 6 while the laser runs at 10 (live 15:04:49)", r.hal.lightLevel() == 6
                && r.hal.applied == 10);
        PictureChecks.onTvEvent(5, "picturemode:39", later::add);
        for (long ms : later) IrisLight.check(r.hal, StockLight.boost(m));
        ok(m + ": stale: the picture mode event's checks send 6 although 7 said 6 " + r.hal.log, later.size() == 2
                && count(r.hal.log, "setDlpLumensLevel(6)") == 2 && r.hal.applied == 6 && r.hal.light == 6);
        later.clear();
        r.set(FeatureId.PICTURE_IRIS, "f7");
        ok(m + ": stale: the iris to f/7 schedules the checks after the vendor's chain",
                later.equals(Arrays.asList(300L, 1500L)) && r.hal.applied == 6);
        r.hal.applied = 10;                                       // a late vendor setter drives the 10 once more
        r.hal.log.clear();
        for (long ms : later) IrisLight.check(r.hal, StockLight.boost(m));
        ok(m + ": stale: the iris checks send 6 again, 7 read 6 all along",
                count(r.hal.log, "setDlpLumensLevel(6)") == 2 && r.hal.applied == 6);
        later.clear();
        r.set(FeatureId.PICTURE_IRIS, "f4");
        ok(m + ": stale: an open iris schedules nothing (the vendor puts the stored level on)", later.isEmpty());
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": stale: option off: the iris schedules nothing, the vendor's 10 stays", later.isEmpty()
                && r.hal.applied == 10);
        r.set(FeatureId.PICTURE_IRIS, "f4");
        PictureChecks.checks(null);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        ok(m + ": stale: no app checks installed: nothing scheduled, nothing thrown",
                later.isEmpty() && r.hal.applied == 6);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        noStore();
    }

    /** Off again: the open level back in the store and the iris sent again, so the vendor forces its 10 (stock). */
    static void off(String m) throws Exception {
        Map<String, Integer> st = store();
        Mt9681FeaturesTest.Rig r = rig(m);
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        r.set(FeatureId.LAMP, "6");
        r.hal.log.clear();
        ok(m + ": off at f/5.5: stored off", r.set(FeatureId.PICTURE_IRIS_LIGHT, "off").kind == ResultKind.DONE
                && Integer.valueOf(0).equals(st.get(IrisLight.OPTION)));
        List<String> l = r.hal.log;
        ok(m + ": off at f/5.5: the open level 4 stored again, then the iris sent again, the vendor's 10 on " + l,
                r.hal.light == 4 && r.hal.applied == 10 && l.indexOf("setDlpLumensLevel(4)") >= 0
                && l.lastIndexOf("SetIrisLevel(55)") > l.indexOf("setDlpLumensLevel(4)"));
        ok(m + ": off: the narrow level is remembered, nothing held", Integer.valueOf(6).equals(st.get(IrisLight.NARROW))
                && !IrisLight.holding() && Integer.valueOf(0).equals(st.get(IrisLight.OPEN)));
        ok(m + ": off: the light row refused again, no top", r.set(FeatureId.LAMP, "6").kind == ResultKind.REFUSED
                && r.read().top(FeatureId.LAMP) == null);
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        ok(m + ": on again at f/5.5: the remembered 6 on the light at once, the open 4 kept", r.hal.applied == 6
                && Integer.valueOf(4).equals(st.get(IrisLight.OPEN)));
        r.set(FeatureId.PICTURE_IRIS, "f4");
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        ok(m + ": off at f/4.0: no write at all", !has(r.hal.log, "setDlpLumensLevel") && !has(r.hal.log, "SetIrisLevel")
                && r.hal.applied == 4);
        // the same level at the narrow and the open iris: off at f/5.5 still sends the iris again (10 as stock)
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        r.set(FeatureId.LAMP, "4");
        r.hal.log.clear();
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "off");
        ok(m + ": off at f/5.5 with the narrow level = the open one: the iris sent again, 10 on", r.hal.applied == 10
                && has(r.hal.log, "SetIrisLevel(55)") && !has(r.hal.log, "setDlpLumensLevel"));
        noStore();
    }

    /** No store, a store that does not take a value, a store that keeps the option but no level. */
    static void edges(String m) throws Exception {
        noStore();
        Mt9681FeaturesTest.Rig r = rig(m);
        ok(m + ": no store: the option reads off and does not take a value", "off".equals(r.read().get(FeatureId.PICTURE_IRIS_LIGHT))
                && r.set(FeatureId.PICTURE_IRIS_LIGHT, "on").kind != ResultKind.DONE);
        Map<String, Integer> m2 = new HashMap<>();
        IrisLight.use(new PictureHold.Store() {                  // takes the option, drops every level
            @Override public int get(String key, int none) { return m2.getOrDefault(key, none); }

            @Override public boolean put(String key, int v) {
                if (IrisLight.OPTION.equals(key)) m2.put(key, v);
                return true;
            }
        });
        r.set(FeatureId.PICTURE_IRIS_LIGHT, "on");
        r.set(FeatureId.PICTURE_IRIS, "f5_5");
        Result x = r.set(FeatureId.LAMP, "6");
        ok(m + ": a store that drops levels: the level is sent but not kept, nothing held", x.kind == ResultKind.DONE
                && r.hal.applied == 6 && !IrisLight.holding() && !m2.containsKey(IrisLight.NARROW));
        r.set(FeatureId.PICTURE_IRIS, "f4");
        noStore();
    }

    /**
     * The app gives IrisLight the same store as the contrast option (PictureHoldStore, numbers), and installs the hold
     * checks the iris trigger schedules.
     */
    static void appStore() throws Exception {
        java.nio.file.Path f = java.nio.file.Paths.get(System.getProperty("lumen.gsi"),
                "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java");
        String src = new String(java.nio.file.Files.readAllBytes(f), java.nio.charset.StandardCharsets.UTF_8);
        ok("App: one PictureHoldStore behind both picture options", src.contains("        PictureHoldStore picture = new PictureHoldStore(this);\n"
                + "        PictureHolds.use(picture);") && src.contains("        IrisLight.use(picture);"));
        java.nio.file.Path q = java.nio.file.Paths.get(System.getProperty("lumen.gsi"),
                "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50AiPq.java");
        String aiq = new String(java.nio.file.Files.readAllBytes(q), java.nio.charset.StandardCharsets.UTF_8);
        ok("X50AiPq gives PictureHolds its checks at install (the iris trigger schedules them)",
                aiq.contains("        PictureChecks.checks(X50AiPq::holdCheck);"));
    }

    /** The shared menu rule: the option frees f/5.5 and f/7 only, up to the device's top; the dynamic iris stays held. */
    static void menuRule() {
        org.lumen.menu.MenuProfile p = org.lumen.menu.MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\","
                + " \"adapter\": \"a\", \"features\": {\"lamp\": {\"min\": 1, \"max\": 10}, \"picture.iris\": {\"options\": "
                + "[\"dynamic\", \"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\"]}, \"picture.iris_light\": {}}, \"keys\": {\"gear_short\":"
                + " \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
        for (String iris : new String[]{"f5_5", "f7"}) {
            MenuState on = MenuState.builder().put(FeatureId.PICTURE_IRIS, iris).on(FeatureId.PICTURE_IRIS_LIGHT, true)
                    .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
            MenuState off = MenuState.builder().put(FeatureId.PICTURE_IRIS, iris).on(FeatureId.PICTURE_IRIS_LIGHT, false)
                    .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
            ok("menu rule " + iris + ": option on frees the light row with its level, up to the device's 7",
                    !org.lumen.menu.IrisRule.holdsLight(p, on) && Integer.valueOf(6).equals(org.lumen.menu.IrisRule.shownLevel(p, on))
                    && org.lumen.menu.IrisRule.lampTop(on, 1, 10) == 7);
            ok("menu rule " + iris + ": option off holds it, no level", org.lumen.menu.IrisRule.holdsLight(p, off)
                    && org.lumen.menu.IrisRule.shownLevel(p, off) == null);
            ok("menu rule " + iris + ": no Boost step past the device's 7 (the stock light), Boost again at f/4.0",
                    !org.lumen.menu.IrisRule.boostPastEnd(on, 1, 10) && org.lumen.menu.IrisRule.boostPastEnd(
                            on.with(MenuState.builder().put(FeatureId.PICTURE_IRIS, "f4").number(FeatureId.LAMP, 10).build()), 1, 10));
            MenuState opened = on.with(MenuState.builder().put(FeatureId.PICTURE_IRIS, "f4").number(FeatureId.LAMP, 4).build());
            ok("menu rule " + iris + ": a new light level without a top takes the full range again, a live part keeps it",
                    org.lumen.menu.IrisRule.lampTop(opened, 1, 10) == 10 && org.lumen.menu.IrisRule.lampTop(on.with(
                            MenuState.builder().on(FeatureId.PICTURE_IRIS_LIGHT, true).build()), 1, 10) == 7
                    && org.lumen.menu.IrisRule.lampTop(opened.with(MenuState.builder().number(FeatureId.LAMP, 5)
                            .top(FeatureId.LAMP, 8).build()), 1, 10) == 8);
        }
        MenuState dyn = MenuState.builder().put(FeatureId.PICTURE_IRIS, "dynamic").on(FeatureId.PICTURE_IRIS_LIGHT, true)
                .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
        ok("menu rule: the dynamic iris holds the light with the option on", org.lumen.menu.IrisRule.holdsLight(p, dyn));
        MenuState noTop = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f7").on(FeatureId.PICTURE_IRIS_LIGHT, true)
                .number(FeatureId.LAMP, 6).build();
        ok("menu rule: option on but no top from the device (a picture mode without a table): held",
                org.lumen.menu.IrisRule.holdsLight(p, noTop) && org.lumen.menu.IrisRule.shownLevel(p, noTop) == null);
    }
}
