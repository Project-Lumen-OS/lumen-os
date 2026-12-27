// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FormerIds;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All settings as the user arranged it, hidden rows and their order, as the quick menu
 * editor has them for the card: per section page the rows in his order and the rows he hid. One JSON in Settings.Secure {@link #KEY}
 * of the current user, nothing stored until the first change, read again whenever All settings opens (the settings
 * backup of Lumen Home may have restored it). Plain Java, no Android, no model checks: a row this projector does not
 * have is simply never shown, a row that came with an update stands at the end of its group. Rows move within their
 * group (the block under one header), so headers keep their rows. Immutable: every change gives a new layout.
 */
public final class FullLayout {
    public static final String KEY = "lumen_full_menu";
    public static final int VERSION = 1;
    private static final int MAX_ROWS = 400;
    public static final FullLayout EMPTY = new FullLayout(new HashMap<>(), new LinkedHashSet<>());

    /** section -> row ids in the user's order */
    private final Map<String, List<String>> order;
    /** "section/row id" of every hidden row */
    private final Set<String> hidden;

    private FullLayout(Map<String, List<String>> order, Set<String> hidden) {
        this.order = order;
        this.hidden = hidden;
    }

    public boolean isEmpty() {
        return hidden.isEmpty() && order.isEmpty();
    }

    private static String key(String section, FeatureId f) {
        return section + "/" + f.id;
    }

    public boolean shown(String section, FeatureId f) {
        return !hidden.contains(key(section, f));
    }

    /** The rows of one group of {@code section} as the page shows them: the user's order, hidden ones left out. */
    public List<FeatureId> arrange(String section, List<FeatureId> group) {
        List<FeatureId> out = new ArrayList<>();
        for (FeatureId f : ordered(section, group)) if (shown(section, f)) out.add(f);
        return out;
    }

    /** Every row of the group in the user's order (hidden ones too): the editor's list. */
    public List<FeatureId> ordered(String section, List<FeatureId> group) {
        List<String> o = order.get(section);
        if (o == null || o.isEmpty()) return new ArrayList<>(group);
        List<FeatureId> known = new ArrayList<>(), later = new ArrayList<>();
        for (FeatureId f : group) (o.contains(f.id) ? known : later).add(f);
        known.sort((a, b) -> Integer.compare(o.indexOf(a.id), o.indexOf(b.id)));
        known.addAll(later);
        return known;
    }

    /** The row shown again or hidden. */
    public FullLayout toggle(String section, FeatureId f) {
        Set<String> h = new LinkedHashSet<>(hidden);
        if (!h.remove(key(section, f))) h.add(key(section, f));
        return new FullLayout(copy(order), h);
    }

    /**
     * The row moved {@code delta} places (-1 up, 1 down) inside its group ({@code groups}: the section's groups in the
     * stock order); null when it is already at the group's edge or not in it.
     */
    public FullLayout move(String section, List<List<FeatureId>> groups, FeatureId f, int delta) {
        List<FeatureId> mine = null;
        for (List<FeatureId> g : groups) if (g.contains(f)) mine = g;
        if (mine == null || delta == 0) return null;
        List<FeatureId> now = ordered(section, mine);
        int at = now.indexOf(f), to = at + Integer.signum(delta);
        if (to < 0 || to >= now.size()) return null;
        Collections.swap(now, at, to);
        List<String> ids = new ArrayList<>();
        for (List<FeatureId> g : groups) for (FeatureId x : (g == mine ? now : ordered(section, g))) ids.add(x.id);
        Map<String, List<String>> o = copy(order);
        o.put(section, ids);
        return new FullLayout(o, new LinkedHashSet<>(hidden));
    }

    /** One page back to how it came. */
    public FullLayout reset(String section) {
        Map<String, List<String>> o = copy(order);
        o.remove(section);
        Set<String> h = new LinkedHashSet<>();
        for (String k : hidden) if (!k.startsWith(section + "/")) h.add(k);
        return new FullLayout(o, h);
    }

    private static Map<String, List<String>> copy(Map<String, List<String>> m) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : m.entrySet()) out.put(e.getKey(), new ArrayList<>(e.getValue()));
        return out;
    }

    // ------------------------------------------------------------------ JSON

    /**
     * The stored value, rows under their ids of today; null when there is none, it cannot be read or it is of a newer version
     * (never written over).
     */
    public static FullLayout parse(String json) {
        Map<?, ?> m = QuickLayoutJson.object(json);
        if (m == null || !(m.get("v") instanceof Long v) || v < 1 || v > VERSION) return null;
        Map<String, List<String>> order = new LinkedHashMap<>();
        if (m.get("order") instanceof Map<?, ?> sections) {
            sections.forEach((section, rows) -> {
                List<String> ids = rows instanceof List<?> l ? known(l) : List.of();
                if (!ids.isEmpty()) order.put(String.valueOf(section), ids);
            });
        }
        Set<String> hidden = new LinkedHashSet<>();
        if (m.get("hidden") instanceof List<?> keys) for (Object key : keys) {
            int slash = key instanceof String k ? k.indexOf('/') : -1;
            FeatureId f = slash > 0 ? row(key.toString().substring(slash + 1)) : null;
            if (f != null && hidden.size() < MAX_ROWS) hidden.add(key(key.toString().substring(0, slash), f));
        }
        return new FullLayout(order, hidden);
    }

    /** The ids of the rows that there are, each once. */
    private static List<String> known(List<?> stored) {
        List<String> ids = new ArrayList<>();
        for (Object x : stored) {
            FeatureId f = row(x);
            if (f != null && !ids.contains(f.id) && ids.size() < MAX_ROWS) ids.add(f.id);
        }
        return ids;
    }

    /** The row that was stored as {@code id}, null when there is none any more. */
    private static FeatureId row(Object id) { return id instanceof String s ? FeatureId.known(FormerIds.now(s)) : null; }

    public String write() {
        Map<String, Object> all = new LinkedHashMap<>();
        all.put("v", VERSION);
        all.put("order", order);
        all.put("hidden", hidden);
        return QuickLayoutJson.GSON.toJson(all);
    }
}
