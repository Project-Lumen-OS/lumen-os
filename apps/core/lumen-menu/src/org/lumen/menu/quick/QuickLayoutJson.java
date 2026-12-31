// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.ToNumberPolicy;
import org.lumen.menu.FormerIds;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The stored quick menu as JSON and its repair on every read. Fail closed: a missing,
 * unreadable or newer value gives the default menu and is never written over (a newer build may own it). Nothing here
 * writes back by itself: the shown menu is the stored one repaired for this projector now.
 */
public final class QuickLayoutJson {
    /** The Settings.Secure key (per Android user). */
    public static final String KEY = "lumen_quick_menu";

    /** For what the menus store. It reads a whole number as a Long. */
    static final Gson GSON = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();

    private QuickLayoutJson() {}

    /** The stored value, rows under their ids of today; null when there is none, it cannot be read or it is of a newer version. */
    public static QuickLayout parse(String json) {
        Map<?, ?> m = object(json);
        if (m == null || !(m.get("v") instanceof Long v) || v < 1 || v > QuickLayout.VERSION) return null;
        Density d = Density.of(m.get("density") instanceof String name ? name : "");
        if (d == null || !(m.get("items") instanceof List<?> stored)) return null;
        List<Placement> items = new ArrayList<>();
        for (Object e : stored) {
            if (!(e instanceof Map<?, ?> item) || !(item.get("id") instanceof String id) || id.isEmpty()) return null;
            items.add(new Placement(FormerIds.now(id), Presentation.of(item.get("as") instanceof String as ? as : "")));
        }
        return upgrade(new QuickLayout(v.intValue(), d, items, ids(m.get("seen")), ids(m.get("away"))));
    }

    private static List<String> ids(Object stored) {
        List<String> out = new ArrayList<>();
        if (stored instanceof List<?> ids) for (Object id : ids) if (id instanceof String s) out.add(FormerIds.now(s));
        return out;
    }

    /** The object that a setting of the menu holds; null when there is none or it cannot be read. */
    static Map<?, ?> object(String json) {
        try {
            return GSON.fromJson(json, Object.class) instanceof Map<?, ?> m ? m : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    /** An older stored version brought up to {@link QuickLayout#VERSION}, one step at a time (version 1 is the first). */
    static QuickLayout upgrade(QuickLayout l) {
        return l.version == QuickLayout.VERSION ? l : null;
    }

    public static String write(QuickLayout l) {
        List<Object> items = new ArrayList<>();
        for (Placement p : l.items) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.id);
            item.put("as", p.as == null ? "" : p.as.token);
            items.add(item);
        }
        Map<String, Object> all = new LinkedHashMap<>();
        all.put("v", QuickLayout.VERSION);
        all.put("density", l.density.token);
        all.put("items", items);
        all.put("seen", l.seen);
        if (!l.away.isEmpty()) all.put("away", l.away);
        return GSON.toJson(all);
    }

    /**
     * The menu to show for {@code stored} on this projector now (null: the default). Ids this catalogue lacks are left
     * out (the stored value keeps them, the feature may come back), duplicates after the first go, a look the item
     * does not have becomes its preferred one, All settings and the pencil come back where they are missing, and a
     * menu too tall for the screen loses items from its end until it fits (the card never scrolls). What was away when
     * the user filled the card ({@link QuickLayout#away}) comes back to its place only if it takes none from the others.
     * Any item could be a circle once: such a one becomes a small tile where the others leave it room ({@link #placed}).
     */
    public static QuickLayout reconcile(QuickLayout stored, QuickCatalog cat, QuickLayout defaults) {
        if (stored == null) return defaults;
        List<Placement> out = new ArrayList<>();
        List<String> circles = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Placement p : stored.items) {
            QuickItem it = cat.get(p.id);
            if (it == null || !ids.add(p.id)) continue;
            if (p.as == Presentation.ROUND && !it.allows(p.as)) circles.add(p.id);
            else out.add(new Placement(p.id, it.allows(p.as) ? p.as : it.preferred()));
        }
        for (String pin : QuickCatalog.PINS) {
            QuickItem it = cat.get(pin);
            if (it == null || ids.contains(pin)) continue;
            Placement d = defaults.get(pin);
            out.add(new Placement(pin, d != null ? d.as : it.preferred()));
            ids.add(pin);
        }
        QuickLayout all = new QuickLayout(QuickLayout.VERSION, stored.density, out, stored.seen);
        QuickLayout l = all.with(out.stream().filter(p -> !stored.away.contains(p.id) || cat.get(p.id).pinned()).toList());
        while (!QuickPacker.pack(l).fits()) {
            int drop = -1;
            for (int i = l.items.size() - 1; i >= 0 && drop < 0; i--) {
                QuickItem it = cat.get(l.items.get(i).id);
                if (it != null && !it.pinned()) drop = i;
            }
            if (drop < 0) break;
            List<Placement> fewer = new ArrayList<>(l.items);
            fewer.remove(drop);
            l = l.with(fewer);
        }
        for (String id : stored.away) if (all.has(id)) l = back(l, all, id);
        for (String circle : circles) l = placed(l, circle);
        return l;
    }

    /** {@code l} with the item {@code id} where {@code all} has it, else {@code l}. */
    private static QuickLayout back(QuickLayout l, QuickLayout all, String id) {
        QuickLayout next = l.with(all.items.stream().filter(p -> p.id.equals(id) || l.has(p.id)).toList());
        return QuickPacker.pack(next).fits() ? next : l;
    }

    /**
     * {@code l} with the item {@code id} as a small tile: in the first gap of a tile line, from the top, else in a new line behind the last
     * tile. No other item changes its place in the order or its line. Without room it stays out, and the catalogue has it.
     */
    private static QuickLayout placed(QuickLayout l, String id) {
        List<Integer> places = QuickPlaces.gaps(l, Presentation.SMALL);
        places.add(QuickPlaces.end(l, Presentation.SMALL));
        for (int at : places) {
            QuickLayout next = QuickPlaces.with(l, at, new Placement(id, Presentation.SMALL));
            if (QuickPacker.pack(next).fits()) return next;
        }
        return l;
    }

    /**
     * What to store after the user changed {@code edited}: those items, the ones {@code stored} keeps for features
     * missing now after the item they followed, as away, and every catalogue id as seen (not the inputs and apps, which are never marked as new).
     */
    public static QuickLayout toStore(QuickLayout stored, QuickLayout edited, QuickCatalog cat) {
        List<Placement> out = new ArrayList<>(edited.items);
        List<String> away = new ArrayList<>();
        if (stored != null) {
            Placement before = null;
            for (Placement p : stored.items) {
                if (!cat.has(p.id) && !edited.has(p.id) && indexOf(out, p.id) < 0) {
                    int at = before == null ? 0 : indexOf(out, before.id) + 1;
                    out.add(Math.max(0, at), p);
                    away.add(p.id);
                }
                before = p;
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        if (stored != null) seen.addAll(stored.seen);
        for (QuickItem i : cat.items()) if (i.kind != ItemKind.SHORTCUT) seen.add(i.id);
        return new QuickLayout(QuickLayout.VERSION, edited.density, out, seen, away);
    }

    private static int indexOf(List<Placement> l, String id) {
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i;
        return -1;
    }
}
