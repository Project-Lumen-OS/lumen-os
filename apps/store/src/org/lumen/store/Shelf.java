// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Store's showcase (owner pick 2026-12-13, option A "Витрина"): the tabs (every entry, the updates, then each
 * category that has an entry), the cards of a tab in catalog order grouped by category, each with the state its card
 * shows. Plain Java, host tested; StoreActivity draws it. What is offered and what runs comes from {@link StoreView}.
 */
final class Shelf {
    /** What one card says under the name (its icon and colour follow). */
    enum State {
        /** Installed, not part of the image: "Installed". */
        INSTALLED,
        /** Installed with the image and kept (a Lumen app, Core, a required module): "Part of the system". */
        BUILT_IN,
        /** A newer build waits: "Update". */
        UPDATE,
        /** Not installed, a build fits: "Not installed". */
        AVAILABLE,
        /** Only a newer Lumen OS than the unit's gets a build: "Update Lumen OS". */
        NEEDS_OS,
        /** The build needs a newer Lumen Core, which the Store updates first: "Update Lumen Core". */
        NEEDS_CORE,
        /** A Core update is staged: "After a restart". */
        RESTART,
        /** A package of that name signed by someone else: "Name taken", never touched. */
        REFUSED,
        DOWNLOADING, INSTALLING, REMOVING,
        /** The last operation did not finish ({@link StoreView.Op#why} says where). */
        FAILED;

        /** An operation runs: the card shows it, the page shows its steps and only Back. */
        boolean running() { return this == DOWNLOADING || this == INSTALLING || this == REMOVING; }
    }

    /** One tab: every entry, the updates, or a category. */
    static final class Tab {
        enum Kind { ALL, UPDATES, CATEGORY }

        final Kind kind;
        /** CATEGORY: which one; else null. */
        final Catalog.Category category;
        final int count;

        Tab(Kind kind, Catalog.Category category, int count) {
            this.kind = kind;
            this.category = category;
            this.count = count;
        }

        boolean holds(Card c) {
            switch (kind) {
                case ALL: return true;
                case UPDATES: return c.state == State.UPDATE;
                default: return c.module().category == category;
            }
        }

        /** The same tab of another showcase (a refresh keeps the tab the user is on). */
        boolean same(Tab t) {
            return t != null && t.kind == kind && t.category == category;
        }
    }

    /** One card: the list item of StoreView, its state and the name split from its "(beta)" mark. */
    static final class Card {
        final StoreView.Item item;
        final State state;

        Card(StoreView.Item item, State state) {
            this.item = item;
            this.state = state;
        }

        Catalog.Module module() { return item.offer.module; }

        String pkg() { return item.offer.module.pkg; }
    }

    final List<Tab> tabs;
    final List<Card> cards;

    private Shelf(List<Tab> tabs, List<Card> cards) {
        this.tabs = Collections.unmodifiableList(tabs);
        this.cards = Collections.unmodifiableList(cards);
    }

    /** The cards of {@code t} in showcase order. */
    List<Card> cards(Tab t) {
        List<Card> out = new ArrayList<>();
        for (Card c : cards) if (t.holds(c)) out.add(c);
        return out;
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

    /** Cards waiting for an update (the badge of the Updates tab). */
    int updates() {
        int n = 0;
        for (Card c : cards) if (c.state == State.UPDATE) n++;
        return n;
    }

    /**
     * The showcase of {@code v}: every listed item (StoreView leaves out what the unit may not see), ordered by category
     * and then by catalog order ({@code offers}); the tab Updates only while an update waits, a category tab only when
     * it holds a card.
     */
    static Shelf of(List<Access.Offer> offers, StoreView v) {
        Map<String, Integer> order = new HashMap<>();
        for (int i = 0; i < offers.size(); i++) order.put(offers.get(i).module.pkg, i);
        List<Card> cards = new ArrayList<>();
        for (StoreView.Item it : v.installed) cards.add(new Card(it, state(it)));
        for (StoreView.Item it : v.available) cards.add(new Card(it, state(it)));
        cards.sort(Comparator.comparingInt((Card c) -> c.module().category.ordinal())
                .thenComparingInt(c -> order.getOrDefault(c.pkg(), Integer.MAX_VALUE)));
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab(Tab.Kind.ALL, null, cards.size()));
        int updates = 0;
        int[] per = new int[Catalog.Category.values().length];
        for (Card c : cards) {
            if (c.state == State.UPDATE) updates++;
            per[c.module().category.ordinal()]++;
        }
        if (updates > 0) tabs.add(new Tab(Tab.Kind.UPDATES, null, updates));
        for (Catalog.Category c : Catalog.Category.values()) {
            if (per[c.ordinal()] > 0) tabs.add(new Tab(Tab.Kind.CATEGORY, c, per[c.ordinal()]));
        }
        return new Shelf(tabs, cards);
    }

    /** The card state of a list item. */
    static State state(StoreView.Item it) {
        switch (it.line) {
            case UPDATE: return State.UPDATE;
            case AVAILABLE: return State.AVAILABLE;
            case NEEDS_OS: return State.NEEDS_OS;
            case NEEDS_CORE: return State.NEEDS_CORE;
            case RESTART: return State.RESTART;
            case REFUSED: return State.REFUSED;
            case DOWNLOADING: return State.DOWNLOADING;
            case INSTALLING: return State.INSTALLING;
            case REMOVING: return State.REMOVING;
            case FAILED: return State.FAILED;
            default: return it.offer.kept == Access.Kept.NONE ? State.INSTALLED : State.BUILT_IN;
        }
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
