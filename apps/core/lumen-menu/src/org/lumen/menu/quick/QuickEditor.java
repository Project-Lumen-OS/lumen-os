// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import java.util.ArrayList;
import java.util.List;

/**
 * The pencil editor's changes as plain steps (DATA_MODEL section 5): add, remove, look, move, density, reset. Every
 * step keeps the card on the screen: a change that would make it taller than the screen is refused ({@link
 * EditResult#FULL}, decision 3: refuse and suggest a smaller look or the list, no scrolling). All settings and
 * the pencil are never removed. Nothing is stored here; {@link #toStore} says what the store gets when done.
 */
public final class QuickEditor {
    /** Directions of {@link #move}, the MenuLayout values. */
    public static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3;

    private final QuickCatalog cat;
    private final QuickLayout defaults;
    private QuickLayout work;
    private boolean changed, reset;

    public QuickEditor(QuickCatalog cat, QuickLayout defaults, QuickLayout shown) {
        this.cat = cat;
        this.defaults = defaults;
        this.work = shown == null ? defaults : shown;
    }

    public QuickLayout layout() { return work; }

    public QuickCatalog catalog() { return cat; }

    /** True once a step changed the menu. */
    public boolean changed() { return changed; }

    public boolean inMenu(String id) { return work.has(id); }

    /** The item's look now, or null when it is not in the menu. */
    public Presentation look(String id) {
        Placement p = work.get(id);
        return p == null ? null : p.as;
    }

    /** "Новое" in the catalogue: the user has a menu of his own and never saw this item in the editor. */
    public static boolean isNew(QuickLayout stored, String id) { return stored != null && !stored.seen.contains(id); }

    private EditResult apply(QuickLayout next) {
        if (next.sameMenu(work)) return EditResult.SAME;
        if (!QuickPacker.pack(next).fits()) return EditResult.FULL;
        work = next;
        changed = true;
        reset = false;
        return EditResult.DONE;
    }

    /**
     * Adds {@code id} where the card has room (the editor then moves it): its preferred look first, then each smaller
     * look it allows; per look first after the last tile, then into a free place of an earlier tile line (the gap a
     * removed tile left), a circle into a free place of the top row. FULL only when no look fits anywhere, so one free
     * small place takes a new item whatever its preferred look (a TITAN user saw «the menu is full» beside a gap).
     */
    public EditResult add(String id) {
        QuickItem it = cat.get(id);
        if (it == null) return EditResult.UNKNOWN;
        if (work.has(id)) return EditResult.SAME;
        for (Presentation as : it.allowed()) {
            if (as == Presentation.FOOTER) continue;          // All settings and the pencil only, never added
            for (int at : places(work, as)) {
                List<Placement> l = new ArrayList<>(work.items);
                l.add(at, new Placement(id, as));
                QuickLayout next = work.with(l);
                if (QuickPacker.pack(next).fits()) return apply(next);
            }
        }
        return EditResult.FULL;
    }

    /**
     * Where an added item of look {@code as} may go, in this order: a tile after the last tile (above the sliders),
     * then after the last cell of every tile line with units left, the lowest line first (a tile put there fills the
     * gap and leaves every other line as it was); anything else at the end.
     */
    private static List<Integer> places(QuickLayout l, Presentation as) {
        List<Integer> out = new ArrayList<>();
        out.add(at(l.items, as));
        if (as != Presentation.WIDE && as != Presentation.SMALL || l.density == Density.LIST) return out;
        List<QuickPacker.Line> lines = QuickPacker.pack(l).lines;
        for (int i = lines.size() - 1; i >= 0; i--) {
            QuickPacker.Line ln = lines.get(i);
            if (ln.kind != LineKind.TILES || !ln.takes(as)) continue;
            int after = indexOf(l.items, ln.cells.get(ln.cells.size() - 1).id) + 1;
            if (!out.contains(after)) out.add(after);
        }
        return out;
    }

    /**
     * Where an added item goes first: a tile after the last tile (above the sliders, so a free place of the last tile
     * line takes it), anything else at the end.
     */
    private static int at(List<Placement> l, Presentation as) {
        if (as != Presentation.WIDE && as != Presentation.SMALL) return l.size();
        for (int i = l.size() - 1; i >= 0; i--) {
            if (l.get(i).as == Presentation.WIDE || l.get(i).as == Presentation.SMALL) return i + 1;
        }
        for (int i = 0; i < l.size(); i++) if (l.get(i).as == Presentation.SLIDER || l.get(i).as == Presentation.FOOTER) return i;
        return l.size();
    }

    public EditResult remove(String id) {
        QuickItem it = cat.get(id);
        if (it == null || !work.has(id)) return EditResult.UNKNOWN;
        if (it.pinned()) return EditResult.PINNED;
        List<Placement> l = new ArrayList<>(work.items);
        l.remove(work.indexOf(id));
        return apply(work.with(l));
    }

