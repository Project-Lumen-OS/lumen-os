// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * A quick menu as the user arranged it (Settings.Secure lumen_quick_menu, one JSON per Android user): the look of the
 * card, the items in menu order with their looks, every catalogue id that there was when he changed it last (others
 * get the "Новое" mark in the editor, nothing is added by itself), and those of his items that had nothing behind them then. Immutable.
 */
public final class QuickLayout {
    public static final int VERSION = 1;

    public final int version;
    public final Density density;
    public final List<Placement> items;
    public final List<String> seen;
    /** What he did not see on the card when he changed it last: an app that was not installed, a module that was off. He filled the card without it. */
    public final List<String> away;

    public QuickLayout(int version, Density density, List<Placement> items, Collection<String> seen) { this(version, density, items, seen, List.of()); }

    QuickLayout(int version, Density density, List<Placement> items, Collection<String> seen, Collection<String> away) {
        this.version = version;
        this.density = density == null ? Density.TILES : density;
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.seen = Collections.unmodifiableList(new ArrayList<>(new LinkedHashSet<>(seen)));
        this.away = List.copyOf(away);
    }

    public QuickLayout with(List<Placement> items) { return new QuickLayout(version, density, items, seen, away); }

    public QuickLayout with(Density d) { return new QuickLayout(version, d, items, seen, away); }

    public QuickLayout seen(Collection<String> ids) { return new QuickLayout(version, density, items, ids, away); }

    public int indexOf(String id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(id)) return i;
        return -1;
    }

    public boolean has(String id) { return indexOf(id) >= 0; }

    /** The menu without the items whose id starts with {@code prefix} (the rows of a removed Store module), else this. */
    public QuickLayout without(String prefix) {
        List<Placement> kept = new java.util.ArrayList<>();
        for (Placement p : items) if (!p.id.startsWith(prefix)) kept.add(p);
        return kept.size() == items.size() ? this : with(kept);
    }

    /** The placement of {@code id}, or null. */
    public Placement get(String id) {
        int i = indexOf(id);
        return i < 0 ? null : items.get(i);
    }

    /** Same items, looks and density (what the user sees; the seen list does not count). */
    public boolean sameMenu(QuickLayout o) { return o != null && density == o.density && items.equals(o.items); }

    @Override public String toString() { return density.token + " " + items; }
}
