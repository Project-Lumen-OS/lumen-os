// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import org.lumen.json.Json;
import org.lumen.menu.FormerIds;

import java.util.ArrayList;
import java.util.HashSet;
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

    private QuickLayoutJson() {}

    /** The stored value, rows under their ids of today; null when there is none, it cannot be read or it is of a newer version. */
    public static QuickLayout parse(String json) {
        Map<?, ?> m = object(json);
        long v = Json.num(m, "v", 0);
        if (v < 1 || v > QuickLayout.VERSION) return null;
        Density d = Density.of(Json.str(m, "density", ""));
        if (d == null || !(m.get("items") instanceof List)) return null;
        List<Placement> items = new ArrayList<>();
        for (Object e : (List<?>) m.get("items")) {
            Map<?, ?> item = e instanceof Map ? (Map<?, ?>) e : null;
            String id = Json.str(item, "id", "");
            if (id.isEmpty()) return null;
            items.add(new Placement(FormerIds.now(id), Presentation.of(Json.str(item, "as", ""))));
        }
        List<String> seen = new ArrayList<>();
        for (String s : Json.strings(m, "seen")) seen.add(FormerIds.now(s));
        return upgrade(new QuickLayout((int) v, d, items, seen));
    }

    /** The object that a setting of the menu holds; null when there is none or it cannot be read. */
    static Map<?, ?> object(String json) {
        try {
            Object o = json == null || json.trim().isEmpty() ? null : Json.parse(json);
            return o instanceof Map ? (Map<?, ?>) o : null;
        } catch (Json.BadJson e) {
            return null;
        }
    }

    /** An older stored version brought up to {@link QuickLayout#VERSION}, one step at a time (version 1 is the first). */
    static QuickLayout upgrade(QuickLayout l) {
        return l.version == QuickLayout.VERSION ? l : null;
    }

    public static String write(QuickLayout l) {
        List<Object> items = new ArrayList<>();
        for (Placement p : l.items) items.add(new Json.Obj().put("id", p.id).put("as", p.as == null ? "" : p.as.token));
        return new Json.Obj().put("v", QuickLayout.VERSION).put("density", l.density.token).put("items", items).put("seen", l.seen).toString();
    }

    /**
     * The menu to show for {@code stored} on this projector now (null: the default). Ids this catalogue lacks are left
     * out (the stored value keeps them, the feature may come back), duplicates after the first go, a look the item
     * does not have becomes its preferred one, All settings and the pencil come back where they are missing, and a
     * menu too tall for the screen loses items from its end until it fits (the card never scrolls).
     */
    public static QuickLayout reconcile(QuickLayout stored, QuickCatalog cat, QuickLayout defaults) {
        if (stored == null) return defaults;
        List<Placement> out = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Placement p : stored.items) {
            QuickItem it = cat.get(p.id);
            if (it == null || !ids.add(p.id)) continue;
            out.add(new Placement(p.id, it.allows(p.as) ? p.as : it.preferred()));
        }
        for (String pin : new String[]{QuickCatalog.EDIT, org.lumen.menu.MenuSpec.GENERAL}) {
            QuickItem it = cat.get(pin);
            if (it == null || ids.contains(pin)) continue;
            Placement d = defaults.get(pin);
            out.add(new Placement(pin, d != null ? d.as : it.preferred()));
            ids.add(pin);
        }
        QuickLayout l = new QuickLayout(QuickLayout.VERSION, stored.density, out, stored.seen);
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
        return l;
    }

    /**
     * What to store after the user changed {@code edited}: those items, the ones {@code stored} keeps for features
     * missing now after the item they followed, and every catalogue id as seen.
     */
    public static QuickLayout toStore(QuickLayout stored, QuickLayout edited, QuickCatalog cat) {
        List<Placement> out = new ArrayList<>(edited.items);
        if (stored != null) {
            Placement before = null;
            for (Placement p : stored.items) {
                if (!cat.has(p.id) && !edited.has(p.id) && indexOf(out, p.id) < 0) {
                    int at = before == null ? 0 : indexOf(out, before.id) + 1;
                    out.add(Math.max(0, at), p);
                }
                before = p;
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        if (stored != null) seen.addAll(stored.seen);
        seen.addAll(cat.ids());
        return new QuickLayout(QuickLayout.VERSION, edited.density, out, seen);
    }

    private static int indexOf(List<Placement> l, String id) {
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i;
        return -1;
    }
}
