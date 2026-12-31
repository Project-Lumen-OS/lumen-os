// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.MenuState;
import org.lumen.menu.quick.QuickItem;
import org.lumen.projector.R;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The rows of Store modules that may stand on the quick menu ({@link AddOnRows}): their words are the module's own, and Core does what they do. */
final class AddOnTiles implements QuickSource {
    private final MenuController menu;
    private final Map<String, TileIcon> icons = new HashMap<>();

    AddOnTiles(MenuController menu) { this.menu = menu; }

    @Override public List<QuickItem> items() {
        icons.clear();                                         // a module that was replaced may bring another icon
        return AddOnRows.quickItems();
    }

    @Override public CharSequence title(String id) { return AddOnRows.title(id); }

    @Override public TileIcon icon(String id) {
        if (!icons.containsKey(id)) icons.put(id, AddOnRows.icon(id) == null ? null : TileIcon.of(() -> AddOnRows.icon(id)));
        return icons.get(id);
    }

    @Override public Face now(String id, MenuState st) {
        AddOnRows.Value v = AddOnRows.value(menu.app, id);
        if (v == null) return new Face(null, null, false, false, null, null);
        return new Face(v.on == null ? v.words : menu.s(v.on ? R.string.lumen_on : R.string.lumen_off), null, Boolean.TRUE.equals(v.on), true, null, null);
    }

    /** Core flips it, steps it or opens its screen; a slider has the strip where its page is in the menu. */
    @Override public void press(String id) {
        Row row = menu.pages.guests.row(id);
        if (row instanceof SliderRow && AddOnRows.value(menu.app, id) != null) menu.window.adjust(row);
        else if (!AddOnRows.press(menu.app, id)) menu.host.toast(R.string.lumen_qe_unavailable);
    }
}
