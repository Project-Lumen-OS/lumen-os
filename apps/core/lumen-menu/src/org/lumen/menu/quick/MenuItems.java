// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Trait;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What the menu of a model has for its quick menu, from one place: the sections and the settings of the card that MenuSpec draws, the volume
 * every model has, then every row of the full menu that has a quick look ({@link #fullMenu}). No list per model and no second list of
 * tiles: a model differs only by its profile and by the runtime checks. {@code usable} answers for a feature or section id whether it can
 * show now (the mirroring receiver installed, a feature usable now).
 */
public final class MenuItems {
    /**
     * The whole Picture page as a tile of its own: "Picture settings", the last row of the list of picture modes that the
     * Picture tile opens. The address of that page (MenuRequest.PAGE), no row of the full menu.
     */
    public static final String PICTURE_PAGE = MenuRequest.PAGE + MenuSpec.PICTURE;

    private MenuItems() {}

    /**
     * All settings and the pencil, then the sections with a tile on the card. The Picture tile opens the list of picture modes, so the whole
     * page is an item beside it; without a picture mode the tile opens that page itself.
     */
    public static List<QuickItem> sections(MenuSpec spec, Predicate<String> usable) {
        List<QuickItem> out = new ArrayList<>();
        for (String pin : List.of(MenuSpec.GENERAL, QuickCatalog.EDIT)) out.add(QuickItem.ofMenu(pin, ItemKind.PINNED, MenuSpec.GENERAL, null));
        for (List<MenuSpec.Tile> row : spec.rows) for (MenuSpec.Tile t : row) {
            if (t.feature != null || !usable.test(t.id)) continue;
            out.add(QuickItem.ofMenu(t.id, ItemKind.SECTION, t.id, null));
            boolean modes = MenuSpec.PICTURE.equals(t.id) && spec.profile.has(FeatureId.PICTURE_MODE) && usable.test(FeatureId.PICTURE_MODE.id);
            if (modes) out.add(QuickItem.ofMenu(PICTURE_PAGE, ItemKind.SECTION, MenuSpec.PICTURE, null));
        }
        return out;
    }

    /**
     * The settings: those of the card (a tile with its stand-in, the sliders), the volume, what stands nowhere else, then the rows of the full menu.
     * {@code rowUsable} answers for a row whether the full menu has it now.
     */
    public static List<QuickItem> settings(MenuSpec spec, Predicate<String> usable, Predicate<String> rowUsable) {
        Set<FeatureId> all = new LinkedHashSet<>();
        for (List<MenuSpec.Tile> row : spec.rows) for (MenuSpec.Tile t : row) {
            if (t.feature != null) all.add(t.feature);
            if (t.orElse != null) all.add(t.orElse);
        }
        for (MenuSpec.Tile t : spec.sliders) all.add(t.feature);
        all.addAll(FeatureId.with(Trait.EVERY_MODEL));
        for (FeatureId f : FeatureId.with(Trait.QUICK_ONLY)) if (spec.profile.has(f)) all.add(f);
        all.removeIf(f -> !usable.test(f.id));
        Map<FeatureId, String> full = fullMenu(spec);
        for (FeatureId f : full.keySet()) if (rowUsable.test(f.id)) all.add(f);
        List<QuickItem> out = new ArrayList<>();
        for (FeatureId f : all) out.add(QuickItem.ofMenu(f.id, kindOf(spec, f), full.getOrDefault(f, groupOf(spec, f)), full.get(f)));
        return out;
    }

    /**
     * Every row of the full menu of {@code spec} that has a quick look ({@link #quick}), with the All settings category
     * whose page lists it, in the pages' order: each row of each category page, the rows of a page after the page row
     * (a page row of a page again), the picture sliders one by one. The only source of full menu rows.
     */
    public static Map<FeatureId, String> fullMenu(MenuSpec spec) {
        LinkedHashMap<FeatureId, String> out = new LinkedHashMap<>();
        for (String sec : spec.allSettings) for (FeatureId f : spec.rowsOf(sec)) walk(spec, sec, f, out);
        return out;
    }

    private static void walk(MenuSpec spec, String sec, FeatureId f, Map<FeatureId, String> out) {
        if (f == FeatureId.PICTURE_PQ) {
            for (String item : spec.profile.items(f)) walk(spec, sec, FeatureId.pq(item), out);
            return;
        }
        if (quick(f)) out.putIfAbsent(f, sec);
        if (spec.pages.containsKey(f)) for (FeatureId r : spec.pageRowsOf(f)) walk(spec, sec, r, out);
    }

    /**
     * The one rule of which full menu row can be on the card: a switch or a choice as a tile, a number as a slider, a
     * page, screen or action as a tile that opens or runs it. A readout only shows a value, and the light level is the
     * card's own slider (its All settings row holds only the key hints).
     */
    private static boolean quick(FeatureId f) { return f.kind != FeatureKind.INFO && f != FeatureId.LAMP; }

    /** What the setting is in this menu, the key of the presentation table. */
    public static ItemKind kindOf(MenuSpec spec, FeatureId f) {
        FeatureKind kind = spec.profile.kind(f);
        if (kind == FeatureKind.SLIDER || MenuSpec.isSliderTile(f.id) && spec.sliderRange(f) != null) return ItemKind.SLIDER;
        if (kind == FeatureKind.CHOICE) return ItemKind.CHOICE;
        return kind == FeatureKind.TOGGLE ? ItemKind.TOGGLE : ItemKind.ACTION;
    }

    /**
     * The group of a setting that is no full menu row: the volume under Sound, the light level under Picture, a tile
     * whose page is a category under that category, else its section's group, everything else under General.
     */
    private static String groupOf(MenuSpec spec, FeatureId f) {
        if (f == FeatureId.SOUND_VOLUME) return MenuSpec.SOUND;
        if (f == FeatureId.LAMP) return MenuSpec.PICTURE;
        if (spec.allSettings.contains(f.id)) return f.id;
        String s = MenuSpec.sectionOf(f.row());
        return s != null && (QuickCatalog.GROUPS.contains(s) || spec.allSettings.contains(s)) ? s : MenuSpec.GENERAL;
    }
}
