// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.lumen.moduleapi.ModuleRows;

/**
 * What the menu shows of the Store modules installed now and which of them run (lumen-core ModuleMenu without Android;
 * a module adds its own rows, installed = on, uninstall removes rows, places and settings). A module that is switched off (Lumen Store, or Android) stays
 * installed and keeps its settings, and is to everybody else as if it were not there: no row, no tile, no key, no run. The menu's
 * extension point takes rows and never gives them back, so each build of a module (package + version) is registered
 * once; a build that is no longer installed is not live and its rows hide. A package that was a module and is no
 * longer installed at all is {@code removed}: Core drops its values, its quick menu places and its favourite keys. A
 * module with a {@code run} row runs while that row is on and Android is awake ({@link #runs}). Plain Java.
 */
public final class ModuleMenuPlan {
    /** One installed module build (rows empty when it declares none or a bad file). */
    public static final class Entry {
        public final String pkg, build;
        public final ModuleRows rows;
        /** Android has the package switched on. */
        public final boolean on;

        public Entry(String pkg, long versionCode, ModuleRows rows) { this(pkg, versionCode, rows, true); }

        public Entry(String pkg, long versionCode, ModuleRows rows, boolean on) {
            this.on = on;
            this.pkg = pkg;
            this.build = pkg + "@" + versionCode;
            this.rows = rows;
        }
    }

    /** One update: builds to register now, packages gone since the last one, and whether other rows show than before it. */
    public static final class Result {
        public final List<Entry> added;
        public final Set<String> removed;
        public final boolean changed;

        Result(List<Entry> added, Set<String> removed, boolean changed) {
            this.changed = changed;
            this.added = Collections.unmodifiableList(added);
            this.removed = Collections.unmodifiableSet(removed);
        }
    }

    /** A row's value as Core keeps it (stored, else the row's default). */
    public interface Values {
        String get(String pkg, ModuleRows.Row row);
    }

    private final Set<String> registered = new HashSet<>();
    private final Set<String> known;
    private volatile Set<String> live = Collections.emptySet();
    private volatile Map<String, Entry> entries = Collections.emptyMap();

    /** {@code known}: the module packages of the last run (kept by the app), so a module removed meanwhile is seen. */
    public ModuleMenuPlan(Collection<String> known) {
        this.known = new TreeSet<>(known == null ? Collections.emptySet() : known);
    }

    /** The modules installed now (any order): what to register, what went. */
    public synchronized Result update(List<Entry> installed) {
        List<Entry> sorted = new ArrayList<>(installed);
        sorted.sort(Comparator.comparing(e -> e.pkg));
        List<Entry> added = new ArrayList<>();
        Set<String> now = new HashSet<>();
        Map<String, Entry> byPkg = new LinkedHashMap<>();
        Set<String> there = new LinkedHashSet<>();                       // installed, on or off
        for (Entry e : sorted) {
            there.add(e.pkg);
            if (!e.on) continue;
            now.add(e.build);
            byPkg.put(e.pkg, e);
            if (registered.add(e.build) && !e.rows.rows().isEmpty()) added.add(e);
        }
        Set<String> removed = new LinkedHashSet<>();
        for (String p : known) if (!there.contains(p)) removed.add(p);
        known.clear();
        known.addAll(there);
        boolean changed = !now.equals(live);
        live = Collections.unmodifiableSet(now);
        entries = Collections.unmodifiableMap(byPkg);
        return new Result(added, removed, changed);
    }

    /** True while this build is installed and on (its rows show). */
    public boolean live(String build) {
        return live.contains(build);
    }

    /** The module packages installed now, on or off, sorted (what the app keeps for its next start). */
    public synchronized Set<String> known() {
        return new TreeSet<>(known);
    }

    /** The installed build of {@code pkg}, or null. */
    public Entry entry(String pkg) {
        return pkg == null ? null : entries.get(pkg);
    }

    /** The installed module builds, by package name. */
    public Collection<Entry> entries() {
        return entries.values();
    }

    /** The row behind a row key (package / id) of an installed module, or null. */
    public ModuleRows.Row row(String key) {
        Entry e = entry(ModuleRows.Row.pkgOf(key));
        return e == null ? null : e.rows.row(ModuleRows.Row.idOf(key));
    }

    /**
     * The packages whose run service Core binds now: Android awake and one of its {@code run} rows on (a module that
     * runs is on from its install: its row's default; the user's off or its removal ends it).
     */
    public static Set<String> runs(Collection<Entry> installed, Values values, boolean awake) {
        if (!awake) return Collections.emptySet();
        Set<String> out = new TreeSet<>();
        for (Entry e : installed) {
            for (ModuleRows.Row r : e.rows.rows()) {
                if (r.runs() && r.on(values.get(e.pkg, r))) {
                    out.add(e.pkg);
                    break;
                }
            }
        }
        return out;
    }

    /** Where a group of a module's rows goes: their section and the menu rows they stand beside (ModuleRows places). */
    public record Place(String section, List<String> beside) { }

    /**
     * The rows of {@code e} grouped by where they go (section and anchors), in first-row order: the menu registers each
     * group once, so rows that share a place stay together in the module's order and rows beside different stock rows
     * go to each one.
     */
    public static Map<Place, List<ModuleRows.Row>> byPlace(Entry e) {
        Map<Place, List<ModuleRows.Row>> m = new LinkedHashMap<>();
        for (ModuleRows.Row r : e.rows.rows()) {
            m.computeIfAbsent(new Place(r.section, r.beside()), k -> new ArrayList<>()).add(r);
        }
        return m;
    }
}
