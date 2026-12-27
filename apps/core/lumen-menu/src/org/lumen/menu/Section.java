// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import org.lumen.projector.R;

/** The pages of All settings and what the tiles of the card open: their names and their pictures. Which rows they have: {@link MenuSpec}. */
public enum Section {
    GENERAL(MenuSpec.GENERAL, R.string.lumen_m_panel_sec_general, R.string.lumen_m_panel_all_settings, R.drawable.lumen_qpd_ic_gear),
    KEYSTONE(MenuSpec.KEYSTONE, R.string.lumen_m_panel_tile_keystone, R.string.lumen_m_panel_tile_keystone, R.drawable.lumen_qpd_ic_kst),
    FOCUS(MenuSpec.FOCUS, R.string.lumen_m_panel_tile_focus, R.string.lumen_m_panel_tile_focus, R.drawable.lumen_qpd_ic_focus),
    PICTURE(MenuSpec.PICTURE, R.string.lumen_m_panel_sec_picture, R.string.lumen_m_panel_sec_picture, R.drawable.lumen_qpd_ic_pic),
    PROJECTION(MenuSpec.PROJECTION, R.string.lumen_m_panel_projection_mode, R.string.lumen_m_panel_tile_projection, R.drawable.lumen_qpd_ic_proj),
    SOUND(MenuSpec.SOUND, R.string.lumen_m_panel_sec_sound, R.string.lumen_m_panel_sec_sound, R.drawable.lumen_qpd_ic_snd),
    GAME(MenuSpec.GAME, R.string.lumen_m_panel_sec_game, R.string.lumen_m_panel_tile_game, R.drawable.lumen_qpd_ic_game),
    SOURCE(MenuSpec.SOURCE, R.string.lumen_m_sec_source, R.string.lumen_m_sec_source, R.drawable.lumen_qpd_ic_src),
    DEVELOPER(MenuSpec.DEVELOPER, R.string.lumen_m_hdr_developer, R.string.lumen_m_hdr_developer, R.drawable.lumen_qpd_ic_dev),
    // these have the name of the feature with their tile
    LAMP(FeatureId.LAMP),
    EYE(FeatureId.EYE),
    NETWORK(FeatureId.NETWORK),
    BLUETOOTH(FeatureId.BLUETOOTH);

    public final String id;
    /** Its name in a sentence and over a page of its own, a string resource. */
    public final int title;
    /** Its name on the tile. */
    public final int tile;
    public final int icon;

    Section(String id, int title, int tile, int icon) {
        this.id = id;
        this.title = title;
        this.tile = tile;
        this.icon = icon;
    }

    Section(FeatureId f) { this(f.id, f.title != 0 ? f.title : f.tile, f.tile, f.icon); }

    /** The section with this id, null for none. */
    public static Section of(String id) {
        for (Section s : values()) if (s.id.equals(id)) return s;
        return null;
    }

    /** The title of its full page: that of General is All settings. */
    public int page() { return this == GENERAL ? tile : title; }

    /** Its name in the list of All settings: Projection says it short there. */
    public int category() { return this == PROJECTION ? tile : title; }
}
