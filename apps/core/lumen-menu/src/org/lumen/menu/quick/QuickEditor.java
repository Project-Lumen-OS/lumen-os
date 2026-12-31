// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import org.lumen.menu.Arrow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The pencil editor's changes as plain steps: add, replace, remove, look, move, density, reset. Every
 * step keeps the card on the screen: a change that would make it taller than the screen is refused ({@link
 * EditResult#FULL}, the card never scrolls), and a new item can take the place of another one then. All settings and
 * the pencil are never removed. Nothing is stored here; {@link #toStore} says what the store gets when done.
 */
public final class QuickEditor {
    /** The catalogue at the start: an item of the stored menu that it lacks is not on the card, so no step of the user took it away. */
    private final QuickCatalog first;
    private QuickCatalog cat;
    private final QuickLayout defaults;
    private QuickLayout work;
    private boolean changed, reset;
    /** What went out of the menu here, the last one first. */
    private final Deque<String> gone = new ArrayDeque<>();

    public QuickEditor(QuickCatalog cat, QuickLayout defaults, QuickLayout shown) {
        this.first = this.cat = cat;
        this.defaults = defaults;
        this.work = shown == null ? defaults : shown;
    }

    public QuickLayout layout() { return work; }

    public QuickCatalog catalog() { return cat; }

    /** There are other items than at the start: the apps were read, an input came. The menu stays as it is. */
    public void offer(QuickCatalog now) { cat = now; }

    /** What the list begins with, nothing that is in the menu: what left it, also on the way from {@code stored} to the card, then what people add most. */
    public List<QuickItem> often(QuickLayout stored) {
        Set<String> left = new LinkedHashSet<>(gone);
        if (stored != null) for (Placement p : stored.items) left.add(p.id);
        return QuickOften.of(cat, work, left);
    }

    /** True once a step changed the menu. */
    public boolean changed() { return changed; }

    public boolean inMenu(String id) { return work.has(id); }

    /** The item's look now, or null when it is not in the menu. */
    public Presentation look(String id) {
        Placement p = work.get(id);
        return p == null ? null : p.as;
    }

    /** "Новое" in the catalogue: the user has a menu of his own, and there was no such item when he changed it last. */
    public static boolean isNew(QuickLayout stored, QuickItem it) {
        return stored != null && it.kind != ItemKind.SHORTCUT && !stored.seen.contains(it.id);
    }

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
     * removed tile left), the lowest line first. FULL only when no look fits anywhere, so one free
     * small place takes a new item whatever its preferred look.
     */
    public EditResult add(String id) {
        QuickItem it = cat.get(id);
        if (it == null) return EditResult.UNKNOWN;
        if (work.has(id)) return EditResult.SAME;
        QuickLayout next = with(id, it.kind);
        return next == null ? EditResult.FULL : apply(next);
    }

    /** One more item of this kind has room on the card. */
    public boolean room(ItemKind kind) { return with("", kind) != null; }

    /** The menu with one more item, null when no look of its kind fits anywhere. */
    private QuickLayout with(String id, ItemKind kind) {
        for (Presentation as : Presentations.of(kind)) {
            List<Integer> places = QuickPlaces.gaps(work, as);
            places.add(QuickPlaces.end(work, as));
            for (int i = places.size() - 1; i >= 0; i--) {
                QuickLayout next = QuickPlaces.with(work, places.get(i), new Placement(id, as));
                if (QuickPacker.pack(next).fits()) return next;
            }
        }
        return null;
    }

    /** {@code id} could stand where {@code old} is. */
    public boolean canReplace(String old, String id) { return instead(old, id) != null; }

    /** Puts {@code id} exactly where {@code old} is, on a card that has no other place for it. */
    public EditResult replace(String old, String id) {
        QuickLayout next = instead(old, id);
        if (next == null) return EditResult.FULL;
        left(old);
        return apply(next);
    }

    /**
     * The menu with {@code id} in the place and the look of {@code old}, or in the first look of its own that fits there (a tile for a
     * slider). A tile for a tile moves nothing else. Null: {@code old} stays always, or {@code id} does not fit there.
     */
    private QuickLayout instead(String old, String id) {
        QuickItem it = cat.get(id), was = cat.get(old);
        if (it == null || was != null && was.pinned() || work.has(id) || !work.has(old)) return null;
        List<Presentation> looks = new ArrayList<>(it.allowed());
        if (looks.remove(look(old))) looks.add(0, look(old));
        for (Presentation as : looks) {
            List<Placement> l = new ArrayList<>(work.items);
            l.set(work.indexOf(old), new Placement(id, as));
            if (QuickPacker.pack(work.with(l)).fits()) return work.with(l);
        }
        return null;
    }

    private void left(String id) {
        gone.remove(id);
        gone.addFirst(id);
    }

    public EditResult remove(String id) {
        QuickItem it = cat.get(id);
        if (it == null || !work.has(id)) return EditResult.UNKNOWN;
        if (it.pinned()) return EditResult.PINNED;
        left(id);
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
    public EditResult move(String id, Arrow dir) {
        int i = work.indexOf(id);
        if (i < 0) return EditResult.UNKNOWN;
        Presentation zone = zone(work.items.get(i).as);
        if (dir.sideways() || zone == null && work.density == Density.LIST) return moveAlong(i, zone, dir == Arrow.LEFT || dir == Arrow.UP);
        return zone == null ? moveLine(i, dir == Arrow.UP) : EditResult.SAME;
    }

    private EditResult moveAlong(int i, Presentation zone, boolean back) {
        int j = next(i, back, as -> zone(as) == zone);
        if (j < 0) return EditResult.SAME;
        List<Placement> l = new ArrayList<>(work.items);
        l.add(j, l.remove(i));                                  // back: before it; on: after it, for it moved up when this one left
        QuickLayout moved = work.with(l);
        if (zone == null && work.density != Density.LIST && !QuickPacker.pack(moved).fits()) {
            // a full card: the tiles after it would need a new line, so it trades places with the next tile of its
            // own look that way instead (the lines stay as they are, the card keeps its height)
            Presentation look = work.items.get(i).as;
            int same = next(i, back, as -> as == look);
            if (same >= 0) moved = swapped(i, same);
        }
        return apply(moved);
    }

    /** Up and down swap places with the tile under its middle: a wide tile under a wide one leaves no hole. */
    private EditResult moveLine(int i, boolean up) {
        String id = work.items.get(i).id;
        QuickPacker.Card card = QuickPacker.pack(work);
        int line = card.lineOf(id), target = up ? line - 1 : line + 1;
        if (line < 0 || target < 0 || target >= card.lines.size()) return EditResult.SAME;
        QuickPacker.Line from = card.lines.get(line), there = card.lines.get(target);
        int col = indexOf(from.cells, id);
        Placement under = there.cells.get(QuickPacker.under(from.left(col), from.left(col) + from.width(col), there.spans()));
        return apply(swapped(i, indexOf(work.items, under.id)));
    }

    private QuickLayout swapped(int i, int j) {
        List<Placement> l = new ArrayList<>(work.items);
        Collections.swap(l, i, j);
        return work.with(l);
    }

    /** Index of the next item before or after {@code i} whose look is one of {@code like}, or -1. */
    private int next(int i, boolean back, Predicate<Presentation> like) {
        for (int j = back ? i - 1 : i + 1; j >= 0 && j < work.items.size(); j += back ? -1 : 1) if (like.test(work.items.get(j).as)) return j;
        return -1;
    }

    /** The zone of a look for moves: ROUND, FOOTER or null for the card body. */
    private static Presentation zone(Presentation p) {
        return p == Presentation.ROUND || p == Presentation.FOOTER ? p : null;
    }

    private static int indexOf(List<Placement> l, String id) {
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i;
        return -1;
    }

    /** The menu as it was before a move (BACK while moving): no check, it was shown before. The default one is a reset again. */
    public void restore(QuickLayout before) {
        if (before == null) return;
        work = before;
        reset = before == defaults;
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
        return reset ? null : QuickLayoutJson.toStore(stored, work, first);
    }
}