    public EditResult setLook(String id, Presentation as) {
        QuickItem it = cat.get(id);
        if (it == null || !work.has(id) || !it.allows(as)) return EditResult.UNKNOWN;
        List<Placement> l = new ArrayList<>(work.items);
        l.set(work.indexOf(id), new Placement(id, as));
        return apply(work.with(l));
    }

    public EditResult setDensity(Density d) {
        return d == null ? EditResult.UNKNOWN : apply(work.with(d));
    }

    /**
     * Moves {@code id} one place: LEFT / RIGHT before the previous or after the next item of the same zone (the circles,
     * the footer, the card body), UP / DOWN into the line above or below at the same column (in a list: one row).
     */
    public EditResult move(String id, int dir) {
        int i = work.indexOf(id);
        if (i < 0) return EditResult.UNKNOWN;
        Presentation zone = zone(work.items.get(i).as);
        List<Placement> l = new ArrayList<>(work.items);
        Placement me = l.remove(i);
        int to;
        boolean body = zone == null, list = work.density == Density.LIST;
        if (!body && (dir == UP || dir == DOWN)) return EditResult.SAME;
        if (dir == LEFT || dir == RIGHT || list) {
            boolean back = dir == LEFT || dir == UP;
            int j = neighbour(work.items, i, zone, back);
            if (j < 0) return EditResult.SAME;
            to = j;                        // back: before it; on: after it (it moved to j - 1 when this one left)
        } else {
            QuickPacker.Card card = QuickPacker.pack(work);
            int line = card.lineOf(id);
            int target = dir == UP ? line - 1 : line + 1;
            if (line < 0 || target < 0 || target >= card.lines.size()) return EditResult.SAME;
            QuickPacker.Line from = card.lines.get(line), there = card.lines.get(target);
            int col = indexOf(from.cells, id);
            Placement t = there.cells.get(QuickPacker.under(from.left(col), from.left(col) + from.width(col), there.spans()));
            // up and down swap places with the tile under its middle: a wide tile under a wide one leaves no hole
            List<Placement> w = new ArrayList<>(work.items);
            int j = indexOf(w, t.id);
            w.set(j, work.items.get(i));
            w.set(i, t);
            return apply(work.with(w));
        }
        l.add(Math.max(0, Math.min(l.size(), to)), me);
        QuickLayout next = work.with(l);
        if (body && !list && !QuickPacker.pack(next).fits()) {
            // a full card: the tiles after it would need a new line, so it trades places with the next tile of its
            // own look that way instead (the lines stay as they are, the card keeps its height)
            int j = sameLook(work.items, i, dir == LEFT);
            if (j >= 0) {
                List<Placement> w = new ArrayList<>(work.items);
                w.set(i, work.items.get(j));
                w.set(j, me);
                next = work.with(w);
            }
        }
        return apply(next);
    }

    /** Index of the next item of the card body with the look of {@code items[i]} before or after it, or -1. */
    private static int sameLook(List<Placement> items, int i, boolean back) {
        Presentation as = items.get(i).as;
        for (int j = back ? i - 1 : i + 1; j >= 0 && j < items.size(); j += back ? -1 : 1) {
            if (items.get(j).as == as) return j;
        }
        return -1;
    }

    /** The zone of a look for moves: ROUND, FOOTER or null for the card body. */
    private static Presentation zone(Presentation p) {
        return p == Presentation.ROUND || p == Presentation.FOOTER ? p : null;
    }

    /** Index in {@code items} of the next item of the same zone before or after {@code i}, or -1. */
    private static int neighbour(List<Placement> items, int i, Presentation zone, boolean back) {
        for (int j = back ? i - 1 : i + 1; j >= 0 && j < items.size(); j += back ? -1 : 1) {
            if (zone(items.get(j).as) == zone) return j;
        }
        return -1;
    }

    private static int indexOf(List<Placement> l, String id) {
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i;
        return -1;
    }

    /** The menu as it was before a move (BACK while moving): no check, it was shown before. */
    public void restore(QuickLayout before) {
        if (before == null) return;
        work = before;
    }

    /** Back to today's menu: when done without a later change the stored value is deleted. */
    public void reset() {
        if (!work.sameMenu(defaults) || !reset) changed = true;
        work = defaults;
        reset = true;
    }

    /** True when the last step was a reset (done then deletes the stored value). */
    public boolean wasReset() { return reset; }

    /** The value to store when done: null = delete it (a reset), else the menu with the hidden items kept. */
    public QuickLayout toStore(QuickLayout stored) {
        return reset ? null : QuickLayoutJson.toStore(stored, work, cat);
    }
}
