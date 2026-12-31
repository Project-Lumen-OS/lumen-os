// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The card of a quick menu, packed: the round items in the top row beside the clock, then the
 * lines in item order, then the footer buttons. Tiles: a row holds four units (wide 2, small 1), any mix: a wide tile
 * and two small ones, two wide tiles side by side (half the card each), four small ones (124
 * px squares in a row of four, else 120). Sliders take a line each, a run of sliders has 6 px
 * above and 18 px below (the slider in its 120 px row). List: one item per row. The card never scrolls: a
 * menu taller than {@link #MAX_H} does not fit, the editor refuses the change that would make it so. Sizes are design
 * px of a 1920 x 1080 screen.
 */
public final class QuickPacker {
    public static final int MAX_H = 1000, PAD = 24, HEADER = 124, GAP = 16, TILE = 120, TILE4 = 124, SLIDER = 96,
            SLIDER_TOP = 6, SLIDER_BOTTOM = 18, LIST_GAP = 8, LIST_ROW = 76, LIST_SLIDER = 92, FOOT = 68, UNITS = 4;
    /** The card's inner width (four 124 px squares and their gaps), a wide tile beside two small ones, and beside a
     *  second wide tile (half the line each). */
    public static final int INNER = UNITS * TILE4 + (UNITS - 1) * GAP, WIDE = INNER - 2 * (TILE + GAP),
            WIDE_PAIR = (INNER - GAP) / 2;
    /** Circles beside the clock at most: the pencil and All settings. More of them crowded the clock and the date. */
    public static final int MAX_ROUND = 2;

    private QuickPacker() {}

    /** One line of the card: its kind, its items, top and height in design px from the card's top edge. */
    public static final class Line {
        public final LineKind kind;
        public final List<Placement> cells;
        public int top, height;

        Line(LineKind kind) {
            this.kind = kind;
            this.cells = new ArrayList<>();
        }

        /** A row of four small tiles: 124 px squares. */
        public boolean four() { return kind == LineKind.TILES && cells.size() == 4; }

        /** Two wide tiles: half the card each. */
        public boolean pair() { return kind == LineKind.TILES && cells.size() == 2 && units() == UNITS; }

        /** Width of cell {@code i} in design px: a wide tile 272 (264 beside another wide one), a small one 120 (124 in
         *  a row of four); a slider or list row spans the card. */
        public int width(int i) {
            if (kind != LineKind.TILES) return INNER;
            if (cells.get(i).as == Presentation.WIDE) return pair() ? WIDE_PAIR : WIDE;
            return four() ? TILE4 : TILE;
        }

        /** Left edge of cell {@code i} in design px from the card's inner left edge. */
        public int left(int i) {
            int x = 0;
            for (int k = 0; k < i; k++) x += width(k) + GAP;
            return x;
        }

        /** {left, right} of every cell, design px from the card's inner left edge ({@link #under}). */
        public List<int[]> spans() {
            List<int[]> out = new ArrayList<>();
            for (int k = 0; k < cells.size(); k++) out.add(new int[]{left(k), left(k) + width(k)});
            return out;
        }

        int units() {
            int u = 0;
            for (Placement p : cells) u += p.as == Presentation.WIDE ? 2 : 1;
            return u;
        }

        /** True when a tile of look {@code as} still fits this line: four units, a wide tile two of them. */
        public boolean takes(Presentation as) {
            return kind == LineKind.TILES && units() + (as == Presentation.WIDE ? 2 : 1) <= UNITS;
        }

        @Override public String toString() { return kind.name().toLowerCase() + " " + cells; }
    }

    /** The packed card. */
    public static final class Card {
        public final Density density;
        public final List<Placement> round, footer;
        public final List<Line> lines;
        /** Top of the footer row, design px (0 without footer). */
        public final int footerTop;
        public final int height;

        Card(Density density, List<Placement> round, List<Line> lines, List<Placement> footer, int footerTop, int height) {
            this.density = density;
            this.round = Collections.unmodifiableList(round);
            this.lines = Collections.unmodifiableList(lines);
            this.footer = Collections.unmodifiableList(footer);
            this.footerTop = footerTop;
            this.height = height;
        }

        /** True when the card fits the screen: never taller than {@link #MAX_H}, at most {@link #MAX_ROUND} circles. */
        public boolean fits() { return height <= MAX_H && round.size() <= MAX_ROUND; }

        /** The ids as the focus map rows: the circles, each line, the footer (empty rows left out). */
        public List<List<String>> keyRows() {
            List<List<String>> out = new ArrayList<>();
            out.add(ids(round));
            for (Line l : lines) out.add(ids(l.cells));
            if (!footer.isEmpty()) out.add(ids(footer));
            return out;
        }

        /** The line holding {@code id}, or -1. */
        public int lineOf(String id) {
            for (int i = 0; i < lines.size(); i++) for (Placement p : lines.get(i).cells) if (p.id.equals(id)) return i;
            return -1;
        }

        private static List<String> ids(List<Placement> ps) {
            List<String> out = new ArrayList<>();
            for (Placement p : ps) out.add(p.id);
            return out;
        }

        @Override public String toString() {
            StringBuilder b = new StringBuilder("top " + round + "\n");
            for (Line l : lines) b.append(l.top).append('+').append(l.height).append(' ').append(l).append('\n');
            if (!footer.isEmpty()) b.append(footerTop).append('+').append(FOOT).append(" footer ").append(footer).append('\n');
            return b.append("height ").append(height).toString();
        }
    }

    /**
     * The cell of a line that lies under (or over) the span [{@code left}, {@code right}] of a cell of the next line:
     * the one it overlaps most, the first of two equal ones; with no overlap the one whose middle is nearest. Index in
     * {@code spans} ({left, right} design px), -1 for no cell. UP / DOWN in the card and in the editor.
     */
    public static int under(int left, int right, List<int[]> spans) {
        int best = -1, most = 0, near = Integer.MAX_VALUE, nearest = -1, mid = left + right;
        for (int i = 0; i < spans.size(); i++) {
            int[] s = spans.get(i);
            int over = Math.min(right, s[1]) - Math.max(left, s[0]);
            if (over > most) { most = over; best = i; }
            int dist = Math.abs(s[0] + s[1] - mid);
            if (dist < near) { near = dist; nearest = i; }
        }
        return best >= 0 ? best : nearest;
    }

    public static Card pack(QuickLayout l) {
        boolean list = l.density == Density.LIST;
        List<Placement> round = new ArrayList<>(), footer = new ArrayList<>();
        List<Line> lines = new ArrayList<>();
        for (Placement p : l.items) {
            switch (p.as) {
                case ROUND -> round.add(p);
                case FOOTER -> footer.add(p);
                default -> {
                    LineKind kind = kind(p.as, list);
                    Line last = lines.isEmpty() ? null : lines.get(lines.size() - 1);
                    if (last == null || kind != LineKind.TILES || !last.takes(p.as)) lines.add(last = new Line(kind));
                    last.cells.add(p);
                }
            }
        }
        int gap = list ? LIST_GAP : GAP, y = PAD + HEADER;
        LineKind above = null;                                  // sliders have some room over the first and under the last of them
        for (Line line : lines) {
            if (above != null) y += gap;
            if (above == LineKind.SLIDER && line.kind != above) y += SLIDER_BOTTOM;
            if (line.kind == LineKind.SLIDER && line.kind != above) y += SLIDER_TOP;
            line.top = y;
            line.height = height(line);
            y += line.height;
            above = line.kind;
        }
        if (above == LineKind.SLIDER) y += SLIDER_BOTTOM;
        int footerTop = 0;
        if (!footer.isEmpty()) {
            footerTop = lines.isEmpty() ? y : y + gap;
            y = footerTop + FOOT;
        }
        return new Card(l.density, round, lines, footer, footerTop, y + PAD);
    }

    private static LineKind kind(Presentation as, boolean list) {
        if (as == Presentation.SLIDER) return list ? LineKind.LIST_SLIDER : LineKind.SLIDER;
        return list ? LineKind.LIST : LineKind.TILES;
    }

    private static int height(Line line) {
        return switch (line.kind) {
            case TILES -> line.four() ? TILE4 : TILE;
            case SLIDER -> SLIDER;
            case LIST -> LIST_ROW;
            case LIST_SLIDER -> LIST_SLIDER;
        };
    }
}
