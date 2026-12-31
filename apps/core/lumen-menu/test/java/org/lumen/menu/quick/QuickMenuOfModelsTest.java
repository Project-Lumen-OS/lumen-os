// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuSnapshot;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Model;
import org.lumen.menu.Trait;

/**
 * The quick menu of every model: the default is the card that the menu draws, every setting of the full menu can be put on it, a row of a
 * Store module too, and the catalogue of the editor as text beside the one that was recorded (snapshots/quick).
 */
final class QuickMenuOfModelsTest {
    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void theDefaultIsTheCardOfTheMenu(Model model) {
        asOnTheCard(model.code, model.spec, QuickEditorTest.ALL);
        asOnTheCard(model + " without mirroring", model.spec, id -> !FeatureId.MIRRORING.id.equals(id));
    }

    /** The default menu packed is today's card: the same rows, the pencil before the gear, the same height. */
    private static void asOnTheCard(String dev, MenuSpec spec, Predicate<String> usable) {
        QuickLayout d = QuickDefaults.of(spec, usable);
        QuickPacker.Card c = QuickPacker.pack(d);
        List<List<String>> want = new ArrayList<>();
        want.add(List.of("edit", "general"));
        List<String> wides = new ArrayList<>(), smalls = new ArrayList<>();
        for (List<MenuSpec.Tile> row : spec.cardRows(usable)) for (MenuSpec.Tile t : row) (MenuSpec.WIDE.equals(t.size) ? wides : smalls).add(t.id);
        int s = 0;
        for (String w : wides) {                         // MenuLayout.rows: per wide tile the next two small ones
            List<String> r = new ArrayList<>(Collections.singletonList(w));
            for (int k = 0; k < 2 && s < smalls.size(); k++) r.add(smalls.get(s++));
            want.add(r);
        }
        for (; s < smalls.size(); s += 4) want.add(new ArrayList<>(smalls.subList(s, Math.min(s + 4, smalls.size()))));   // no wide tile left: four small ones in its place
        int rows = want.size() - 1;
        int sliders = 0;
        for (MenuSpec.Tile t : spec.sliders) if (usable.test(t.id)) { want.add(Collections.singletonList(t.id)); sliders++; }
        assertWithMessage(dev + ": the default menu packs to today's card " + c.keyRows() + " vs " + want).that(c.keyRows()).isEqualTo(want);
        assertWithMessage(dev + ": the default card fits").that(c.fits()).isTrue();
        // the rows of that card had a wide tile each; four small ones make a row of 124 px (QuickEditorTest)
        if (!wides.isEmpty()) {
            int h = 24 + 124 + rows * 120 + (rows - 1) * 16 + (sliders > 0 ? 16 + 120 + (sliders - 1) * 112 : 0) + 24;
            assertWithMessage(dev + ": the default card is today's height " + h + " (" + c.height + ")").that(c.height == h).isTrue();
            int y = 24 + 124;
            for (QuickPacker.Line l : c.lines) {
                if (l.kind == LineKind.TILES) {
                    assertWithMessage(dev + ": tile row at today's place " + l.top).that(l.top == y && l.height == 120).isTrue();
                    y += 136;
                }
            }
            if (sliders > 0) assertWithMessage(dev + ": the first slider at today's place").that(c.lines.get(rows).top == y + 6).isTrue();
        }
        assertWithMessage(dev + ": nothing stored, the default shows").that(QuickLayoutJson.reconcile(null, Catalogs.of(spec, usable), d) == d).isTrue();
    }

    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void theQuickMenuAsRecorded(Model model) {
        String dev = model.code;
        MenuSpec spec = model.spec;
        QuickCatalog cat = Catalogs.of(spec, QuickEditorTest.ALL);
        StringBuilder b = new StringBuilder("quick menu of " + dev + " (every runtime check passing)\ncatalogue\n");
        for (String g : cat.groups()) {
            b.append("  ").append(g).append('\n');
            for (QuickItem i : cat.group(g)) b.append("    ").append(i.id).append(' ').append(i.kind.name().toLowerCase()).append(' ').append(lookTokens(i)).append('\n');
        }
        QuickLayout d = QuickDefaults.of(spec, QuickEditorTest.ALL);
        b.append("default ").append(d).append('\n').append(QuickPacker.pack(d)).append('\n');
        MenuSnapshot.RECORDED.same("quick/" + dev + ".txt", b.toString());
    }

