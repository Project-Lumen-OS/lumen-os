// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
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
 * lumens mode and table type the currents of levels 0..10 (vendor log on the X50 V1.3.38:
 * "getWBInsKey ratio:1498 1200, userIrisLvl:400 key:EN_LENS_THREE_SEG_iris0LvL1200_iris1LvL4_iris2LvL25", then "Get
 * pre-generated white balance table"; the levels it drove in the live run of 2026-11-30 equal that file entry for entry).
 * The RS30 Flagships do the same with a stop named by its per mille value (vendor log of a G0171 V1.1.66 on f/7: "LoadWpCFromDb load
 * wb elec json file:.../wbElecsEN_LENS_THREE_SEG_iris0LvL1350_iris1LvL200.json to key", "getWBInsKey ratio:1407 1350, userIrisLvl:200
 * key:EN_LENS_THREE_SEG_iris0LvL1350_iris1LvL200", "Get pre-generated white balance table"), and their tables have a second set of
 * currents beside the first.
 * The root helper lumen_wbtable (image of this adapter) copies them read-only at boot into {@link #DIR}, with the
 * model's aperture.ini and its WbOtaElectric.json if any; nothing here reads the vendor directory itself.
 *
 * <p>The file the vendor uses at a stop depends on the zoom: the key takes the zoom segment the lens is in
 * (aperture.ini apertureOnZoomRatio_N, the segment start in per mille) and the two iris steps of the stop in that
 * segment (apertureStepIris1/2CurveZoomSeg_N at the stop's place in aperturePerMillCurve). The tables of a stop are
 * those of every zoom segment, every lumens mode and every table type: the cap that holds for all of them holds
 * wherever the zoom and the vendor's table choice go, with no read of either.
 *
 * <p>Refused (null, the option stays hidden as stock): no complete copy, an aperture.ini without the curves, a stop
 * without a file in some zoom segment, a table that is not 11 levels (or 12 with the currents of the last one twice, as the
 * lumens mode 19 of a Dangbei S9 Ultra Max has it) with red, green and blue above 0, a current that this class
 * does not know, a stop whose lumens modes differ between segments, or an OTA current (WbOtaElectric.json) for the THREE_SEG lens,
 * which would replace a table entry.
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
    /**
     * The currents of an entry, the first three always there. The others are 0 or absent in the tables of the X50 and G0155 units read, and
     * the second set is in use on the G0171. The cap counts all of them.
     */
    private static final List<String> CURRENTS = List.of("s16R", "s16G", "s16B", "s16C", "s16R_2nd", "s16G_2nd", "s16B_2nd", "s16C_2nd");
    private static final int ALWAYS = 3;

    private static final Gson GSON = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();

    private final List<int[][]> f55, f70;
    private final Set<Integer> modes;

    private UnitLaserTables(List<int[][]> f55, List<int[][]> f70, Set<Integer> modes) {
        this.f55 = Collections.unmodifiableList(f55);
        this.f70 = Collections.unmodifiableList(f70);
        this.modes = Collections.unmodifiableSet(modes);
    }

    /** The tables at {@code iris} (f/5.5 or f/7): [level - 1][{@link #CURRENTS}], one per zoom segment, lumens mode, type. */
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
        } catch (IOException | RuntimeException e) {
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
    private static boolean tables(String json, List<int[][]> out, Set<Integer> modes) {
        if (!(GSON.fromJson(json, Object.class) instanceof Map<?, ?> root) || !(root.get("electricTablesMap") instanceof Map<?, ?> map) || map.isEmpty()) return false;
        for (Object dual : map.values()) {
            if (!(dual instanceof Map<?, ?> pages)) return false;
            for (Object page : pages.values()) {
                if (!(page instanceof Map<?, ?> byMode)) return false;
                for (Map.Entry<?, ?> mode : byMode.entrySet()) {
                    if (!(mode.getValue() instanceof Map<?, ?> types) || types.isEmpty()) return false;
                    modes.add(Integer.parseInt((String) mode.getKey()));
                    for (Object type : types.values()) {
                        int[][] t = levels(type);
                        if (t == null) return false;
                        out.add(t);
                    }
                }
            }
        }
        return true;
    }

    /** Levels 1..10 of one table ([level - 1][{@link #CURRENTS}]), or null for any other shape. */
    private static int[][] levels(Object table) {
        if (!(table instanceof List<?> list) || list.size() != ENTRIES && list.size() != ENTRIES + 1) return null;
        int[][] t = new int[list.size() - 1][];
        for (int lv = 1; lv < list.size(); lv++) {
            if (!(list.get(lv) instanceof Map<?, ?> entry) || !(entry.get("electric") instanceof Map<?, ?> m) || !CURRENTS.containsAll(m.keySet())) return null;
            int[] all = new int[CURRENTS.size()];
            for (int i = 0; i < all.length; i++) {
                String k = CURRENTS.get(i);
                if (i < ALWAYS || m.containsKey(k)) all[i] = current(m.get(k));
                if (all[i] < (i < ALWAYS ? 1 : 0)) return null;
            }
            t[lv - 1] = all;
        }
        if (list.size() == ENTRIES) return t;
        return Arrays.equals(t[ENTRIES - 1], t[ENTRIES - 2]) ? Arrays.copyOf(t, ENTRIES - 1) : null;
    }

    /** A current of an entry. -1, which refuses the table, for what is no whole number. */
    private static int current(Object v) {
        return v instanceof Long n ? Math.toIntExact(n) : -1;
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
             * mille instead of its two iris steps (a G0155 unit, v1.1.42, and G0171 units, v1.1.66 and
             * v1.2.11: wbElecsEN_LENS_THREE_SEG_iris0LvL&lt;0|1350&gt;_iris1LvL&lt;1000..200|66&gt;.json,
             * zoom segments = aperture.ini apertureOnZoomRatio_1 / _2 = 0 / 1.35). Read only where the step name is
             * absent.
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
