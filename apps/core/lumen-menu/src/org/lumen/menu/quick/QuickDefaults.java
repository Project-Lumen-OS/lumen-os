// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import org.lumen.menu.MenuSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * The quick menu a user who never edits sees (2026-12-07, every model): the theme button and the pencil on top,
 * then MenuSpec's two rows (Picture mode, Brightness, Screen and focus; Source, Sound, All settings), each tile where
 * this projector has it now. Nothing is stored for it; layout D's other tiles and sliders stay in the catalogue.
 */
public final class QuickDefaults {
    private QuickDefaults() {}

    public static QuickLayout of(MenuSpec spec, Predicate<String> usable) {
        List<Placement> out = new ArrayList<>();
        for (MenuSpec.Tile t : spec.quickRound) if (usable.test(t.id)) out.add(new Placement(t.id, Presentation.ROUND));
        out.add(new Placement(QuickCatalog.EDIT, Presentation.ROUND));
        boolean general = false;
        for (List<MenuSpec.Tile> row : spec.quickRows) {
            for (MenuSpec.Tile t : row) {
                if (!MenuSpec.GENERAL.equals(t.id) && !usable.test(t.id)) continue;
                general |= MenuSpec.GENERAL.equals(t.id);
                out.add(new Placement(t.id, MenuSpec.WIDE.equals(t.size) ? Presentation.WIDE : Presentation.SMALL));
            }
        }
        if (!general) out.add(new Placement(MenuSpec.GENERAL, Presentation.ROUND));   // All settings is always there
        return new QuickLayout(QuickLayout.VERSION, Density.TILES, out, Collections.emptyList());
    }
}
