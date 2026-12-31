// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.List;

import org.lumen.testkit.Recorded;

/**
 * The menu of a profile as text: every tile, every row with its options and its hint picture, the popups that leave out rows with a tile of
 * their own, Boost, the keys and the game menu.
 */
public final class MenuSnapshot {
    /** The menus as text. */
    public static final Recorded RECORDED = new Recorded("apps/core/lumen-menu/test/snapshots");

    private MenuSnapshot() {}

    static String render(MenuProfile p) {
        StringBuilder b = new StringBuilder();
        b.append("device ").append(p.device()).append(" model ").append(p.model()).append('\n');
        if (!p.ok()) {
            b.append("INVALID PROFILE: no menu\n");
            for (String s : p.problems()) b.append("  problem: ").append(s).append('\n');
            return b.toString();
        }
        MenuSpec m = MenuSpec.of(p);
        b.append("card\n");
        StringBuilder r0 = new StringBuilder();
        for (MenuSpec.Tile t : m.round) r0.append(r0.length() == 0 ? "" : " | ").append(t);
        b.append("  top: ").append(r0).append('\n');
        int n = 1;
        for (List<MenuSpec.Tile> row : m.rows) {
            StringBuilder r = new StringBuilder();
            for (MenuSpec.Tile t : row) r.append(r.length() == 0 ? "" : " | ").append(t);
            b.append("  row ").append(n++).append(": ").append(r).append('\n');
        }
        if (p.has(FeatureId.LAMP)) {
            b.append("  slider: lamp ").append(p.number(FeatureId.LAMP, "min", 0)).append("..")
                    .append(p.number(FeatureId.LAMP, "max", 0));
            if (m.boostLevel() > 0) b.append(", Boost at ").append(m.boostLevel()).append(" (hint: ").append(p.boostSummary()).append(')');
            b.append('\n');
        }
        for (MenuSpec.Tile t : m.sliders) {                 // the slider tiles after the light level (the iris)
            if (t.feature == FeatureId.LAMP) continue;
            b.append("  slider: ").append(t.id).append(' ').append(p.options(t.feature)).append('\n');
        }
        for (String sec : m.sections.keySet()) {
            b.append("section ").append(sec);
            String src = p.orderSource(sec);
            if (src != null) b.append("  (stock order: ").append(src).append(')');
            b.append('\n');
            groups(b, p, m.sections.get(sec));
        }
        for (FeatureId pg : m.pages.keySet()) {
            b.append("page ").append(pg).append('\n');
            groups(b, p, m.pages.get(pg));
        }
        for (String sec : m.popups.keySet()) {
            if (m.popupRowsOf(sec).equals(m.rowsOf(sec)) || MenuSpec.allSettingsOnly(sec)) continue;   // no popup there
            b.append("popup ").append(sec).append(" (rows with a tile of their own left out)\n");
            for (MenuSpec.Group g : m.popups.get(sec)) {
                if (g.header != null) b.append("  -- ").append(g.header).append('\n');
                for (FeatureId f : g.rows) b.append("  ").append(f).append('\n');
            }
        }
        b.append("all settings: ").append(String.join(" ", m.allSettings)).append('\n');
        b.append("keys: gear short ").append(p.gearShort()).append(", gear long ").append(p.gearLong())
                .append(p.eyeGearShort() == null ? "" : ", eye_gear_short " + p.eyeGearShort())
                .append('\n');
        if (p.game().on) {
            b.append("game menu: ").append(String.join(" ", p.game().items))
                    .append(p.game().gated.isEmpty() ? "" : " (shown once the device answers: " + String.join(" ", p.game().gated) + ")")
                    .append('\n');
            if (p.game().soundsNamed) b.append("  game sound: ").append(String.join(" ", p.game().sounds)).append('\n');
            b.append("  themes: ").append(String.join(" ", p.game().themes)).append(", CEC detection ")
                    .append(p.game().cecDetect ? "on" : "off").append('\n');
        } else {
            b.append("game menu: none\n");
        }
        if (!p.pending().isEmpty()) b.append("pending (not shown): ").append(String.join(" ", p.pending())).append('\n');
        return b.toString();
    }

    /** The rows of a section or page: header lines, then per row its kind, id, options, support, items, range, hint. */
    private static void groups(StringBuilder b, MenuProfile p, List<MenuSpec.Group> groups) {
        for (MenuSpec.Group g : groups) {
            if (g.header != null) b.append("  -- ").append(g.header).append('\n');
            for (FeatureId f : g.rows) {
                if (MenuSpec.onOutputPage(f, p)) continue;
                if (FeatureId.SOUND_OUTPUT == f) {
                    b.append("  output page ").append(f).append(' ').append(p.options(f))
                            .append(p.jackSensed() ? "" : " jack manual").append('\n');
                    if (MenuSpec.onOutputPage(FeatureId.SOUND_FORMAT, p) && p.has(FeatureId.SOUND_FORMAT)) {
                        b.append("    at its bottom ").append(FeatureId.SOUND_FORMAT).append(' ')
                                .append(p.options(FeatureId.SOUND_FORMAT)).append('\n');
                    }
                    continue;
                }
                b.append("  ").append(p.kind(f).name().toLowerCase()).append(' ').append(f);
                List<String> o = p.options(f);
                if (!o.isEmpty()) b.append(" ").append(o);
                if (p.ordered(f)) b.append(" ordered");
                if (p.stockOption(f) != null) b.append(" factory ").append(p.stockOption(f));
                if (p.hasSupport(f)) b.append("  support").append(support(p, f));
                List<String> it = p.items(f);
                if (!it.isEmpty()) b.append(" items ").append(it);
                if (f.kind == FeatureKind.SLIDER) {
                    b.append(" ").append(p.number(f, "min", 0)).append("..").append(p.number(f, "max", 0));
                }
                if (FeatureId.PICTURE_KEEP_CONTRAST == f && p.dbleInEveryFormat()) b.append("  DBLE in every format");
                String h = p.hint(f);
                if (h != null) b.append("  hint picture ").append(h);
                b.append('\n');
            }
        }
    }

    /** " hdr_vivid for hdr_vivid, color_accuracy for sdr hdr hdr10": the options offered only for some content. */
    private static String support(MenuProfile p, FeatureId f) {
        StringBuilder b = new StringBuilder();
        for (String o : p.options(f)) {
            List<ContentKind> on = p.support(f, o);
            if (on.isEmpty()) continue;
            b.append(b.length() == 0 ? " " : ", ").append(o).append(" for");
            for (ContentKind s : on) b.append(' ').append(s.token);
        }
        return b.toString();
    }
}
