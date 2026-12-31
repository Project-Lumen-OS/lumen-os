// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import org.lumen.menu.Beside;
import org.lumen.menu.MenuSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** What the pencil editor offers on this projector now: the items that the sources of the quick menu have, each in its group. */
public final class QuickCatalog {
    /** The pencil: opens the editor, pinned like All settings. */
    public static final String EDIT = "edit";
    /** What is always in the menu, in the order of the top row. */
    public static final List<String> PINS = List.of(EDIT, MenuSpec.GENERAL);
    /** What the ids of the inputs and of the apps begin with. */
    public static final String INPUT = "input:", APP = "app:";
    /** The group of the installed apps, before the settings: no page of the menu has them. */
    public static final String APPS = "apps";
    /** Groups of card items that are no All settings category (their rows sit on another page), after the categories. */
    public static final List<String> GROUPS = List.of(MenuSpec.PICTURE, MenuSpec.SOUND,
            MenuSpec.KEYSTONE, MenuSpec.FOCUS, MenuSpec.PROJECTION, MenuSpec.GAME, MenuSpec.GENERAL);

    private final Map<String, QuickItem> items;
    /** The editor's groups: the apps, the All settings categories in the rail's order (MenuSpec.allSettings), then {@link #GROUPS}. */
    private final List<String> order;

    private QuickCatalog(Map<String, QuickItem> items, List<String> order) {
        this.items = items;
        this.order = order;
    }

    /**
     * The catalogue of {@code offered} for the menu {@code spec}, in that order. An item of a group that this menu does not have stands under
     * General. Of two items with one id the first counts.
     *
     * <p>The rows Store modules declare and allow on the quick menu ({@link QuickItem#addOn}) come last,
     * each right after the first row it stands beside (its places) that the menu has, under that row's category,
     * as the menu shows it; a row beside none of them after the model's own, under the category of its
     * page when this menu has it, else under General. Rows beside one anchor stand in the order of their keys.
     */
    public static QuickCatalog of(MenuSpec spec, List<QuickItem> offered) {
        List<String> order = new ArrayList<>();
        order.add(APPS);
        order.addAll(spec.allSettings);
        for (String g : GROUPS) if (!order.contains(g)) order.add(g);
        Map<String, QuickItem> own = new LinkedHashMap<>();
        for (QuickItem i : offered) if (i.beside == null) own.putIfAbsent(i.id, order.contains(i.group) ? i : i.in(MenuSpec.GENERAL, i.section));
        List<QuickItem> list = new ArrayList<>(own.values());
        for (QuickItem i : offered) if (i.beside != null && list.stream().noneMatch(o -> o.id.equals(i.id))) addOn(list, i, own.keySet(), order, spec.allSettings);
        Map<String, QuickItem> items = new LinkedHashMap<>();
        for (QuickItem i : list) items.put(i.id, i);
        return new QuickCatalog(Collections.unmodifiableMap(items), Collections.unmodifiableList(order));
    }

    private static void addOn(List<QuickItem> list, QuickItem a, Set<String> own, List<String> groups, List<String> sections) {
        String anchor = Beside.pick(a.beside, own::contains);
        if (anchor == null) {
            list.add(a.in(groups.contains(a.group) ? a.group : MenuSpec.GENERAL, sections.contains(a.section) ? a.section : null));
            return;
        }
        List<String> ids = list.stream().map(i -> i.id).toList();
        Set<String> others = list.stream().filter(i -> anchor.equals(Beside.pick(i.beside, own::contains))).map(i -> i.id).collect(Collectors.toSet());
        int at = ids.indexOf(anchor);
        QuickItem first = list.get(at);
        list.add(Beside.insertAt(ids, at, others, a.id), a.in(first.group, first.section));
    }

    public List<QuickItem> items() { return new ArrayList<>(items.values()); }

    public QuickItem get(String id) { return items.get(id); }

    public boolean has(String id) { return items.containsKey(id); }

    /** The items of {@code group}, in catalogue order (the card's own items first, then the page's rows). */
    public List<QuickItem> group(String group) { return items.values().stream().filter(i -> i.group.equals(group)).toList(); }

    /** Every group in the editor's order, also those that have no item now. */
    public List<String> order() { return order; }

    /** The groups that have items, in the editor's order. */
    public List<String> groups() { return order.stream().filter(g -> !group(g).isEmpty()).toList(); }

    /**
     * The items whose name {@code title} gives, or whose words, match {@code query} ({@link #matches}),
     * by group: "memc" finds Motion smoothing in every language.
     */
    public List<QuickItem> find(String query, java.util.function.Function<String, CharSequence> title) {
        List<QuickItem> out = new ArrayList<>();
        for (String g : groups()) for (QuickItem i : group(g)) if (matches(title.apply(i.id) + " " + i.words, query)) out.add(i);
        return out;
    }

    /**
     * The editor's search: every word of {@code query} is in {@code text}, case and ё/е ignored ("memc", "чёрн" finds
     * Динамический черный). An empty query matches nothing (the whole list shows instead).
     */
    public static boolean matches(CharSequence text, String query) {
        String q = fold(query), t = fold(text == null ? null : text.toString());
        if (q.isEmpty() || t.isEmpty()) return false;
        for (String w : q.split(" +")) if (!t.contains(w)) return false;
        return true;
    }

    private static String fold(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ").trim();
    }

    public List<String> ids() { return new ArrayList<>(items.keySet()); }
}
