// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;

/**
 * A declarative card for Lumen Core's overlay host (overlay.show, Core API level 9): a title, up to six text lines, an alpha8
 * plot with its theme ink, bars with up to four marks, a grid. Core refuses a card over its limits (CoreProtocol
 * CARD_*), so the builder keeps every part inside them: a long title or line is cut with an ellipsis (a translation may
 * be longer than the English), extra lines are dropped from the end, a plot larger than {@link CoreProtocol#CARD_IMG}
 * or bars longer than {@link CoreProtocol#CARD_BARS} are not sent, marks outside the bars are dropped. Plain Java.
 */
public final class Card {
    private String title;
    private final List<String> lines = new ArrayList<>();
    private Plot plot;
    private String ink = CoreProtocol.INK_ACCENT;
    private int[] bars;
    private int barsMax;
    private final List<Integer> marks = new ArrayList<>();
    private final List<String> markLabels = new ArrayList<>();
    private String grid = CoreProtocol.GRID_NONE;

    public Card title(String t) {
        title = t;
        return this;
    }

    /** One text line; null (a field this unit cannot read) adds nothing. */
    public Card line(String s) {
        if (s != null && !s.isEmpty()) lines.add(s);
        return this;
    }

    public Card plot(Plot p, String ink) {
        plot = p;
        this.ink = ink;
        return this;
    }

    public Card bars(int[] b, int max) {
        bars = b;
        barsMax = max;
        return this;
    }

    /** A vertical mark at bar {@code index} with its label; an index outside the bars is not drawn. */
    public Card mark(int index, String label) {
        marks.add(index);
        markLabels.add(label == null ? "" : label);
        return this;
    }

    public Card grid(String g) {
        grid = g;
        return this;
    }

    public List<String> lines() { return lines; }

    /** The arguments of overlay.show. */
    public Map<String, Object> args() {
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_SLOT, CoreProtocol.SLOT_PANEL);
        if (title != null) a.put(CoreProtocol.KEY_TITLE, Fmt.cut(title, CoreProtocol.CARD_TITLE_CHARS));
        int n = Math.min(lines.size(), CoreProtocol.CARD_LINES);
        String[] text = new String[n];
        for (int i = 0; i < n; i++) text[i] = Fmt.cut(lines.get(i), CoreProtocol.CARD_LINE_CHARS);
        a.put(CoreProtocol.KEY_TEXT, text);
        if (plot != null && plot.w <= CoreProtocol.CARD_IMG && plot.h <= CoreProtocol.CARD_IMG) {
            a.put(CoreProtocol.KEY_IMG, plot.px);
            a.put(CoreProtocol.KEY_IMG_W, plot.w);
            a.put(CoreProtocol.KEY_IMG_H, plot.h);
            a.put(CoreProtocol.KEY_IMG_INK, ink);
        }
        if (bars != null && bars.length > 0 && bars.length <= CoreProtocol.CARD_BARS) {
            a.put(CoreProtocol.KEY_BARS, bars);
            a.put(CoreProtocol.KEY_BARS_MAX, Math.max(1, barsMax));
            List<Integer> mi = new ArrayList<>();
            List<String> ml = new ArrayList<>();
            for (int i = 0; i < marks.size() && mi.size() < CoreProtocol.CARD_MARKS; i++) {
                int m = marks.get(i);
                if (m < 0 || m >= bars.length) continue;
                mi.add(m);
                ml.add(Fmt.cut(markLabels.get(i), CoreProtocol.CARD_LINE_CHARS));
            }
            if (!mi.isEmpty()) {
                int[] mm = new int[mi.size()];
                for (int i = 0; i < mm.length; i++) mm[i] = mi.get(i);
                a.put(CoreProtocol.KEY_MARKS, mm);
                a.put(CoreProtocol.KEY_MARK_LABELS, ml.toArray(new String[0]));
            }
        }
        a.put(CoreProtocol.KEY_GRID, grid);
        return a;
    }
}