    private static String lookTokens(QuickItem i) {
        StringBuilder b = new StringBuilder();
        for (Presentation p : i.allowed()) b.append(b.length() == 0 ? "" : "/").append(p.token);
        return b.toString();
    }

    /** Every look of every item: the packer puts it in its zone, in tiles and in the list. */
    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void everyLookOfEveryItemHasItsPlace(Model model) {
        String dev = model.code;
        MenuSpec spec = model.spec;
        QuickCatalog cat = Catalogs.of(spec, QuickEditorTest.ALL);
        QuickLayout base = new QuickLayout(1, Density.TILES, Arrays.asList(new Placement("general", Presentation.ROUND),
                new Placement("edit", Presentation.ROUND)), Collections.emptyList());
        for (QuickItem it : cat.items()) {
            for (Presentation p : Presentation.values()) {
                QuickEditor e = new QuickEditor(cat, base, base);
                boolean in = it.pinned() || e.add(it.id) == EditResult.DONE;
                assertWithMessage(dev + " " + it.id + ": can be added").that(in).isTrue();
                EditResult r = e.setLook(it.id, p);
                if (!it.allows(p)) { assertWithMessage(dev + " " + it.id + " as " + p + ": refused").that(r).isEqualTo(EditResult.UNKNOWN); continue; }
                assertWithMessage(dev + " " + it.id + " as " + p + ": taken").that(r == EditResult.DONE || r == EditResult.SAME).isTrue();
                for (Density d : Density.values()) {
                    QuickPacker.Card c = QuickPacker.pack(e.layout().with(d));
                    String zone = zone(c, it.id);
                    String want = p == Presentation.ROUND ? "round" : p == Presentation.FOOTER ? "footer"
                            : d == Density.LIST ? (p == Presentation.SLIDER ? "list_slider" : "list")
                            : p == Presentation.SLIDER ? "slider" : "tiles";
                    assertWithMessage(dev + " " + it.id + " as " + p + " in " + d + ": drawn in " + want + " (" + zone + ")").that(want).isEqualTo(zone);
                }
            }
        }
    }

    /** The list begins with what the card of nobody's making lacks and people ask for: network where 3D has its place, and the theme. */
    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void theListBeginsWithWhatPeopleAddMost(Model model) {
        QuickCatalog cat = Catalogs.with(model.spec, List.of(Catalogs.input(1), Catalogs.input(2), Catalogs.app("a.film")));
        QuickLayout d = QuickDefaults.of(model.spec, QuickEditorTest.ALL);
        List<String> often = new QuickEditor(cat, d, d).often(null).stream().map(i -> i.id).toList();
        assertWithMessage(model + ": a short group " + often).that(often.size()).isAtMost(QuickOften.MOST);
        for (String id : often) assertWithMessage(model + ": " + id + " is on the card").that(d.has(id)).isFalse();
        assertWithMessage(model + ": network where the card has not").that(often.contains("network")).isEqualTo(!d.has("network"));
        assertWithMessage(model + ": " + often).that(often).containsAtLeast("theme", "input:1", "input:2", "settings.sleep_timer").inOrder();
        assertWithMessage(model + ": the apps have the group behind this one").that(often.stream().anyMatch(id -> id.startsWith(QuickCatalog.APP))).isFalse();
        assertWithMessage(model + ": the groups").that(cat.groups().get(0)).isEqualTo(QuickCatalog.APPS);
    }

    private static String zone(QuickPacker.Card c, String id) {
        for (Placement p : c.round) if (p.id.equals(id)) return "round";
        for (Placement p : c.footer) if (p.id.equals(id)) return "footer";
        int l = c.lineOf(id);
        return l < 0 ? "none" : c.lines.get(l).kind.name().toLowerCase();
    }

