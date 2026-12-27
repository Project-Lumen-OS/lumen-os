// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Store's showcase: the tabs (every entry, the updates, then each
 * category that has an entry), the cards of a tab in catalog order grouped by category, each with the state its card
 * shows. Plain Java, host tested; StoreActivity draws it.
 */
final class Shelf {
    /** One tab: every entry, the updates, or a category. */
    static final class Tab {
        enum Kind { ALL, UPDATES, CATEGORY }

        final Kind kind;
        /** CATEGORY: which one; else null. */
        final Catalog.Category category;
        final int count;

        private Tab(Kind kind, Catalog.Category category, List<Card> cards) {
            this.kind = kind;
            this.category = category;
            this.count = (int) cards.stream().filter(this::holds).count();
        }

        boolean holds(Card c) {
            return switch (kind) {
                case ALL -> true;
                case UPDATES -> c.state == Card.State.UPDATE;
                case CATEGORY -> c.module().category == category;
            };
        }

        /** The same tab of another showcase (a refresh keeps the tab the user is on). */
        boolean same(Tab t) {
            return t != null && t.kind == kind && t.category == category;
        }
    }

    final List<Tab> tabs;
    final List<Card> cards;

    private Shelf(List<Tab> tabs, List<Card> cards) {
        this.tabs = Collections.unmodifiableList(tabs);
        this.cards = Collections.unmodifiableList(cards);
    }

    /** The cards of {@code t} in showcase order. */
    List<Card> cards(Tab t) {
        return cards.stream().filter(t::holds).toList();
    }

    /** The tab of this showcase that is {@code t} of an older one, else the first (every entry). */
    Tab find(Tab t) {
        for (Tab x : tabs) if (x.same(t)) return x;
        return tabs.get(0);
    }

    /** The card of {@code pkg}, or null. */
    Card card(String pkg) {
        for (Card c : cards) if (c.pkg().equals(pkg)) return c;
        return null;
    }

    /**
     * The showcase of what the unit is offered: an entry it may not see is left out, the others stand by category
     * and then in catalog order; the tab Updates only while an update waits, a category tab only when it holds a card.
     *
     * @param installedNames versionName of each installed package (by package name)
     * @param ops            running or failed operations by package name
     */
    static Shelf of(List<Access.Offer> offers, Map<String, String> installedNames, Map<String, Card.Op> ops) {
        List<Card> cards = offers.stream().filter(o -> o.state != Access.State.HIDDEN)
                .map(o -> new Card(o, installedNames.getOrDefault(o.module.pkg, ""), ops.get(o.module.pkg)))
                .sorted(Comparator.comparing(c -> c.module().category)).toList();
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab(Tab.Kind.ALL, null, cards));
        tabs.add(new Tab(Tab.Kind.UPDATES, null, cards));
        for (Catalog.Category c : Catalog.Category.values()) tabs.add(new Tab(Tab.Kind.CATEGORY, c, cards));
        tabs.removeIf(t -> t.count == 0 && t.kind != Tab.Kind.ALL);
        return new Shelf(tabs, cards);
    }

    // ------------------------------------------------------------------ names
    /** A catalog name without its trailing beta mark ("Dynamic laser (beta)" -> "Dynamic laser"). */
    static String plainName(String name) {
        int at = betaAt(name);
        return at == -1 ? name : name.substring(0, at).trim();
    }

    /** True for a name that carries the beta mark the catalog writes ("(beta)", "(бета)", any case). */
    static boolean beta(String name) {
        return betaAt(name) != -1;
    }

    private static int betaAt(String name) {
        if (name == null) return -1;
        String t = name.trim().toLowerCase(Locale.ROOT);
        for (String mark : BETA_MARKS) {
            if (t.endsWith(mark) && t.length() > mark.length()) return name.lastIndexOf('(');
        }
        return -1;
    }

    private static final String[] BETA_MARKS = {"(beta)", "(бета)"};
}
