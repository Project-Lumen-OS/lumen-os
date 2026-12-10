// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The menu rows a Store module declares: the asset {@link CoreProtocol#ROWS_ASSET} of its APK. The projector's menu
 * reads it (lumen-core ModuleMenu) and shows the rows through the menu's extension point while the module is
 * installed; their values go through the module's row provider. One directive a line, fields separated by tabs or
 * spaces, '#' starts a comment:
 *
 * <pre>
 * row     SECTION  ID  toggle  TITLE
 * row     SECTION  ID  choice  TITLE  TOKEN=LABEL TOKEN=LABEL ...
 * row     SECTION  ID  screen  TITLE  ACTIVITY        (.Name or a class of the module's own package)
 * serves  FEATURE                                     (a row of the model's menu profile the module implements)
 * </pre>
 *
 * SECTION is a section of the menu (lumen-menu MenuSpec: picture, sound, general, developer ...), TITLE and LABEL are
 * string resource names of the module APK (its own translations), FEATURE a menu feature id (picture.dynamic_light):
 * the profile keeps its place, so a feature that moves into a module keeps its row where it was. Fail-closed like a
 * menu profile: one bad line refuses the whole file ({@link Bad}), so a module never shows half its rows.
 */
public final class ModuleRows {
    /** More rows than this in one module is refused. */
    public static final int MAX_ROWS = 16;

    public enum Kind { TOGGLE, CHOICE, SCREEN }

    /** One row. */
    public static final class Row {
        public final String section, id, title;
        public final Kind kind;
        /** CHOICE: token -> label resource name, in the menu's order; else empty. */
        public final Map<String, String> options;
        /** SCREEN: the activity as written (".Name" or a full class name); else null. */
        public final String target;

        Row(String section, String id, Kind kind, String title, Map<String, String> options, String target) {
            this.section = section;
            this.id = id;
            this.kind = kind;
            this.title = title;
            this.options = Collections.unmodifiableMap(options);
            this.target = target;
        }

        /** CHOICE: the tokens in order. */
        public List<String> tokens() {
            return new ArrayList<>(options.keySet());
        }

        /** SCREEN: the activity's full class name in {@code pkg}, null for another package (a row opens only its own module). */
        public String activity(String pkg) {
            if (target == null) return null;
            String full = target.startsWith(".") ? pkg + target : target;
            return full.startsWith(pkg + ".") ? full : null;
        }

        /** The row's key in the menu: package / id (two modules may use one id). */
        public String key(String pkg) {
            return pkg + "/" + id;
        }
    }

    /** A rows file that is not one: the line and what is wrong. */
    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        Bad(int line, String why) {
            super("line " + line + ": " + why);
        }
    }

    private static final String NAME = "[a-z][a-z0-9_]{0,39}";
    private static final String RES = "[a-z][a-z0-9_]{0,99}";
    private static final String TOKEN = "[a-z0-9][a-z0-9_]{0,23}";
    private static final String FEATURE = "[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*";
    private static final String CLASS = "\\.?[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*";

    private final List<Row> rows;
    private final List<String> serves;

    private ModuleRows(List<Row> rows, List<String> serves) {
        this.rows = Collections.unmodifiableList(rows);
        this.serves = Collections.unmodifiableList(serves);
    }

    public List<Row> rows() { return rows; }

    /** The menu profile's features this module implements, in file order. */
    public List<String> serves() { return serves; }

    public static ModuleRows parse(String text) throws Bad {
        List<Row> rows = new ArrayList<>();
        List<String> serves = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        if (text == null) return new ModuleRows(rows, serves);
        String[] lines = text.split("\n", -1);
        for (int n = 0; n < lines.length; n++) {
            String l = lines[n];
            int hash = l.indexOf('#');
            if (hash >= 0) l = l.substring(0, hash);
            l = l.trim();
            if (l.isEmpty()) continue;
            String[] f = l.split("[ \t]+");
            int line = n + 1;
            if ("serves".equals(f[0])) {
                if (f.length != 2 || !f[1].matches(FEATURE)) throw new Bad(line, "serves takes one feature id");
                if (serves.contains(f[1])) throw new Bad(line, f[1] + " served twice");
                serves.add(f[1]);
            } else if ("row".equals(f[0])) {
                Row r = row(f, line);
                if (!ids.add(r.id)) throw new Bad(line, "row id " + r.id + " twice");
                rows.add(r);
                if (rows.size() > MAX_ROWS) throw new Bad(line, "more than " + MAX_ROWS + " rows");
            } else {
                throw new Bad(line, "unknown directive " + f[0]);
            }
        }
        return new ModuleRows(rows, serves);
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
                return new Row(section, id, Kind.TOGGLE, title, options, null);
            case "choice":
                for (int i = 5; i < f.length; i++) {
                    int eq = f[i].indexOf('=');
                    String token = eq < 0 ? f[i] : f[i].substring(0, eq);
                    String label = eq < 0 ? "" : f[i].substring(eq + 1);
                    if (!token.matches(TOKEN) || !label.matches(RES)) throw new Bad(line, "option " + f[i]);
                    if (options.put(token, label) != null) throw new Bad(line, "option " + token + " twice");
                }
                if (options.size() < 2) throw new Bad(line, "a choice takes two options or more");
                return new Row(section, id, Kind.CHOICE, title, options, null);
            case "screen":
                if (f.length != 6 || !f[5].matches(CLASS)) throw new Bad(line, "a screen takes one activity");
                return new Row(section, id, Kind.SCREEN, title, options, f[5]);
            default:
                throw new Bad(line, "kind " + kind);
        }
    }
}