    @Test void aChoiceIsNeverASlider() {
        // the presentation table: a choice is never a slider, a pinned item only a circle or a footer button
        for (ItemKind k : ItemKind.values()) {
            assertWithMessage("table: only All settings and the pencil are circles " + k).that(Presentations.of(k).contains(Presentation.ROUND)).isEqualTo(k == ItemKind.PINNED);
        }
        assertWithMessage("table: sliders slide, sections never")
                .that(Presentations.of(ItemKind.SLIDER).get(0) == Presentation.SLIDER && !Presentations.of(ItemKind.SECTION).contains(Presentation.SLIDER)
                        && Presentations.of(ItemKind.PINNED).equals(Arrays.asList(Presentation.ROUND, Presentation.FOOTER))
                        && !Presentations.of(ItemKind.CHOICE).contains(Presentation.FOOTER)).isTrue();
    }

    /**
     * 2026-11-24: every setting of the model's full menu can be put into the quick menu, the catalogue from one
     * place. Its full menu rows equal the quick capable rows of the full menu as test/snapshots/&lt;device&gt;.txt
     * records it (MenuSpecTest holds that file to MenuSpec): each row of each All settings category, the rows of a page
     * after the page row, the picture sliders one by one, no readout and no light level; nothing else beyond the card's
     * own items and the volume. The editor lists every item.
     */
    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void everySettingOfTheMenuCanBeATile(Model model) {
        String dev = model.code;
        MenuSpec spec = model.spec;
        QuickCatalog cat = Catalogs.of(spec, QuickEditorTest.ALL);
        List<String> want = fullMenuOf(MenuSnapshot.RECORDED.text(dev + ".txt"));
        List<String> missing = new ArrayList<>(), extra = new ArrayList<>(), card = new ArrayList<>(), unlisted = new ArrayList<>();
        for (String id : want) if (!cat.has(id) || cat.get(id).section == null) missing.add(id);
        QuickLayout d = QuickDefaults.of(spec, QuickEditorTest.ALL);
        for (List<MenuSpec.Tile> row : spec.rows) for (MenuSpec.Tile t : row) { card.add(t.id); card.add(String.valueOf(t.orElse)); }
        for (MenuSpec.Tile t : spec.sliders) card.add(t.id);
        for (QuickItem i : cat.items()) {
            boolean own = card.contains(i.id) || d.has(i.id) || MenuItems.PICTURE_PAGE.equals(i.id) || FeatureId.of(i.id).is(Trait.EVERY_MODEL)
                    || FeatureId.of(i.id).is(Trait.QUICK_ONLY) && spec.profile.has(FeatureId.of(i.id));
            if (!want.contains(i.id) && !own || i.section != null && !want.contains(i.id)) extra.add(i.id);
            if (!cat.group(i.group).contains(i) || !cat.groups().contains(i.group)) unlisted.add(i.id);
        }
        assertWithMessage(dev + ": the catalogue has every quick capable row of the full menu " + missing).that(missing.isEmpty() && !want.isEmpty()).isTrue();
        assertWithMessage(dev + ": nothing in the catalogue beyond the full menu, the card, the volume and picture off " + extra).that(extra.isEmpty()).isTrue();
        assertWithMessage(dev + ": the editor lists every item of the catalogue " + unlisted).that(unlisted.isEmpty()).isTrue();
        assertWithMessage(dev + ": the full menu rows of the catalogue are MenuItems.fullMenu").that(MenuItems.fullMenu(spec).size()).isEqualTo(want.size());
        boolean info = false, absent = false;
        for (QuickItem i : cat.items()) {
            FeatureId f = FeatureId.of(i.id);
            if (f != null && f.kind == FeatureKind.INFO) info = true;
            if (f != null && i.section != null && !spec.profile.has(f.parent != null ? f.parent : f)) absent = true;
        }
        assertWithMessage(dev + ": a readout is no tile").that(info).isFalse();
        assertWithMessage(dev + ": only rows the profile has").that(absent).isFalse();
        QuickLayout top = QuickEditorTest.topOnly(d);
        for (QuickItem i : cat.items()) {
            if (i.section == null || d.has(i.id)) continue;
            QuickEditor e = new QuickEditor(cat, d, top);
            if (e.add(i.id) != EditResult.DONE || !e.layout().has(i.id) || e.layout().get(i.id).as != i.preferred()) {
                assertWithMessage(dev + ": " + i.id + " can be added in its preferred look").fail();
            }
            boolean tile = i.kind == ItemKind.TOGGLE || i.kind == ItemKind.CHOICE, slider = i.kind == ItemKind.SLIDER;
            if (tile && !(i.preferred() == Presentation.SMALL || i.preferred() == Presentation.WIDE)
                    || slider && i.preferred() != Presentation.SLIDER) assertWithMessage(dev + ": " + i.id + " a tile, a range a slider row").fail();
        }
    }

