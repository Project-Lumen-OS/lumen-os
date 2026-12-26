// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The menu rows a Store module declares: the asset {@link CoreProtocol#ROWS_ASSET} of its APK (2026-12-12: a
 * module adds its own rows; the image carries no row of an add-on). The projector's menu reads it (lumen-core
 * ModuleMenu) on every family, shows the rows on their page while the module is installed, keeps their values in the
 * module's store in Core, lets the user put a row on the quick menu or a favourite key when the module allows it, and
 * drops rows, places and values when the module is removed. One directive a line, fields separated by tabs or spaces,
 * '#' starts a comment:
 *
 * <pre>
 * row      SECTION  ID  toggle  TITLE
 * row      SECTION  ID  choice  TITLE  TOKEN=LABEL TOKEN=LABEL ...
 * row      SECTION  ID  slider  TITLE  MIN MAX [STEP]          (whole numbers)
 * row      SECTION  ID  screen  TITLE  ACTIVITY                (.Name or a class of the module's own package)
 * summary  ID  SUMMARY                                         (the line under the title)
 * default  ID  VALUE                                           (toggle on|off, a choice token, a number; else off,
 *                                                              the first token, MIN)
 * pin      ID  quick|keys ...                                  (the user may put the row on the quick menu, on a
 *                                                              favourite key of the remote)
 * run      ID                                                  (the module's run service is bound while this row is
 *                                                              on: a toggle on, a choice not "off", a slider above MIN)
 * </pre>
 *
 * SECTION is a section of the menu (lumen-menu MenuSpec: picture, sound, general, developer ...), TITLE, SUMMARY and
 * LABEL are string resource names of the module APK (its own translations, every locale of the module). Attribute
 * lines name a row declared above them. Fail-closed like a menu profile: one bad line refuses the whole file
 * ({@link Bad}), so a module never shows half its rows. The format of Lumen 1.0.10 ({@code serves FEATURE}: a row of
 * the model's own menu) is gone: such a file is refused.
 *
 * <p>Where a row stands on its page is a second asset, {@link CoreProtocol#PLACES_ASSET} (2026-12-15, a tester
 * on beta25: Full frame to black, Dynamic laser and Lumen HDR were easy to find beside the stock rows they work with):
 *
 * <pre>
 * beside   ID  ANCHOR [ANCHOR ...]                              (the menu row keys the row stands right after, the
 *                                                              first one this model shows wins: picture.dynamic_black)
 * </pre>
 *
 * A second file because a Core that predates it refuses every directive it does not know, and a module whose rows file
 * is refused shows no row and never runs: such a Core never opens this file and keeps the rows at their section's end.
 * A bad places file costs only the places ({@link #placesError()}), never the rows.
 */
public final class ModuleRows {
    /** More rows than this in one module is refused. */
    public static final int MAX_ROWS = 16;
    /** The value of a toggle that is on, and of a toggle or a choice that is off. */
    public static final String ON = "on", OFF = "off";

    public enum Kind { TOGGLE, CHOICE, SLIDER, SCREEN }

    /** Where the user may put a row besides its page. */
    public enum Pin { QUICK, KEYS }

    /** One row. */
    public static final class Row {
        public final String section, id, title;
        public final Kind kind;
        /** CHOICE: token -> label resource name, in the menu's order; else empty. */
        public final Map<String, String> options;
        /** SCREEN: the activity as written (".Name" or a full class name); else null. */
        public final String target;
        /** SLIDER: the range and the step; else 0. */
        public final int min, max, step;
        private String summary, def;
        private final Set<Pin> pins = EnumSet.noneOf(Pin.class);
        private boolean run;
        private List<String> beside = Collections.emptyList();

        Row(String section, String id, Kind kind, String title, Map<String, String> options, String target, int min, int max,
                int step) {
            this.section = section;
            this.id = id;
            this.kind = kind;
            this.title = title;
            this.options = Collections.unmodifiableMap(options);
            this.target = target;
            this.min = min;
            this.max = max;
            this.step = step;
        }

        /** CHOICE: the tokens in order. */
        public List<String> tokens() {
            return new ArrayList<>(options.keySet());
        }

        /** The summary's string resource name, or null. */
        public String summary() { return summary; }

        /** True when the user may put the row there. */
        public boolean pinnable(Pin p) { return pins.contains(p); }

        /** True when the module runs while this row is on. */
        public boolean runs() { return run; }

        /** The menu rows this row stands right after, the first one shown wins ({@code beside}); empty: its section's end. */
        public List<String> beside() { return beside; }

        /** The value of a row nobody set: the declared default, else off, the first token, MIN; null for a screen. */
        public String byDefault() {
            if (def != null) return def;
            switch (kind) {
                case TOGGLE: return OFF;
                case CHOICE: return tokens().get(0);
                case SLIDER: return String.valueOf(min);
                default: return null;
            }
        }

        /** True when {@code v} is a value of this row (a screen has none). */
        public boolean accepts(String v) {
            if (v == null) return false;
            switch (kind) {
                case TOGGLE: return ON.equals(v) || OFF.equals(v);
                case CHOICE: return options.containsKey(v);
                case SLIDER: {
                    Integer n = number(v);
                    return n != null && n >= min && n <= max && (n - min) % step == 0;
                }
                default: return false;
            }
        }

        /** The row's value from what is stored: the stored value when it is one of this row, else the default. */
        public String value(String stored) {
            return accepts(stored) ? stored : byDefault();
        }

        /** True when the row is on at {@code value}: a toggle on, a choice not "off", a slider above MIN. */
        public boolean on(String value) {
            String v = value(value);
            switch (kind) {
                case TOGGLE: return ON.equals(v);
                case CHOICE: return !OFF.equals(v);
                case SLIDER: return Integer.parseInt(v) > min;
                default: return false;
            }
        }

        /** The value one press of a favourite key or a quick tile gives: a toggle flips, a choice or slider steps round. */
        public String next(String value) {
            String v = value(value);
            switch (kind) {
                case TOGGLE: return ON.equals(v) ? OFF : ON;
                case CHOICE: {
                    List<String> t = tokens();
                    return t.get((t.indexOf(v) + 1) % t.size());
                }
                case SLIDER: {
                    int n = Integer.parseInt(v) + step;
                    return String.valueOf(n > max ? min : n);
                }
                default: return null;
            }
        }

        /** SCREEN: the activity's full class name in {@code pkg}, null for another package (a row opens only its own module). */
        public String activity(String pkg) {
            if (target == null) return null;
            String full = target.startsWith(".") ? pkg + target : target;
            return full.startsWith(pkg + ".") ? full : null;
        }

        /** The row's key in the menu: package / id (two modules may use one id). */
        public String key(String pkg) {
            return key(pkg, id);
        }

        /** The key of row {@code id} of module {@code pkg}: what the quick menu and the favourite keys store. */
        public static String key(String pkg, String id) {
            return pkg + "/" + id;
        }

        /** The new value of the row {@code id} of the module {@code pkg} when Core's event {@code name}, {@code value} is about it, else null. */
        public static String chosen(String pkg, String id, String name, String value) {
            String row = key(pkg, id) + "=";
            return CoreProtocol.EV_FEATURE.equals(name) && value != null && value.startsWith(row) ? value.substring(row.length()) : null;
        }

        /** The package of a row key, or null when {@code key} is none. */
        public static String pkgOf(String key) {
            int slash = key == null ? -1 : key.indexOf('/');
            return slash <= 0 ? null : key.substring(0, slash);
        }

        /** The row id of a row key, or null. */
        public static String idOf(String key) {
            int slash = key == null ? -1 : key.indexOf('/');
            return slash <= 0 || slash == key.length() - 1 ? null : key.substring(slash + 1);
        }
    }

    /** A rows file that is not one: the line and what is wrong. */
    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        public Bad(int line, String why) {
            super("line " + line + ": " + why);
        }
    }

    private static final String NAME = "[a-z][a-z0-9_]{0,39}";
    private static final String RES = "[a-z][a-z0-9_]{0,99}";
    private static final String TOKEN = "[a-z0-9][a-z0-9_]{0,23}";
    private static final String CLASS = "\\.?[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*";
    private static final String INT = "-?[0-9]{1,6}";
    /** A menu row key (lumen-menu FeatureId ids: picture.dynamic_black, sound.earc). */
    private static final String ANCHOR = NAME + "(\\." + NAME + "){0,3}";
    /** More anchors than this for one row is refused. */
    public static final int MAX_ANCHORS = 4;

    private final List<Row> rows;
    private String placesError;

    private ModuleRows(List<Row> rows) {
        this.rows = Collections.unmodifiableList(rows);
    }

    public List<Row> rows() { return rows; }

    /** Why the places file was not taken (the rows then stand at their section's end), null when it was or there is none. */
    public String placesError() { return placesError; }

    /** A module without rows (it declares none, or a bad file). */
    public static ModuleRows none() { return new ModuleRows(new ArrayList<>()); }

    /** The row {@code id}, or null. */
    public Row row(String id) {
        for (Row r : rows) if (r.id.equals(id)) return r;
        return null;
    }

    /** True when the module declares a row it runs on ({@code run}). */
    public boolean runs() {
        for (Row r : rows) if (r.run) return true;
        return false;
    }

    public static ModuleRows parse(String text) throws Bad {
        Map<String, Row> rows = new LinkedHashMap<>();
        if (text == null) return new ModuleRows(new ArrayList<>());
        String[] lines = text.split("\n", -1);
        for (int n = 0; n < lines.length; n++) {
            String l = lines[n];
            int hash = l.indexOf('#');
            if (hash >= 0) l = l.substring(0, hash);
            l = l.trim();
            if (l.isEmpty()) continue;
            String[] f = l.split("[ \t]+");
            int line = n + 1;
            if ("row".equals(f[0])) {
                Row r = row(f, line);
                if (rows.put(r.id, r) != null) throw new Bad(line, "row id " + r.id + " twice");
                if (rows.size() > MAX_ROWS) throw new Bad(line, "more than " + MAX_ROWS + " rows");
                continue;
            }
            if (!"summary".equals(f[0]) && !"default".equals(f[0]) && !"pin".equals(f[0]) && !"run".equals(f[0])) {
                throw new Bad(line, "unknown directive " + f[0]);
            }
            Row r = f.length < 2 ? null : rows.get(f[1]);
            if (r == null) throw new Bad(line, f[0] + " names no row declared above");
            attribute(r, f, line);
        }
        return new ModuleRows(new ArrayList<>(rows.values()));
    }

    /**
     * The rows file and the places file ({@link CoreProtocol#PLACES_ASSET}, null or empty: none): a bad rows file is
     * refused as {@link #parse(String)}; a bad places file leaves every row without a place (at its section's end) and
     * says why in {@link #placesError()}, so a wrong anchor never hides a row nor stops a module that runs.
     */
    public static ModuleRows parse(String text, String places) throws Bad {
        ModuleRows r = parse(text);
        if (places == null || places.trim().isEmpty()) return r;
        try {
            Map<Row, List<String>> at = places(r, places);
            for (Map.Entry<Row, List<String>> e : at.entrySet()) e.getKey().beside = e.getValue();
        } catch (Bad e) {
            r.placesError = e.getMessage();
        }
        return r;
    }

    /** Each {@code beside} line of {@code text}: its row and anchors, in the file's order; fail-closed. */
    private static Map<Row, List<String>> places(ModuleRows r, String text) throws Bad {
        Map<Row, List<String>> out = new LinkedHashMap<>();
        String[] lines = text.split("\n", -1);
        for (int n = 0; n < lines.length; n++) {
            String l = lines[n];
            int hash = l.indexOf('#');
            if (hash >= 0) l = l.substring(0, hash);
            l = l.trim();
            if (l.isEmpty()) continue;
            String[] f = l.split("[ \t]+");
            int line = n + 1;
            if (!"beside".equals(f[0])) throw new Bad(line, "unknown directive " + f[0]);
            if (f.length < 3 || f.length > 2 + MAX_ANCHORS) throw new Bad(line, "beside ID ANCHOR [ANCHOR ...] (1 to " + MAX_ANCHORS + ")");
            Row row = r.row(f[1]);
            if (row == null) throw new Bad(line, "beside names no row of the rows file: " + f[1]);
            List<String> anchors = new ArrayList<>();
            for (int i = 2; i < f.length; i++) {
                if (!f[i].matches(ANCHOR) || anchors.contains(f[i])) throw new Bad(line, "anchor " + f[i]);
                anchors.add(f[i]);
            }
            if (out.put(row, Collections.unmodifiableList(anchors)) != null) throw new Bad(line, "beside of " + row.id + " twice");
        }
        return out;
    }

    private static void attribute(Row r, String[] f, int line) throws Bad {
        switch (f[0]) {
            case "summary":
                if (f.length != 3 || !f[2].matches(RES)) throw new Bad(line, "summary ID SUMMARY");
                if (r.summary != null) throw new Bad(line, "summary of " + r.id + " twice");
                r.summary = f[2];
                return;
            case "default":
                if (f.length != 3 || r.kind == Kind.SCREEN || !r.accepts(f[2])) {
                    throw new Bad(line, "default of " + r.id + ": " + (f.length > 2 ? f[2] : ""));
                }
                if (r.def != null) throw new Bad(line, "default of " + r.id + " twice");
                r.def = f[2];
                return;
            case "pin":
                if (f.length < 3) throw new Bad(line, "pin ID quick|keys");
                for (int i = 2; i < f.length; i++) {
                    Pin p = "quick".equals(f[i]) ? Pin.QUICK : "keys".equals(f[i]) ? Pin.KEYS : null;
                    if (p == null || !r.pins.add(p)) throw new Bad(line, "pin " + f[i]);
                }
                return;
            default:                                                       // run
                if (f.length != 2 || r.kind == Kind.SCREEN || r.run) throw new Bad(line, "run takes one toggle, choice or slider row");
                r.run = true;
        }
    }

    private static Row row(String[] f, int line) throws Bad {
        if (f.length < 5) throw new Bad(line, "row SECTION ID KIND TITLE");
        String section = f[1], id = f[2], kind = f[3], title = f[4];
        if (!section.matches(NAME)) throw new Bad(line, "section " + section);
        if (!id.matches(NAME)) throw new Bad(line, "id " + id);
        if (!title.matches(RES)) throw new Bad(line, "title " + title);
        Map<String, String> options = new LinkedHashMap<>();
        switch (kind) {
            case "toggle":
                if (f.length != 5) throw new Bad(line, "a toggle takes nothing after its title");
                return new Row(section, id, Kind.TOGGLE, title, options, null, 0, 0, 0);
            case "choice":
                for (int i = 5; i < f.length; i++) {
                    String[] o = f[i].split("=", 2);
                    if (o.length < 2 || !o[0].matches(TOKEN) || !o[1].matches(RES)) throw new Bad(line, "option " + f[i]);
                    if (options.put(o[0], o[1]) != null) throw new Bad(line, "option " + o[0] + " twice");
                }
                if (options.size() < 2) throw new Bad(line, "a choice takes two options or more");
                return new Row(section, id, Kind.CHOICE, title, options, null, 0, 0, 0);
            case "slider": {
                if (f.length != 7 && f.length != 8) throw new Bad(line, "a slider takes MIN MAX [STEP]");
                for (int i = 5; i < f.length; i++) if (!f[i].matches(INT)) throw new Bad(line, "number " + f[i]);
                int min = Integer.parseInt(f[5]), max = Integer.parseInt(f[6]), step = f.length == 8 ? Integer.parseInt(f[7]) : 1;
                if (max <= min || step < 1 || (max - min) % step != 0) {
                    throw new Bad(line, "slider range " + min + ".." + max + " step " + step);
                }
                return new Row(section, id, Kind.SLIDER, title, options, null, min, max, step);
            }
            case "screen":
                if (f.length != 6 || !f[5].matches(CLASS)) throw new Bad(line, "a screen takes one activity");
                return new Row(section, id, Kind.SCREEN, title, options, f[5], 0, 0, 0);
            default:
                throw new Bad(line, "kind " + kind);
        }
    }

    private static Integer number(String v) {
        return v != null && v.matches(INT) ? Integer.valueOf(v) : null;
    }
}
