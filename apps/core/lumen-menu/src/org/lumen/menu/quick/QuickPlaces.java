// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import java.util.ArrayList;
import java.util.List;

/** Where a menu has room for one more item, as indexes of its list. Whether the card still fits the screen then is asked of {@link QuickPacker}. */
final class QuickPlaces {
    private QuickPlaces() {}

    /**
     * Behind the last tile of each line with units left for a tile of look {@code as}, from the top. A tile put there leaves every other line
     * as it was. None for a slider and in a list.
     */
    static List<Integer> gaps(QuickLayout l, Presentation as) {
        List<Integer> out = new ArrayList<>();
        if (!tile(as)) return out;
        for (QuickPacker.Line line : QuickPacker.pack(l).lines) {
            if (line.takes(as)) out.add(l.indexOf(line.cells.get(line.cells.size() - 1).id) + 1);
        }
        return out;
    }

    /** Behind the last tile, so above the sliders; anything that is no tile goes to the end. */
    static int end(QuickLayout l, Presentation as) {
        List<Placement> items = l.items;
        if (!tile(as)) return items.size();
        for (int i = items.size() - 1; i >= 0; i--) if (tile(items.get(i).as)) return i + 1;
        for (int i = 0; i < items.size(); i++) if (items.get(i).as == Presentation.SLIDER || items.get(i).as == Presentation.FOOTER) return i;
        return items.size();
    }

    private static boolean tile(Presentation as) { return as == Presentation.WIDE || as == Presentation.SMALL; }

    /** {@code l} with {@code p} at {@code at}. */
    static QuickLayout with(QuickLayout l, int at, Placement p) {
        List<Placement> items = new ArrayList<>(l.items);
        items.add(at, p);
        return l.with(items);
    }
}