    /**
     * The quick capable rows of a recorded full menu (test/snapshots/&lt;device&gt;.txt): from each category of its
     * "all settings:" line, each row of that section, a page row's own page after it, "slider picture.pq items [..]"
     * as one slider per item, a row at the bottom of an output page; no info row and no light level.
     */
    private static List<String> fullMenuOf(String recorded) {
        Map<String, List<String[]>> blocks = new LinkedHashMap<>();
        List<String> cats = new ArrayList<>();
        List<String[]> cur = null;
        for (String line : recorded.split("\n")) {
            if (line.startsWith("all settings: ")) cats.addAll(Arrays.asList(line.substring(14).trim().split(" ")));
            if (!line.startsWith(" ")) {
                String[] w = line.split(" +");
                cur = (w[0].equals("section") || w[0].equals("page")) && w.length > 1 ? new ArrayList<>() : null;
                if (cur != null) blocks.put(w[0] + " " + w[1], cur);
                continue;
            }
            if (cur == null || line.trim().startsWith("--")) continue;
            String t = line.trim().replaceFirst("^output page ", "page ").replaceFirst("^at its bottom ", "choice ");
            String[] w = t.split(" +");
            if (w.length > 1) cur.add(w.length > 3 && "items".equals(w[2]) ? new String[]{w[0], w[1], t} : new String[]{w[0], w[1]});
        }
        List<String> out = new ArrayList<>();
        for (String c : cats) fullRows(blocks, blocks.get("section " + c), out);
        return out;
    }

    private static void fullRows(Map<String, List<String[]>> blocks, List<String[]> rows, List<String> out) {
        if (rows == null) return;
        for (String[] r : rows) {
            if ("info".equals(r[0]) || "lamp".equals(r[1])) continue;
            if (r.length > 2) {
                String items = r[2].substring(r[2].indexOf('[') + 1, r[2].indexOf(']'));
                for (String it : items.split(", ")) if (!out.contains(r[1] + "." + it)) out.add(r[1] + "." + it);
                continue;
            }
            if (!out.contains(r[1])) out.add(r[1]);
            if ("page".equals(r[0])) fullRows(blocks, blocks.get("page " + r[1]), out);
        }
    }

    /**
     * "Picture settings", the whole Picture page: on every model whose Picture tile opens the list of picture modes, right
     * after that tile in the editor, never on the default card. It can be added, and it survives the stored value.
     */
    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void theWholePicturePageStandsBehindThePictureTile(Model model) {
        String dev = model.code;
        MenuSpec spec = model.spec;
        QuickCatalog cat = Catalogs.of(spec, QuickEditorTest.ALL);
        boolean modes = spec.hasSection("picture") && spec.profile.has(FeatureId.PICTURE_MODE);
        assertWithMessage(dev + ": the Picture page is offered where the Picture tile opens the picture modes").that(cat.has("page:picture") == modes).isTrue();
        assertWithMessage(dev + ": no Picture page without a usable picture mode")
                .that(Catalogs.of(spec, id -> !"picture.mode".equals(id)).has("page:picture")).isFalse();
        assertWithMessage(dev + ": no Picture page without the Picture tile").that(Catalogs.of(spec, id -> !"picture".equals(id)).has("page:picture")).isFalse();
        if (!modes) return;
        List<QuickItem> group = cat.group("picture");
        assertWithMessage(dev + ": the Picture page stands after the Picture tile " + group)
                .that(group.indexOf(cat.get("page:picture")) == group.indexOf(cat.get("picture")) + 1).isTrue();
        QuickLayout d = QuickDefaults.of(spec, QuickEditorTest.ALL);
        assertWithMessage(dev + ": the default card has no Picture page").that(d.has("page:picture")).isFalse();
        QuickEditor e = new QuickEditor(cat, d, QuickEditorTest.topOnly(d));
        assertWithMessage(dev + ": the Picture page can be added as a tile")
                .that(e.add("page:picture") == EditResult.DONE && e.layout().get("page:picture").as == Presentation.WIDE).isTrue();
        QuickLayout back = QuickLayoutJson.reconcile(QuickLayoutJson.parse(QuickLayoutJson.write(e.toStore(null))), cat, d);
        assertWithMessage(dev + ": the Picture page survives the stored value").that(back.has("page:picture") && back.sameMenu(e.layout())).isTrue();
    }

