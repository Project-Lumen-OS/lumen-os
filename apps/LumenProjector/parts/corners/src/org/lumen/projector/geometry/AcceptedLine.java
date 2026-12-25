// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * Where the vendor's check needs no second question. While one corner goes along one line and the three others stay, every
 * place between two that the vendor took is good too: its rule about the shape is linear in one corner, and its shortest
 * side is a circle far larger than the way of a key. The vendor looks at the shape again when it gets the corners.
 */
final class AcceptedLine {
    /** The three corners that stay, null = nothing is known. */
    private Corners base;
    private int corner, fixed, lo, hi;
    private boolean alongX;
    private boolean ask;

    /** The vendor has to be asked about {@code c}. */
    boolean asks(Corners c) {
        if (ask || base == null) return true;
        for (int i = 0; i < 4; i++) if (i != corner && !same(i, c, base)) return true;
        int along = alongX ? c.x(corner) : c.y(corner), across = alongX ? c.y(corner) : c.x(corner);
        return across != fixed || along < lo || along > hi;
    }

    /** The vendor said no: the next place is asked for again. */
    void refused() { ask = true; }

    /** Other corners than the ones that a key led to. */
    void forget() {
        base = null;
        ask = false;
    }

    /** The vendor took {@code now}, which came from {@code before}, also a good place. */
    void took(Corners before, Corners now) {
        ask = false;
        int moved = -1;
        for (int c = 0; c < 4; c++) {
            if (same(c, before, now)) continue;
            if (moved >= 0) { base = null; return; }
            moved = c;
        }
        if (moved < 0) return;
        boolean x = before.y(moved) == now.y(moved);
        if (!x && before.x(moved) != now.x(moved)) { base = null; return; }        // both at once
        int across = x ? now.y(moved) : now.x(moved), from = x ? before.x(moved) : before.y(moved), to = x ? now.x(moved) : now.y(moved);
        boolean known = base != null && corner == moved && alongX == x && fixed == across;
        for (int c = 0; known && c < 4; c++) if (c != moved && !same(c, now, base)) known = false;
        if (!known) {
            base = now.copy();
            corner = moved;
            alongX = x;
            fixed = across;
            lo = hi = from;
        }
        lo = Math.min(lo, Math.min(from, to));
        hi = Math.max(hi, Math.max(from, to));
    }

    private static boolean same(int corner, Corners a, Corners b) { return a.x(corner) == b.x(corner) && a.y(corner) == b.y(corner); }
}
