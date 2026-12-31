// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.Section;
import org.lumen.menu.quick.MenuItems;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickItem;
import org.lumen.projector.R;

import java.util.List;

/** All settings, the pencil and the sections of the card, each of which opens its popup. */
final class SectionTiles implements QuickSource {
    private final MenuController menu;

    SectionTiles(MenuController menu) { this.menu = menu; }

    @Override public List<QuickItem> items() {
        return MenuItems.sections(menu.spec, id -> {
            FeatureId f = FeatureId.of(id);
            return f != null ? menu.has(f) : menu.spec.hasSection(id);
        });
    }

    @Override public CharSequence title(String id) {
        if (QuickCatalog.EDIT.equals(id)) return menu.s(R.string.lumen_qe_edit);
        return menu.s(MenuItems.PICTURE_PAGE.equals(id) ? R.string.lumen_qpd_picture_more : Section.of(id).tile);
    }

    @Override public TileIcon icon(String id) { return QuickCatalog.EDIT.equals(id) ? TileIcon.of(R.drawable.lumen_ic_edit) : null; }

    @Override public Face now(String id, MenuState st) {
        return switch (id) {
            case MenuSpec.PICTURE -> Face.says(pictureName(st));
            case MenuSpec.GAME -> Face.says(menu.text.game(st, menu.changes.refusal(MenuSpec.GAME) != null));
            default -> Face.PLAIN;
        };
    }

    /** "ISF Night (HDR10)": the picture mode, with the format of the content where it has a name, as the full menu names it. */
    private CharSequence pictureName(MenuState st) {
        CharSequence mode = menu.text.tile(FeatureId.PICTURE_MODE, st);
        HdrFormat f = st == null ? null : st.format();
        return mode == null || f == null || !f.namedOnTile() ? mode : menu.app.getString(R.string.lumen_m_mode_with_format, mode, menu.text.format(f));
    }

    @Override public void press(String id) {
        switch (id) {
            case MenuSpec.GENERAL -> menu.window.openAll(null, null);
            case QuickCatalog.EDIT -> menu.window.openEditor();
            default -> menu.window.openPopup(id);
        }
    }

    @Override public Runnable panel(String id) {
        boolean own = !MenuSpec.allSettingsOnly(id) && menu.pages.popup(id) != null;
        return own ? () -> menu.window.openPopup(id) : null;
    }

    @Override public boolean leads(String id) { return MenuSpec.GENERAL.equals(id) || panel(id) != null; }
}
