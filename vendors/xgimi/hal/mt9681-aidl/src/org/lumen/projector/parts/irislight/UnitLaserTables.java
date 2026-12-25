// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import org.lumen.control.vcontrol.Json;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * This unit's own laser tables at f/5.5 and f/7, read once from the vendor's files (the option "Allow lowering
 * brightness at F5.5 and F7", IrisLight). The vendor drives the lasers from tables it pre-generated from the unit's
 * factory calibration and keeps in /mnt/vendor/xgimisps/whitebalance (0700 root): one file per lens mode, zoom segment
 * and iris position, wbElecsEN_LENS_THREE_SEG_iris0LvL&lt;zoom&gt;_iris1LvL&lt;a&gt;[_iris2LvL&lt;b&gt;].json, holding per
 * lumens mode and table type the red, green and blue current of levels 0..10 (vendor log on the X50 V1.3.38:
 * "getWBInsKey ratio:1498 1200, userIrisLvl:400 key:EN_LENS_THREE_SEG_iris0LvL1200_iris1LvL4_iris2LvL25", then "Get
 * pre-generated white balance table"; the levels it drove in the live run of 2026-11-30 equal that file entry for entry).
 * The root helper lumen_wbtable (image of this adapter) copies them read-only at boot into {@link #DIR}, with the
 * model's aperture.ini and its WbOtaElectric.json if any; nothing here reads the vendor directory itself.
 *
 * <p>The file the vendor uses at a stop depends on the zoom: the key takes the zoom segment the lens is in
 * (aperture.ini apertureOnZoomRatio_N, the segment start in per mille) and the two iris steps of the stop in that
 * segment (apertureStepIris1/2CurveZoomSeg_N at the stop's place in aperturePerMillCurve). The tables of a stop are
 * those of every zoom segment, every lumens mode and every table type: the cap that holds for all of them holds
 * wherever the zoom and the vendor's table choice go, with no read of either. Tables named another way (the RS30 Ultra
 * Max V1.1.42 names a stop by its per mille value, a key no live vendor log has shown) are not read.
 *
 * <p>Refused (null, the option stays hidden as stock): no complete copy, an aperture.ini without the curves, a stop
 * without a file in some zoom segment, a table that is not 11 levels of three currents above 0, a level that drives
 * another laser too (s16C or a second set, s16R_2nd..s16C_2nd, other than 0: the cap covers red, green and blue only), a
 * stop whose lumens modes differ between segments, or an OTA current (WbOtaElectric.json) for the THREE_SEG lens, which
 * would replace a table entry.
 */
final class UnitLaserTables {
    /** Where lumen_wbtable puts the copies (tmpfs, made again at every boot). */
    static final String DIR = "/dev/lumen_wb";
    /** Written last by the helper: the copy is complete. */
    static final String DONE = "done";
    static final String APERTURE = "aperture.ini";
    static final String OTA = "WbOtaElectric.json";
    private static final String LENS = "EN_LENS_THREE_SEG";
    /** The vendor's user iris level (per mille of aperturePerMillCurve) of the narrow stops (GmTvManager 199 value):
     * live G0111 V1.3.38 "GetSingleIrisLevelByUserLvlAndRatio lvl:400" after f/5.5, "lvl:200" after f/7. */
    private static final int[][] PER_MILLE = {{IrisLight.F5_5, 400}, {IrisLight.F7, 200}};
    /** Levels 0..10 per table; the light setter takes 1..10. */
    private static final int ENTRIES = 11;
    /** No vendor file is near this; a bigger one is not read. */
    private static final long MAX_FILE = 1 << 20;
    /** The other currents of an entry: 0 in every table of the X50 and RS30 units read (one laser set, no cyan). */
    private static final String[] OTHER = {"s16C", "s16R_2nd", "s16G_2nd", "s16B_2nd", "s16C_2nd"};

    private final List<int[][]> f55, f70;
    private final Set<Integer> modes;

    private UnitLaserTables(List<int[][]> f55, List<int[][]> f70, Set<Integer> modes) {
        this.f55 = Collections.unmodifiableList(f55);
        this.f70 = Collections.unmodifiableList(f70);
        this.modes = Collections.unmodifiableSet(modes);
    }

    /** The tables at {@code iris} (f/5.5 or f/7): [level - 1][R, G, B], one per zoom segment, lumens mode, type. */
    List<int[][]> at(int iris) {
        return iris == IrisLight.F5_5 ? f55 : iris == IrisLight.F7 ? f70 : Collections.<int[][]>emptyList();
    }

    /** The lumens modes (the vendor's EN_LUMENS index) with tables at both stops in every zoom segment. */
    Set<Integer> modes() { return modes; }

    /** The copies in {@code dir}, or null when they are missing or refused (see the class). */
    static UnitLaserTables read(File dir) {
        try {
            if (dir == null || !new File(dir, DONE).isFile()) return null;
            File ota = new File(dir, OTA);
            if (ota.isFile() && text(ota).contains(LENS)) return null;
            Aperture ap = Aperture.parse(text(new File(dir, APERTURE)));
            if (ap == null) return null;
            List<int[][]> f55 = new ArrayList<>(), f70 = new ArrayList<>();
            Set<Integer> modes = null;
            for (int[] stop : PER_MILLE) {
                int at = ap.perMille.indexOf(stop[1]);
                if (at < 0) return null;
                List<int[][]> out = stop[0] == IrisLight.F5_5 ? f55 : f70;
                for (Aperture.Segment s : ap.segments) {
                    String name = s.name(at);
                    if (name == null || !new File(dir, name).isFile()) name = s.perMilleName(stop[1]);
                    if (!new File(dir, name).isFile()) return null;
                    Set<Integer> found = new TreeSet<>();
                    if (!tables(text(new File(dir, name)), out, found) || found.isEmpty()) return null;
                    if (modes == null) modes = found;
                    else if (!modes.equals(found)) return null;
                }
            }
            return new UnitLaserTables(f55, f70, modes);
        } catch (IOException | RuntimeException | Json.BadJson e) {
            return null;
        }
    }

    private static String text(File f) throws IOException {
        if (f.length() > MAX_FILE) throw new IOException("too big: " + f);
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * Adds every table of one wbElecs file to {@code out} and its lumens modes to {@code modes}: electricTablesMap ->
     * dual mode -> page -> lumens mode -> table type -> 11 entries. False on any other shape.
     */
    @SuppressWarnings("unchecked")
    private static boolean tables(String json, List<int[][]> out, Set<Integer> modes) throws Json.BadJson {
        Object root = Json.parse(json);
        if (!(root instanceof Map)) return false;
        Object map = ((Map<String, Object>) root).get("electricTablesMap");
        if (!(map instanceof Map) || ((Map<?, ?>) map).isEmpty()) return false;
        for (Object dual : ((Map<String, Object>) map).values()) {
            if (!(dual instanceof Map)) return false;
            for (Object page : ((Map<String, Object>) dual).values()) {
                if (!(page instanceof Map)) return false;
                for (Map.Entry<String, Object> mode : ((Map<String, Object>) page).entrySet()) {
                    if (!(mode.getValue() instanceof Map) || ((Map<?, ?>) mode.getValue()).isEmpty()) return false;
                    modes.add(Integer.parseInt(mode.getKey()));
                    for (Object type : ((Map<String, Object>) mode.getValue()).values()) {
                        int[][] t = levels(type);
                        if (t == null) return false;
                        out.add(t);
                    }
                }
            }
        }
        return true;
    }

    /**
     * Levels 1..10 of one table ([level - 1][R, G, B]), or null unless 11 entries with R, G and B above 0 and every
     * other current 0 or absent.
     */
    @SuppressWarnings("unchecked")
    private static int[][] levels(Object list) {
        if (!(list instanceof List) || ((List<?>) list).size() != ENTRIES) return null;
        int[][] t = new int[ENTRIES - 1][];
        for (int lv = 1; lv < ENTRIES; lv++) {
            Object e = ((List<Object>) list).get(lv);
            if (!(e instanceof Map)) return null;
            Object el = ((Map<String, Object>) e).get("electric");
            if (!(el instanceof Map)) return null;
            Map<String, Object> m = (Map<String, Object>) el;
            int r = current(m.get("s16R")), g = current(m.get("s16G")), b = current(m.get("s16B"));
            if (r <= 0 || g <= 0 || b <= 0) return null;
            for (String k : OTHER) if (m.containsKey(k) && current(m.get(k)) != 0) return null;
            t[lv - 1] = new int[]{r, g, b};
        }
        return t;
    }

    private static int current(Object v) {
        return v instanceof Json.Num ? Integer.parseInt(((Json.Num) v).text) : -1;
    }

    /** The iris curves of aperture.ini (the model's xgimiconfig, the vendor's own data). */
    static final class Aperture {
        private static final Pattern LIST = Pattern.compile("^\\s*(\\w+)\\s*=\\s*\\{([^}]*)\\}", Pattern.MULTILINE);
        private static final Pattern NUMBER = Pattern.compile("^\\s*(\\w+)\\s*=\\s*([0-9]+(?:\\.[0-9]+)?)\\s*;?\\s*$",
                Pattern.MULTILINE);

        final List<Integer> perMille;
        final List<Segment> segments;

        private Aperture(List<Integer> perMille, List<Segment> segments) {
            this.perMille = perMille;
            this.segments = segments;
        }

        /** One zoom segment: its start in per mille and its iris steps per stop (iris2 empty on a single iris). */
        static final class Segment {
            final int zoom;
            final List<Integer> iris1, iris2;

            Segment(int zoom, List<Integer> iris1, List<Integer> iris2) {
                this.zoom = zoom;
                this.iris1 = iris1;
                this.iris2 = iris2;
            }

            /**
             * The file the vendor keys this segment's stop by (getWBInsKey: the zoom segment and the two iris steps),
             * null where the curves have no steps for it.
             */
            String name(int at) {
                if (at >= iris1.size() || at >= iris2.size()) return null;
                return "wbElecs" + LENS + "_iris0LvL" + zoom + "_iris1LvL" + iris1.get(at) + "_iris2LvL" + iris2.get(at)
                        + ".json";
            }

            /**
             * the name the RS30 Flagship line's units give the same table, keyed by the stop's per
             * mille instead of its two iris steps (a G0155 unit, v1.1.42, and a G0171 unit's report,
             * v1.2.11: wbElecsEN_LENS_THREE_SEG_iris0LvL&lt;0|1350&gt;_iris1LvL&lt;1000..200|66&gt;.json,
             * zoom segments = aperture.ini apertureOnZoomRatio_1 / _2 = 0 / 1.35). Read only where the step name is
             * absent. Whether the vendor of that line really drives these files is NOT proven yet (no live
             * getWBInsKey line from it): the option stays off there by its model data (no lumens_mode rows in
             * vendors/xgimi/lines/rs30-flagship/hal/stock_rows.tsv) until a live log shows the key.
             */
            String perMilleName(int perMille) {
                return "wbElecs" + LENS + "_iris0LvL" + zoom + "_iris1LvL" + perMille + ".json";
            }
        }

        /** The curves, or null without aperturePerMillCurve or a first zoom segment (other keys are not read). */
        static Aperture parse(String ini) {
            Map<String, String> lists = new java.util.HashMap<>();
            Matcher m = LIST.matcher(ini);
            while (m.find()) lists.put(m.group(1), m.group(2));
            Map<String, Double> numbers = new java.util.HashMap<>();
            m = NUMBER.matcher(ini);
            while (m.find()) numbers.put(m.group(1), Double.parseDouble(m.group(2)));
            List<Integer> perMille = ints(lists.get("aperturePerMillCurve"));
            if (perMille.isEmpty()) return null;
            List<Segment> segs = new ArrayList<>();
            for (int n = 1; numbers.containsKey("apertureOnZoomRatio_" + n); n++) {
                segs.add(new Segment((int) Math.round(numbers.get("apertureOnZoomRatio_" + n) * 1000),
                        ints(lists.get("apertureStepIris1CurveZoomSeg_" + n)),
                        ints(lists.get("apertureStepIris2CurveZoomSeg_" + n))));
            }
            return segs.isEmpty() ? null : new Aperture(perMille, segs);
        }

        /** The whole numbers of a list body ("34, 14, 8"); empty for none. */
        private static List<Integer> ints(String body) {
            List<Integer> v = new ArrayList<>();
            if (body != null) for (String x : body.split(",")) if (!x.trim().isEmpty()) v.add(Integer.parseInt(x.trim()));
            return v;
        }
    }
}