    /**
     * The rows Store modules declare (2026-12-12): offered in the editor under their page's category, kept on the
     * card while the module is installed, dropped from the stored menu when it is removed (QuickLayout.without, what
     * lumen-menu AddOnRows.forget writes back), dropped on read when the module went while nothing wrote.
     */
    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void theRowOfAModuleComesAndGoes(Model model) {
        MenuSpec spec = model.spec;
        String key = "org.lumen.module.blackframe/black_frame";
        QuickItem item = QuickItem.addOn(key, ItemKind.TOGGLE, MenuSpec.PICTURE, List.of());
        QuickCatalog with = Catalogs.with(spec, List.of(item));
        QuickCatalog without = Catalogs.of(spec, QuickEditorTest.ALL);
        assertWithMessage("add-on: offered").that(with.has(key)).isTrue();
        assertWithMessage("add-on: under its page's category").that(with.get(key).group).isEqualTo(MenuSpec.PICTURE);
        assertWithMessage("add-on: a switch's looks").that(with.get(key).allows(Presentation.SMALL)).isTrue();
        QuickLayout d = QuickDefaults.of(spec, QuickEditorTest.ALL);
        List<Placement> items = new ArrayList<>(d.items);
        int small = -1;                                          // in the place of a small tile: the card still fits
        for (int i = 0; i < items.size() && small < 0; i++) if (items.get(i).as == Presentation.SMALL) small = i;
        items.set(small, new Placement(key, Presentation.SMALL));
        QuickLayout stored = d.with(items);
        assertWithMessage("add-on: kept while installed").that(QuickLayoutJson.reconcile(stored, with, d).has(key)).isTrue();
        assertWithMessage("add-on: dropped on read once removed").that(QuickLayoutJson.reconcile(stored, without, d).has(key)).isFalse();
        QuickLayout cleaned = stored.without("org.lumen.module.blackframe/");
        assertWithMessage("add-on: removed from the stored menu on uninstall").that(!cleaned.has(key) && cleaned.items.size() == d.items.size() - 1).isTrue();
        assertWithMessage("add-on: the stored menu round-trips without it").that(QuickLayoutJson.parse(QuickLayoutJson.write(cleaned)).has(key)).isFalse();
        assertWithMessage("add-on: another module's items stay").that(stored.without("org.lumen.module.other/") == stored).isTrue();

        // the Lumen Store's "To the quick menu" (lumen-menu MenuRequest.PIN_QUICK): the row joins the menu the user sees
        // as the pencil adds it, the menu to store keeps his own; a row there already, or gone, stores nothing
        QuickPin.Out fresh = QuickPin.add(with, d, null, key);
        if (fresh.result == EditResult.DONE) {
            assertWithMessage("pin: the default menu takes the row and is stored with it, every default item kept")
                    .that(fresh.store != null && fresh.store.has(key) && QuickLayoutJson.reconcile(fresh.store, with, d).has(key)
                            && fresh.store.items.size() == d.items.size() + 1 && fresh.store.items.containsAll(d.items)).isTrue();
        } else {
            assertWithMessage("pin: a full default card stores nothing (" + fresh.result + ")")
                    .that(fresh.result == EditResult.FULL && fresh.store == null).isTrue();
        }
        QuickPin.Out mine = QuickPin.add(with, d, cleaned, key);
        assertWithMessage("pin: his own menu takes the row in the free place, his items kept")
                .that(mine.result == EditResult.DONE && mine.store.has(key) && mine.store.items.containsAll(cleaned.items)
                        && QuickLayoutJson.parse(QuickLayoutJson.write(mine.store)).has(key)).isTrue();
        QuickPin.Out again = QuickPin.add(with, d, stored, key);
        assertWithMessage("pin: a row already on the menu stores nothing").that(again.result == EditResult.SAME && again.store == null).isTrue();
        QuickPin.Out gone = QuickPin.add(without, d, null, key);
        assertWithMessage("pin: a row the catalogue lacks (no quick place, module gone) stores nothing")
                .that(gone.result == EditResult.UNKNOWN && gone.store == null).isTrue();
    }

