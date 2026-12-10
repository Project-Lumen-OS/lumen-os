// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lumen.moduleapi.ModuleRows;

/**
 * What the menu shows of the Store modules installed now (lumen-core ModuleMenu without Android): the menu's
 * extension point takes rows and never gives them back, so each build of a module (package + version) is registered
 * once; a build that is no longer installed is not live and its rows hide; the features a module serves map to the
 * first module (by package name) that serves them, a second one is a conflict and serves nothing. Plain Java.
 */
public final class ModuleMenuPlan {
    /** One installed module build. */
    public static final class Entry {
        public final String pkg, build;
        public final ModuleRows rows;

        public Entry(String pkg, long versionCode, ModuleRows rows) {
            this.pkg = pkg;
            this.build = pkg + "@" + versionCode;
            this.rows = rows;
        }
    }

    /** One update: builds to register now, the features served, the conflicts for the log. */
    public static final class Result {
        public final List<Entry> added;
        public final Map<String, String> served;
        public final List<String> conflicts;

        Result(List<Entry> added, Map<String, String> served, List<String> conflicts) {
            this.added = Collections.unmodifiableList(added);
            this.served = Collections.unmodifiableMap(served);
            this.conflicts = Collections.unmodifiableList(conflicts);
        }
    }

    private final Set<String> registered = new HashSet<>();
    private volatile Set<String> live = Collections.emptySet();

    /** The modules installed now (any order): what to register, what is served. */
    public synchronized Result update(List<Entry> installed) {
        List<Entry> sorted = new ArrayList<>(installed);
        sorted.sort((a, b) -> a.pkg.compareTo(b.pkg));
        List<Entry> added = new ArrayList<>();
        Set<String> now = new HashSet<>();
        Map<String, String> served = new LinkedHashMap<>();
        List<String> conflicts = new ArrayList<>();
        for (Entry e : sorted) {
            now.add(e.build);
            if (registered.add(e.build) && !e.rows.rows().isEmpty()) added.add(e);
            for (String f : e.rows.serves()) {
                String first = served.putIfAbsent(f, e.pkg);
                if (first != null) conflicts.add(f + ": " + e.pkg + " ignored, served by " + first);
            }
        }
        live = Collections.unmodifiableSet(now);
        return new Result(added, served, conflicts);
    }

    /** True while this build is installed (its rows show). */
    public boolean live(String build) {
        return live.contains(build);
    }

    /** The rows of {@code e} grouped by section, sections in first-row order. */
    public static Map<String, List<ModuleRows.Row>> bySection(Entry e) {
        Map<String, List<ModuleRows.Row>> m = new LinkedHashMap<>();
        for (ModuleRows.Row r : e.rows.rows()) m.computeIfAbsent(r.section, k -> new ArrayList<>()).add(r);
        return m;
    }
}
