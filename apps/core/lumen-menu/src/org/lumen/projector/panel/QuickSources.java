// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.MenuSpec;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything that can be a tile of the quick menu. A new source is a class and its line in the list here. */
final class QuickSources {
    private final MenuSpec spec;
    private final List<QuickSource> all;
    private Map<String, QuickSource> byId = Map.of();

    QuickSources(MenuController menu, QuickSource.Card card) {
        this(menu.spec, List.of(
                new SectionTiles(menu),
                new SettingTiles(menu),
                new InputTiles(menu, card),
                new AppTiles(menu, card),
                new AddOnTiles(menu)));
    }

    QuickSources(MenuSpec spec, List<QuickSource> all) {
        this.spec = spec;
        this.all = all;
    }

    /** What there is now. A source that fails costs its own tiles and no others. */
    QuickCatalog catalog() {
        Map<String, QuickSource> found = new HashMap<>();
        List<QuickItem> items = new ArrayList<>();
        for (QuickSource s : all) each(s, () -> {
            for (QuickItem i : s.items()) if (found.putIfAbsent(i.id, s) == null) items.add(i);
        });
        byId = found;
        return QuickCatalog.of(spec, items);
    }

    /** Whose item {@code id} is, null while nobody has it. */
    QuickSource of(String id) { return byId.get(id); }

    void look(Set<String> ids, boolean every) { for (QuickSource s : all) each(s, () -> s.look(ids, every)); }

    void watch(boolean on) { for (QuickSource s : all) each(s, () -> s.watch(on)); }

    private static void each(QuickSource s, Runnable r) { MenuController.safe(s.getClass().getSimpleName(), r); }
}