    /**
     * Add-ons with places (ModuleRows places, 2026-12-15): listed right after the first anchor this catalogue has,
     * under its group, several beside one anchor in key order whatever order they come in; an anchor the model lacks
     * falls to the next one, none at all: after the model's own as before; never beside another add-on.
     */
    @ParameterizedTest @MethodSource("org.lumen.menu.Model#withPicture")
    void aRowOfAModuleStandsBehindTheFirstAnchorOfTheModel(Model model) {
        MenuSpec spec = model.spec;
        String dbl = spec.profile.has(FeatureId.PICTURE_DYNAMIC_BLACK) ? "picture.dynamic_black" : null;
        String anchor = null;
        QuickCatalog bare = Catalogs.of(spec, QuickEditorTest.ALL);
        for (String a : new String[] {dbl, "picture.dynamic_contrast", "picture.gamma", "picture.mode"}) {
            if (a != null && bare.has(a)) { anchor = a; break; }
        }
        assertWithMessage(model + ": a picture row to stand beside").that(anchor).isNotNull();
        List<String> anchors = Arrays.asList("picture.no_such_row", anchor);
        QuickItem b = QuickItem.addOn("org.lumen.module.blackframe/black_frame", ItemKind.TOGGLE, MenuSpec.GENERAL, anchors);
        QuickItem d = QuickItem.addOn("org.lumen.module.dynamiclight/dynamic_light", ItemKind.CHOICE, MenuSpec.GENERAL, anchors);
        QuickItem plain = QuickItem.addOn("org.lumen.module.a/x", ItemKind.TOGGLE, MenuSpec.PICTURE, List.of());
        QuickItem lost = QuickItem.addOn("org.lumen.module.c/y", ItemKind.TOGGLE, MenuSpec.PICTURE,
                Arrays.asList("picture.no_such_row", "org.lumen.module.blackframe/black_frame"));
        for (List<QuickItem> in : Arrays.asList(Arrays.asList(d, plain, b, lost), Arrays.asList(lost, b, d, plain))) {
            QuickCatalog c = Catalogs.with(spec, in);
            List<String> ids = c.ids();
            int at = ids.indexOf(anchor);
            assertWithMessage("beside " + anchor + ": right after it, in key order")
                    .that(at >= 0 && ids.subList(at + 1, at + 3).equals(Arrays.asList(b.id, d.id))).isTrue();
            assertWithMessage("beside: under the anchor's group, whatever the module said")
                    .that(c.get(b.id).group.equals(bare.get(anchor).group) && c.get(d.id).group.equals(bare.get(anchor).group)).isTrue();
            assertWithMessage("beside: an add-on without places after the model's own, under its page")
                    .that(ids.indexOf(plain.id) > ids.indexOf(d.id) && MenuSpec.PICTURE.equals(c.get(plain.id).group)).isTrue();
            assertWithMessage("beside: never beside another add-on (an anchor the model lacks falls to the end)")
                    .that(ids.indexOf(lost.id) > ids.indexOf(d.id) && ids.size() == bare.ids().size() + 4).isTrue();
        }
    }
}
