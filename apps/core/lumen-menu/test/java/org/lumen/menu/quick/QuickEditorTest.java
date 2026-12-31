// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.lumen.menu.Arrow;
import org.lumen.menu.MenuOfModelsTest;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Model;

/**
 * The editor of the quick menu (the pencil): what is stored and what is made of a stored menu that no longer fits, how many items a card
 * takes, where a new one goes, moves, the search and the reset. The menus of the models: QuickMenuOfModelsTest.
 */
final class QuickEditorTest {
    static final Predicate<String> ALL = id -> true;
    private static final MenuSpec z9x = Model.of("g0082").spec, x50 = Model.of("g0111").spec;

    @Test void whatIsStoredComesBackAndJunkIsTheDefault() {
        MenuSpec spec = z9x;
        QuickCatalog cat = Catalogs.of(spec, ALL);
        QuickLayout d = QuickDefaults.of(spec, ALL);
        QuickLayout l = new QuickLayout(1, Density.LIST, d.items, Arrays.asList("lamp", "eye"));
        QuickLayout back = QuickLayoutJson.parse(QuickLayoutJson.write(l));
        assertWithMessage("json: round trip").that(back != null && back.sameMenu(l) && back.seen.equals(l.seen) && back.version == 1).isTrue();
        assertWithMessage("json: an id with a quote survives")
                .that(QuickLayoutJson.parse(QuickLayoutJson.write(new QuickLayout(1, Density.TILES, Collections.singletonList(new Placement("a\"b\\c", Presentation.WIDE)), Collections.emptyList()))).items.get(0).id).isEqualTo("a\"b\\c");
        assertWithMessage("json: as the versions before wrote it").that(QuickLayoutJson.parse(
                "{\"v\": 1, \"density\": \"list\", \"items\": [{\"id\": \"eye\", \"as\": \"wide\"}], \"seen\": [\"lamp\"]}").items.get(0).id).isEqualTo("eye");
        String w = QuickLayoutJson.write(l);
        for (String bad : new String[]{null, "", "  ", "not json", "[]", "{}", w.substring(0, w.length() / 2),
                w.replace("\"v\":1", "\"v\":2"), w.replace("\"v\":1", "\"v\":0"), w.replace("\"v\":1", "\"v\":\"1\""),
                w.replace("\"density\":\"list\"", "\"density\":\"grid\""), w.replace("\"items\":[", "\"items\":[7,"),
                w.replace("{\"id\":\"general\"", "{\"id\":\"\""), "{\"v\":1, \"density\": \"tiles\"}"}) {
            assertWithMessage("json: unreadable gives the default, never overwritten (" + bad + ")").that(QuickLayoutJson.parse(bad)).isNull();
        }
        QuickLayout odd = QuickLayoutJson.parse(w.replace("\"as\":\"round\"}", "\"as\":\"hexagon\"}"));
        assertWithMessage("json: an unknown look reads as none").that(odd != null && odd.items.get(0).as == null).isTrue();
        QuickLayout fixed = QuickLayoutJson.reconcile(odd, cat, d);
        assertWithMessage("json: an unknown look becomes the item's preferred one")
                .that(fixed.items.get(0).as == cat.get(fixed.items.get(0).id).preferred()).isTrue();
    }

    @Test void aStoredMenuIsRepairedWithoutLosingWhatIsHiddenNow() {
        MenuSpec spec = z9x;
        QuickCatalog cat = Catalogs.of(spec, ALL), noMirror = Catalogs.of(spec, id -> !"mirroring".equals(id));
        QuickLayout d = QuickDefaults.of(spec, ALL);
        List<Placement> items = new ArrayList<>(Arrays.asList(new Placement("lens.warp", Presentation.WIDE),
                new Placement("eye", Presentation.SLIDER), new Placement("mirroring", Presentation.SMALL),
                new Placement("eye", Presentation.WIDE), new Placement("input", Presentation.WIDE)));
        QuickLayout stored = new QuickLayout(1, Density.TILES, items, Collections.emptyList());
        QuickLayout shown = QuickLayoutJson.reconcile(stored, cat, d);
        assertWithMessage("repair: an id the profile lacks is not shown").that(shown.has("lens.warp")).isFalse();
        assertWithMessage("repair: a look the item lacks becomes its preferred one").that(shown.get("eye").as).isEqualTo(Presentation.WIDE);
        assertWithMessage("repair: a duplicate after the first goes").that(shown.items.stream().filter(p -> p.id.equals("eye")).count() == 1).isTrue();
        assertWithMessage("repair: All settings and the pencil come back")
                .that(shown.get("general") != null && shown.get("edit") != null && shown.get("general").as == Presentation.ROUND
                        && shown.get("edit").as == Presentation.ROUND).isTrue();
        QuickLayout gone = QuickLayoutJson.reconcile(stored, noMirror, d);
        assertWithMessage("repair: an item unusable now is hidden").that(!gone.has("mirroring") && shown.has("mirroring")).isTrue();
        QuickLayout kept = QuickLayoutJson.toStore(stored, gone, noMirror);
        assertWithMessage("repair: the stored value keeps hidden ids after the item they followed " + kept.items)
                .that(kept.indexOf("lens.warp") == 0 && kept.indexOf("mirroring") == kept.indexOf("eye") + 1).isTrue();
        assertWithMessage("repair: storing marks every catalogue id seen").that(kept.seen.containsAll(noMirror.ids())).isTrue();
        // too tall: the card loses items from its end, pinned ones stay
        List<Placement> many = new ArrayList<>();
        for (QuickItem it : cat.items()) many.add(new Placement(it.id, it.allows(Presentation.SLIDER) ? Presentation.SLIDER : Presentation.WIDE));
        QuickLayout tall = QuickLayoutJson.reconcile(new QuickLayout(1, Density.TILES, many, Collections.emptyList()), cat, d);
        assertWithMessage("repair: a menu too tall is cut until it fits " + QuickPacker.pack(tall).height)
                .that(QuickPacker.pack(tall).fits() && tall.has("general") && tall.has("edit") && tall.items.size() < many.size()).isTrue();
        QuickLayout list = QuickLayoutJson.reconcile(new QuickLayout(1, Density.LIST, d.items, Collections.emptyList()), cat, d);
        assertWithMessage("repair: a list too long is cut until it fits").that(QuickPacker.pack(list).fits() && list.has("general")).isTrue();
        QuickItem volume = cat.get("sound.volume");
        assertWithMessage("new: nothing stored, nothing marked").that(QuickEditor.isNew(null, volume)).isFalse();
        assertWithMessage("new: a stored menu marks what came after it")
                .that(QuickEditor.isNew(kept.seen(List.of("lamp")), volume) && !QuickEditor.isNew(kept.seen(List.of("sound.volume")), volume)).isTrue();
        assertWithMessage("new: an app comes and goes by itself, it is never marked").that(QuickEditor.isNew(kept, Catalogs.app("a.film"))).isFalse();
    }

    // ------------------------------------------------------------------ circles of a menu that was stored before only the gear and the pencil were ones
    private static final List<Placement> OLD_TOP = List.of(new Placement("network", Presentation.ROUND), new Placement("theme", Presentation.ROUND),
            new Placement("edit", Presentation.ROUND), new Placement("general", Presentation.ROUND));

    /** The default card of an older image, without {@code gone}: network and theme stand beside the clock. */
    private static QuickLayout oldCard(MenuSpec spec, String... gone) {
        List<Placement> items = new ArrayList<>(OLD_TOP);
        for (Placement p : QuickDefaults.of(spec, ALL).items) if (p.as != Presentation.ROUND && !Arrays.asList(gone).contains(p.id)) items.add(p);
        return new QuickLayout(1, Density.TILES, items, List.of("eye"));
    }

    private static QuickLayout shown(MenuSpec spec, QuickLayout stored) {
        return QuickLayoutJson.reconcile(QuickLayoutJson.parse(QuickLayoutJson.write(stored)), Catalogs.of(spec, ALL), QuickDefaults.of(spec, ALL));
    }

    /** Everything but {@code but}, in its order with its look. */
    private static List<Placement> rest(QuickLayout l, String... but) { return l.items.stream().filter(p -> !Arrays.asList(but).contains(p.id)).toList(); }

    @Test void aCircleOfAnOlderMenuFillsTheFirstGap() {
        QuickLayout stored = oldCard(z9x, "sound", "mirroring"), now = shown(z9x, stored);
        QuickPacker.Card c = QuickPacker.pack(now);
        assertWithMessage("only the pencil and the gear are left " + c).that(c.round.stream().map(p -> p.id).toList()).containsExactly("edit", "general").inOrder();
        assertWithMessage("network in the topmost gap, theme in the next one " + c)
                .that(c.lineOf("network") == 1 && c.lineOf("theme") == 3 && now.get("network").as == Presentation.SMALL && now.get("theme").as == Presentation.SMALL).isTrue();
        assertWithMessage("everything else is as he left it").that(rest(now, "network", "theme")).isEqualTo(rest(stored, "network", "theme"));
        List<List<String>> was = lines(QuickPacker.pack(stored)), is = lines(c);
        for (int i = 0; i < was.size(); i++) assertWithMessage("line " + i).that(is.get(i)).containsAtLeastElementsIn(was.get(i)).inOrder();
        assertWithMessage("the height too").that(c.height).isEqualTo(QuickPacker.pack(stored).height);
        assertWithMessage("a second look gives the same").that(shown(z9x, stored).sameMenu(now)).isTrue();
    }

    @Test void withoutAGapTheCirclesHaveALineOfTheirOwnIfItFits() {
        QuickLayout stored = oldCard(z9x), now = shown(z9x, stored);
        QuickPacker.Card c = QuickPacker.pack(now);
        assertWithMessage("side by side behind the last tile, above the slider " + c)
                .that(c.lineOf("network") == 4 && c.lineOf("theme") == 4 && c.lineOf("lamp") == 5 && c.fits()).isTrue();
        assertWithMessage("nothing else moved in the order").that(rest(now, "network", "theme")).isEqualTo(rest(stored, "network", "theme"));
    }

    @Test void onAFullCardTheCirclesAreInTheListAlone() {
        QuickLayout stored = oldCard(x50), now = shown(x50, stored);
        assertWithMessage("two sliders leave no room for a line, and no tile goes for them " + now).that(now.items).isEqualTo(rest(stored, "network", "theme"));
        QuickEditor e = new QuickEditor(Catalogs.of(x50, ALL), QuickDefaults.of(x50, ALL), now);
        assertWithMessage("the list begins with them").that(e.often(stored).stream().map(i -> i.id).toList().subList(0, 2)).containsExactly("network", "theme").inOrder();
        QuickLayout list = shown(x50, stored.with(Density.LIST));
        assertWithMessage("a list that is full too").that(QuickPacker.pack(list).fits() && !list.has("network") && !list.has("theme")).isTrue();
    }

    @Test void aCircleOfAnotherItemBecomesATileToo() {
        List<Placement> items = new ArrayList<>(List.of(new Placement("sound.volume", Presentation.ROUND), new Placement("eye", Presentation.ROUND)));
        items.addAll(List.of(new Placement("general", Presentation.FOOTER), new Placement("picture", Presentation.WIDE)));
        QuickLayout now = shown(z9x, new QuickLayout(1, Density.TILES, items, List.of()));
        assertWithMessage("volume and eye beside the picture " + now).that(QuickPacker.pack(now).lines).hasSize(1);
        assertWithMessage("in that order").that(now.items.stream().map(p -> p.id).toList()).containsExactly("general", "picture", "sound.volume", "eye", "edit").inOrder();
    }

    /** What nobody has now stays stored in its place, also when it comes while the editor is open: the apps are read a moment later. */
    @Test void anAppThatIsGoneKeepsItsPlace() {
        QuickLayout d = QuickDefaults.of(z9x, ALL);
        List<Placement> items = new ArrayList<>(QuickEditorTest.topOnly(d).items);
        items.addAll(List.of(new Placement("app:a.film", Presentation.WIDE), new Placement("picture", Presentation.WIDE)));
        QuickLayout stored = new QuickLayout(1, Density.TILES, items, List.of());
        QuickCatalog without = Catalogs.of(z9x, ALL), with = Catalogs.with(z9x, List.of(Catalogs.app("a.film")));
        QuickLayout now = QuickLayoutJson.reconcile(stored, without, d);
        assertWithMessage("not shown").that(now.has("app:a.film")).isFalse();
        QuickEditor e = new QuickEditor(without, d, now);
        e.offer(with);
        assertWithMessage("another change").that(e.add("sound")).isEqualTo(EditResult.DONE);
        QuickLayout kept = e.toStore(stored);
        assertWithMessage("still before the picture " + kept).that(kept.indexOf("app:a.film") == kept.indexOf("picture") - 1).isTrue();
        assertWithMessage("installed again, it is back").that(QuickLayoutJson.reconcile(kept, with, d).get("app:a.film").as).isEqualTo(Presentation.WIDE);
        assertWithMessage("no app is written down as seen").that(kept.seen).doesNotContain("app:a.film");
    }

    /** He took an app off the projector, filled its place, and installs it again: what he put there stays, and so do the sliders below it. */
    @Test void whatComesBackTakesNoPlaceFromTheOthers() {
        QuickLayout d = QuickDefaults.of(z9x, ALL);
        List<Placement> items = new ArrayList<>(d.items);
        items.add(d.indexOf("lamp"), new Placement("app:a.film", Presentation.WIDE));
        QuickLayout stored = d.with(items);
        List<QuickItem> inputs = List.of(Catalogs.input(1), Catalogs.input(2));
        QuickCatalog without = Catalogs.with(z9x, inputs), with = Catalogs.with(z9x, List.of(inputs.get(0), inputs.get(1), Catalogs.app("a.film")));
        QuickEditor e = new QuickEditor(without, d, QuickLayoutJson.reconcile(stored, without, d));
        assertWithMessage("two inputs fill the line").that(e.add("input:1") == EditResult.DONE && e.add("input:2") == EditResult.DONE).isTrue();
        QuickLayout full = QuickLayoutJson.parse(QuickLayoutJson.write(e.toStore(stored)));
        assertWithMessage("the app is kept, and known as away").that(full.has("app:a.film") && full.away.equals(List.of("app:a.film"))).isTrue();
        QuickLayout now = QuickLayoutJson.reconcile(full, with, d);
        assertWithMessage("the card is as he left it " + now).that(now.items).isEqualTo(e.layout().items);
        QuickEditor again = new QuickEditor(with, d, now);
        assertWithMessage("the list begins with the app").that(again.often(full).get(0).id).isEqualTo("app:a.film");
        assertWithMessage("another change").that(again.remove("sound")).isEqualTo(EditResult.DONE);
        assertWithMessage("does not cost him the brightness").that(again.toStore(full).has("lamp")).isTrue();
        List<Placement> room = new ArrayList<>(full.items);
        room.removeIf(p -> p.id.equals("input:2"));
        assertWithMessage("with room the app is back in its place").that(QuickLayoutJson.reconcile(full.with(room), with, d).has("app:a.film")).isTrue();
    }

    @Test void aFullCardTakesNoMore() {
        QuickCatalog cat = Catalogs.of(z9x, ALL);
        QuickLayout d = QuickDefaults.of(z9x, ALL);
        QuickEditor e = new QuickEditor(cat, d, d);
        assertWithMessage("capacity: the volume slider fits the Z9X card")
                .that(e.add("sound.volume") == EditResult.DONE && e.look("sound.volume") == Presentation.SLIDER
                        && QuickPacker.pack(e.layout()).height == 948).isTrue();
        assertWithMessage("capacity: full tile lines, no room for a slider: a second one is refused")
                .that(e.room(ItemKind.SLIDER) || e.add("picture.pq.contrast") != EditResult.FULL || e.inMenu("picture.pq.contrast")).isFalse();
        assertWithMessage("capacity: the list does not take 17 items").that(e.setDensity(Density.LIST)).isEqualTo(EditResult.FULL);
        assertWithMessage("capacity: a smaller look still works").that(e.setLook("sound.volume", Presentation.SMALL)).isEqualTo(EditResult.DONE);
        assertWithMessage("capacity: the volume as a small tile opens a new row of its own").that(QuickPacker.pack(e.layout()).lineOf("sound.volume") == 5).isTrue();
        assertWithMessage("capacity: no room for the sharpness slider, it fills the volume's line as a wide tile")
                .that(e.add("picture.pq.sharpness") == EditResult.DONE && e.look("picture.pq.sharpness") == Presentation.WIDE
                        && QuickPacker.pack(e.layout()).lineOf("picture.pq.sharpness") == 5 && QuickPacker.pack(e.layout()).height == 972).isTrue();
        assertWithMessage("capacity: without the volume and the sharpness the contrast slider fits")
                .that(e.remove("sound.volume") == EditResult.DONE && e.remove("picture.pq.sharpness") == EditResult.DONE
                        && e.add("picture.pq.contrast") == EditResult.DONE
                        && e.look("picture.pq.contrast") == Presentation.SLIDER).isTrue();
    }

    /** On a full card a new item stands exactly where the old one was, whatever both are: nothing else moves for a tile, and the card fits always. */
    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void aNewItemTakesThePlaceOfAnotherOne(Model model) {
        QuickCatalog cat = Catalogs.with(model.spec, List.of(Catalogs.input(2)));
        QuickLayout d = QuickDefaults.of(model.spec, ALL);
        for (QuickItem it : cat.items()) {
            if (d.has(it.id) || !List.of("sound.volume", "theme", "input:2", "settings.sleep_timer").contains(it.id)) continue;
            for (Placement old : d.items) {
                QuickEditor e = new QuickEditor(cat, d, d);
                String what = model + ": " + it.id + " for " + old;
                boolean pinned = cat.get(old.id).pinned();
                if (pinned) assertWithMessage(what).that(e.canReplace(old.id, it.id) || e.replace(old.id, it.id) == EditResult.DONE).isFalse();
                if (pinned || !e.canReplace(old.id, it.id)) {
                    assertWithMessage(what + ": a tile always gives its place").that(pinned || old.as == Presentation.SLIDER).isTrue();
                    continue;
                }
                assertWithMessage(what).that(e.replace(old.id, it.id)).isEqualTo(EditResult.DONE);
                assertWithMessage(what + ": in its place").that(e.layout().items.get(d.indexOf(old.id)).id).isEqualTo(it.id);
                assertWithMessage(what + ": the card fits").that(QuickPacker.pack(e.layout()).fits()).isTrue();
                assertWithMessage(what + ": one OK brings the old one back").that(e.often(null).get(0).id).isEqualTo(old.id);
                if (old.as == Presentation.SLIDER) continue;
                assertWithMessage(what + ": with its look").that(e.look(it.id)).isEqualTo(old.as);
                List<List<String>> want = new ArrayList<>();
                for (List<String> line : lines(QuickPacker.pack(d))) want.add(line.stream().map(id -> id.equals(old.id) ? it.id : id).toList());
                assertWithMessage(what + ": nothing else moves").that(lines(QuickPacker.pack(e.layout()))).isEqualTo(want);
            }
        }
    }

    @Test void aListGivesItsPlacesToo() {
        QuickCatalog cat = Catalogs.of(z9x, ALL);
        QuickLayout d = QuickDefaults.of(z9x, ALL);
        List<Placement> items = new ArrayList<>(topOnly(d).items);
        for (String id : List.of("sound", "focus", "input", "bluetooth", "eye", "zoom", "keystone", "game", "picture")) items.add(new Placement(id, Presentation.WIDE));
        QuickEditor e = new QuickEditor(cat, d, new QuickLayout(1, Density.LIST, items, List.of()));
        assertWithMessage("nine lines are all " + QuickPacker.pack(e.layout()).height).that(e.add("theme")).isEqualTo(EditResult.FULL);
        assertWithMessage("the theme for the zoom").that(e.replace("zoom", "theme") == EditResult.DONE && QuickPacker.pack(e.layout()).lineOf("theme") == 5).isTrue();
        assertWithMessage("one that is there already takes no other place").that(e.canReplace("game", "theme")).isFalse();
    }

    @Test void aShortMenuBecomesAListAndThePinnedItemsStay() {
        QuickCatalog cat = Catalogs.of(z9x, ALL);
        QuickLayout d = QuickDefaults.of(z9x, ALL);
        QuickEditor s = new QuickEditor(cat, d, d);
        for (String id : new String[]{"keystone.ak_now", "keystone", "zoom", "focus", "bluetooth", "picture.3d", "game",
                "mirroring"}) assertWithMessage("remove " + id).that(s.remove(id)).isEqualTo(EditResult.DONE);
        assertWithMessage("remove: projection gave its place to mirroring, not in the menu").that(s.remove("projection")).isEqualTo(EditResult.UNKNOWN);
        assertWithMessage("capacity: a short menu becomes a list").that(s.setDensity(Density.LIST)).isEqualTo(EditResult.DONE);
        assertWithMessage("list: one item per row").that(QuickPacker.pack(s.layout()).lines.size()).isEqualTo(5);
        assertWithMessage("pinned: All settings stays").that(s.remove("general") == EditResult.PINNED && s.remove("edit") == EditResult.PINNED).isTrue();
        assertWithMessage("pinned: All settings may be a footer button, never a tile")
                .that(s.setLook("general", Presentation.FOOTER) == EditResult.DONE && s.setLook("general", Presentation.WIDE) == EditResult.UNKNOWN
                        && QuickPacker.pack(s.layout()).footer.size() == 1).isTrue();
        assertWithMessage("no other item can be a circle").that(new QuickEditor(cat, d, d).setLook("eye", Presentation.ROUND)).isEqualTo(EditResult.UNKNOWN);
    }

    @Test void aRowHoldsFourUnits() {
        QuickLayout d = QuickDefaults.of(z9x, ALL);
        // squares stay square, rows hold four units; the default card keeps today's tile sizes
        for (QuickPacker.Line l : QuickPacker.pack(d).lines) {
            if (l.kind != LineKind.TILES) continue;
            int w = 0, wides = 0;
            for (Placement p : l.cells) { w += p.as == Presentation.WIDE ? 272 : 120; if (p.as == Presentation.WIDE) wides++; }
            w += 16 * (l.cells.size() - 1);
            assertWithMessage("row " + l + ": 544 wide, one wide tile in the default card").that(w <= 544 && wides <= 1).isTrue();
            for (int i = 0; i < l.cells.size(); i++) {
                assertWithMessage("row " + l + ": cell " + i + " keeps today's width")
                        .that(l.width(i) == (l.cells.get(i).as == Presentation.WIDE ? 272 : 120)).isTrue();
            }
        }
        QuickLayout four = new QuickLayout(1, Density.TILES, Arrays.asList(new Placement("sound", Presentation.SMALL),
                new Placement("focus", Presentation.SMALL), new Placement("eye", Presentation.SMALL),
                new Placement("bluetooth", Presentation.SMALL), new Placement("input", Presentation.SMALL)), Collections.emptyList());
        QuickPacker.Line l4 = QuickPacker.pack(four).lines.get(0);
        assertWithMessage("a fifth small tile opens the next row")
                .that(QuickPacker.pack(four).lines.size() == 2 && QuickPacker.pack(four).lines.get(1).height == 120).isTrue();
        assertWithMessage("row of four small tiles: 124 px squares " + l4).that(l4.cells.size() == 4 && l4.four() && l4.height == 124).isTrue();
    }

    private static Placement w(String id) { return new Placement(id, Presentation.WIDE); }

    private static Placement s(String id) { return new Placement(id, Presentation.SMALL); }

    private static QuickLayout tiles(Placement... ps) { return new QuickLayout(1, Density.TILES, Arrays.asList(ps), Collections.emptyList()); }

    /**
     * Two wide tiles side by side (TITAN Noir Max user, Discord 2026-12-01: only one wide tile fitted a row): a line
     * holds four units, any mix, so two wide tiles share it at half the card each; the editor puts a wide tile beside
     * another one; up and down go to the tile under the middle of the one you are on. The stored value keeps its
     * format: a menu stored before packs as before unless a wide tile stood alone with a wide tile after it, and it
     * never stops fitting.
     */
    @Test void twoWideTilesShareALine() {
        QuickPacker.Card c = QuickPacker.pack(tiles(w("a"), w("b"), s("c"), s("d")));
        QuickPacker.Line l0 = c.lines.get(0);
        assertWithMessage("two wide: a line holds two wide tiles " + c)
                .that(c.lines.size() == 2 && l0.cells.size() == 2 && l0.kind == LineKind.TILES && l0.height == 120 && c.lineOf("b") == 0
                        && c.lineOf("c") == 1).isTrue();
        assertWithMessage("two wide: half the card each, the gap between")
                .that(l0.width(0) == 264 && l0.width(1) == 264 && l0.left(0) == 0 && l0.left(1) == 280 && l0.left(1) + l0.width(1) == QuickPacker.INNER).isTrue();
        QuickPacker.Line l1 = c.lines.get(1);
        assertWithMessage("two wide: the next line keeps its small squares").that(l1.width(0) == 120 && l1.left(1) == 136).isTrue();
        QuickPacker.Line one = QuickPacker.pack(tiles(w("a"), s("x"), w("b"))).lines.get(0);
        assertWithMessage("two wide: a wide tile and a small one leave no room for a second wide")
                .that(!one.takes(Presentation.WIDE) && one.takes(Presentation.SMALL) && one.width(0) == 272 && one.width(1) == 120 && one.left(1) == 288).isTrue();
        assertWithMessage("two wide: a wide tile alone takes another wide one").that(QuickPacker.pack(tiles(w("a"))).lines.get(0).takes(Presentation.WIDE)).isTrue();
        assertWithMessage("two wide: a full pair takes nothing").that(!l0.takes(Presentation.WIDE) && !l0.takes(Presentation.SMALL)).isTrue();
        QuickPacker.Card mix = QuickPacker.pack(tiles(s("p"), w("a"), s("q"), w("b"), w("c"), s("r"), s("t"), s("u")));
        assertWithMessage("two wide: lines fill in order " + mix)
                .that(mix.lines.size() == 3 && mix.lineOf("q") == 0 && mix.lineOf("b") == 1 && mix.lineOf("c") == 1 && mix.lineOf("r") == 2
                        && mix.lines.get(2).four() == false && mix.lines.get(2).width(0) == 120).isTrue();
    }

    @Test void upAndDownGoToTheTileUnderTheMiddle() {
        // the tile under the middle of another one (UP / DOWN in the card and in the editor)
        List<int[]> four = Arrays.asList(new int[]{0, 124}, new int[]{140, 264}, new int[]{280, 404}, new int[]{420, 544});
        List<int[]> pair = Arrays.asList(new int[]{0, 264}, new int[]{280, 544});
        assertWithMessage("under: the right wide tile goes down to the first tile under it").that(QuickPacker.under(280, 544, four) == 2).isTrue();
        assertWithMessage("under: the left wide tile goes down to the first tile").that(QuickPacker.under(0, 264, four) == 0).isTrue();
        assertWithMessage("under: the second small tile goes up to the left wide tile").that(QuickPacker.under(140, 264, pair) == 0).isTrue();
        assertWithMessage("under: the third and fourth go up to the right wide tile")
                .that(QuickPacker.under(280, 404, pair) == 1 && QuickPacker.under(420, 544, pair) == 1).isTrue();
        assertWithMessage("under: a small tile of a wide line goes to the square under it")
                .that(QuickPacker.under(288, 408, four) == 2 && QuickPacker.under(424, 544, four) == 3).isTrue();
        assertWithMessage("under: a line of one cell").that(QuickPacker.under(420, 544, Collections.singletonList(new int[]{0, 544})) == 0).isTrue();
        assertWithMessage("under: nothing overlaps, the nearest middle")
                .that(QuickPacker.under(500, 544, Collections.singletonList(new int[]{0, 120})) == 0
                        && QuickPacker.under(500, 544, Arrays.asList(new int[]{0, 120}, new int[]{136, 256})) == 1).isTrue();
        assertWithMessage("under: an empty line").that(QuickPacker.under(0, 120, Collections.<int[]>emptyList()) == -1).isTrue();
    }

    @Test void theEditorPutsAWideTileBesideAnotherOne() {
        QuickCatalog cat = Catalogs.of(x50, ALL);
        QuickLayout d = QuickDefaults.of(x50, ALL);
        QuickEditor e = new QuickEditor(cat, d, topOnly(d));
        assertWithMessage("editor: picture added and wide")
                .that(e.add("picture") == EditResult.DONE
                        && (e.look("picture") == Presentation.WIDE || e.setLook("picture", Presentation.WIDE) == EditResult.DONE)).isTrue();
        assertWithMessage("editor: sound added and wide")
                .that(e.add("sound") == EditResult.DONE
                        && (e.look("sound") == Presentation.WIDE || e.setLook("sound", Presentation.WIDE) == EditResult.DONE)).isTrue();
        QuickPacker.Card ec = QuickPacker.pack(e.layout());
        assertWithMessage("editor: picture and sound side by side " + ec)
                .that(ec.lineOf("picture") == 0 && ec.lineOf("sound") == 0 && ec.lines.get(0).cells.size() == 2).isTrue();
        assertWithMessage("editor: a wide tile added to a line with one wide tile takes its free half")
                .that(e.remove("sound") == EditResult.DONE && e.add("input") == EditResult.DONE && e.look("input") == Presentation.WIDE
                        && QuickPacker.pack(e.layout()).lineOf("input") == 0).isTrue();
        QuickEditor m = new QuickEditor(cat, d, d.with(withTiles(d, w("picture"), s("sound"), w("input"))));
        QuickPacker.Card mc = QuickPacker.pack(m.layout());
        assertWithMessage("editor: input on its own line first " + mc).that(mc.lineOf("input") == 1 && mc.lineOf("sound") == 0).isTrue();
        assertWithMessage("editor: LEFT puts the wide tile beside the wide tile before it")
                .that(m.move("input", Arrow.LEFT) == EditResult.DONE && QuickPacker.pack(m.layout()).lineOf("input") == 0
                        && QuickPacker.pack(m.layout()).lineOf("picture") == 0 && QuickPacker.pack(m.layout()).lineOf("sound") == 1).isTrue();
        QuickEditor u = new QuickEditor(cat, d, d.with(withTiles(d, w("picture"), w("input"), s("sound"), s("focus"), s("bluetooth"), s("eye"))));
        assertWithMessage("editor: DOWN from the right wide tile trades places with the first tile under it (bluetooth)")
                .that(u.move("input", Arrow.DOWN) == EditResult.DONE && u.layout().indexOf("bluetooth") == u.layout().indexOf("picture") + 1
                        && QuickPacker.pack(u.layout()).lineOf("input") == 1).isTrue();
        u = new QuickEditor(cat, d, d.with(withTiles(d, w("picture"), w("input"), s("sound"), s("focus"), s("bluetooth"), s("eye"))));
        assertWithMessage("editor: UP from the second small tile trades places with the left wide tile above it")
                .that(u.move("focus", Arrow.UP) == EditResult.DONE && u.layout().indexOf("focus") == u.layout().indexOf("input") - 1
                        && QuickPacker.pack(u.layout()).lineOf("focus") == 0 && QuickPacker.pack(u.layout()).lineOf("picture") == 1).isTrue();
    }

    @Test void aStoredPairComesBack() {
        // stored menus: the same format, the same lines unless a lone wide tile had a wide one after it, never too tall
        QuickLayout back = QuickLayoutJson.parse(QuickLayoutJson.write(tiles(w("a"), w("b"))));
        assertWithMessage("stored: the format stays version 1, a pair round trips")
                .that(back != null && back.version == 1 && QuickLayout.VERSION == 1 && QuickPacker.pack(back).lines.size() == 1).isTrue();
    }

    /** The default's round items and sliders around {@code ps} as its tiles. */
    private static List<Placement> withTiles(QuickLayout d, Placement... ps) {
        List<Placement> out = new ArrayList<>();
        for (Placement p : d.items) if (p.as == Presentation.ROUND) out.add(p);
        out.addAll(Arrays.asList(ps));
        for (Placement p : d.items) if (p.as == Presentation.SLIDER) out.add(p);
        return out;
    }

    /**
     * Every menu a user could have stored (all orders of wide, small, slider and footer items up to 9, then random
     * ones up to 22) packs as the packer of 2026-11-18 packed it (one wide tile per line) unless a line held one wide
     * tile alone and a wide tile came next, and every one that fitted then fits now.
     */
    @Test void everyMenuThatAUserCouldHaveStoredStillFits() {
        int same = 0, joined = 0, wrongJoin = 0, lost = 0, n = 0;
        Random rnd = new Random(1202);
        List<char[]> seqs = new ArrayList<>();
        for (int len = 1; len <= 9; len++) {
            int total = (int) Math.pow(4, len);
            for (int k = 0; k < total; k++) {
                char[] s = new char[len];
                for (int i = 0, x = k; i < len; i++, x /= 4) s[i] = "WSLF".charAt(x % 4);
                seqs.add(s);
            }
        }
        for (int k = 0; k < 60000; k++) {
            char[] s = new char[4 + rnd.nextInt(19)];
            for (int i = 0; i < s.length; i++) s[i] = "WWWSSSLF".charAt(rnd.nextInt(8));
            seqs.add(s);
        }
        for (char[] s : seqs) {
            List<Placement> ps = new ArrayList<>();
            for (int i = 0; i < s.length; i++) {
                Presentation as = s[i] == 'W' ? Presentation.WIDE : s[i] == 'S' ? Presentation.SMALL : s[i] == 'L' ? Presentation.SLIDER : Presentation.FOOTER;
                ps.add(new Placement("i" + i, as));
            }
            QuickLayout l = new QuickLayout(1, Density.TILES, ps, Collections.emptyList());
            QuickPacker.Card now = QuickPacker.pack(l);
            List<List<String>> was = oldLines(ps);
            int oldH = oldHeight(ps, was);
            n++;
            if (lines(now).equals(was)) same++;
            else if (loneWideThenWide(ps, was)) joined++;
            else wrongJoin++;
            if (oldH <= QuickPacker.MAX_H && now.height > QuickPacker.MAX_H) lost++;
        }
        assertWithMessage("stored: " + n + " menus, " + same + " pack as before, " + joined + " join a lone wide tile with the next wide one, " + wrongJoin + " differ otherwise")
                .that(wrongJoin == 0 && same > 0 && joined > 0).isTrue();
        assertWithMessage("stored: no menu that fitted before is too tall now (" + lost + ")").that(lost == 0).isTrue();
    }

    private static List<List<String>> lines(QuickPacker.Card c) {
        List<List<String>> out = new ArrayList<>();
        for (QuickPacker.Line l : c.lines) {
            List<String> r = new ArrayList<>();
            for (Placement p : l.cells) r.add(p.id);
            out.add(r);
        }
        return out;
    }

    /** The packer of 2026-11-18 (qm-editor): four units, a second wide tile opens a new line. */
    private static List<List<String>> oldLines(List<Placement> ps) {
        List<List<String>> out = new ArrayList<>();
        List<String> cur = null;
        int units = 0;
        boolean wide = false;
        for (Placement p : ps) {
            if (p.as == Presentation.FOOTER || p.as == Presentation.ROUND) continue;
            if (p.as == Presentation.SLIDER) { out.add(new ArrayList<>(Collections.singletonList(p.id))); cur = null; continue; }
            int u = p.as == Presentation.WIDE ? 2 : 1;
            if (cur == null || units + u > 4 || p.as == Presentation.WIDE && wide) {
                cur = new ArrayList<>();
                out.add(cur);
                units = 0;
                wide = false;
            }
            cur.add(p.id);
            units += u;
            wide |= p.as == Presentation.WIDE;
        }
        return out;
    }

    private static int oldHeight(List<Placement> ps, List<List<String>> lines) {
        Map<String, Presentation> as = new HashMap<>();
        boolean footer = false;
        for (Placement p : ps) { as.put(p.id, p.as); footer |= p.as == Presentation.FOOTER; }
        int y = 24 + 124;
        for (int i = 0; i < lines.size(); i++) {
            boolean sl = as.get(lines.get(i).get(0)) == Presentation.SLIDER;
            boolean start = sl && (i == 0 || as.get(lines.get(i - 1).get(0)) != Presentation.SLIDER);
            boolean end = sl && (i == lines.size() - 1 || as.get(lines.get(i + 1).get(0)) != Presentation.SLIDER);
            if (i > 0) y += 16;
            if (start) y += 6;
            y += sl ? 96 : lines.get(i).size() == 4 ? 124 : 120;
            if (end) y += 18;
        }
        if (footer) y += (lines.isEmpty() ? 0 : 16) + 68;
        return y + 24;
    }

    /** True when the old packing put a wide tile alone on a line with a wide tile right after it in the menu. */
    private static boolean loneWideThenWide(List<Placement> ps, List<List<String>> was) {
        Map<String, Integer> at = new HashMap<>();
        for (int i = 0; i < ps.size(); i++) at.put(ps.get(i).id, i);
        for (List<String> l : was) {
            if (l.size() != 1) continue;
            int i = at.get(l.get(0));
            if (ps.get(i).as != Presentation.WIDE) continue;
            for (int j = i + 1; j < ps.size(); j++) {
                Presentation as = ps.get(j).as;
                if (as == Presentation.FOOTER || as == Presentation.ROUND) continue;
                if (as == Presentation.WIDE) return true;
                break;
            }
        }
        return false;
    }

    /**
     * A free place anywhere takes a new item (a TITAN user saw the menu called full beside a free place): the gap a
     * removed tile left, whatever look the item prefers; a full card refuses.
     */
    @Test void aFreePlaceAnywhereTakesANewItem() {
        QuickCatalog cat = Catalogs.of(x50, ALL);
        QuickLayout d = QuickDefaults.of(x50, ALL);
        int h = QuickPacker.pack(d).height;
        QuickEditor g = new QuickEditor(cat, d, d);
        assertWithMessage("gap: X50 default card, every tile line full (" + h + " px)")
                .that(g.remove("zoom") == EditResult.DONE && QuickPacker.pack(g.layout()).lines.get(0).cells.size() == 2).isTrue();
        List<String> before = lines(g.layout());
        assertWithMessage("gap: a switch (small first) goes into the gap of the first line")
                .that(g.add("keystone.realtime") == EditResult.DONE && g.look("keystone.realtime") == Presentation.SMALL
                        && QuickPacker.pack(g.layout()).lineOf("keystone.realtime") == 0 && QuickPacker.pack(g.layout()).height == h).isTrue();
        List<String> after = lines(g.layout());
        assertWithMessage("gap: the other lines stay as they were").that(before.subList(1, before.size())).isEqualTo(after.subList(1, after.size()));
        QuickEditor a = new QuickEditor(cat, d, d);
        a.remove("zoom");
        assertWithMessage("gap: an action (wide first) takes a one tile gap as a small tile")
                .that(a.add("keystone.manual") == EditResult.DONE && a.look("keystone.manual") == Presentation.SMALL
                        && QuickPacker.pack(a.layout()).lineOf("keystone.manual") == 0 && QuickPacker.pack(a.layout()).height == h).isTrue();
        QuickEditor c = new QuickEditor(cat, d, d);
        assertWithMessage("gap: with full tile lines an action is refused").that(c.add("keystone.manual") == EditResult.FULL && !c.inMenu("keystone.manual")).isTrue();
        QuickEditor m = new QuickEditor(cat, d, d);
        assertWithMessage("move on a full card: the last small tile of a line trades places with the next small tile")
                .that(m.move("zoom", Arrow.RIGHT) == EditResult.DONE && QuickPacker.pack(m.layout()).lineOf("zoom") == 1
                        && QuickPacker.pack(m.layout()).lineOf("sound") == 0 && QuickPacker.pack(m.layout()).height == h).isTrue();
        assertWithMessage("move on a full card: LEFT then steps before the wide tile of its new line (that fits)")
                .that(m.move("zoom", Arrow.LEFT) == EditResult.DONE && QuickPacker.pack(m.layout()).lines.get(1).cells.get(0).id.equals("zoom")
                        && QuickPacker.pack(m.layout()).height == h).isTrue();
        m = new QuickEditor(cat, d, d);
        assertWithMessage("move: inside a line still steps one place")
                .that(m.move("keystone", Arrow.RIGHT) == EditResult.DONE && m.layout().indexOf("keystone") == d.indexOf("zoom")).isTrue();
    }

    private static List<String> lines(QuickLayout l) {
        List<String> out = new ArrayList<>();
        for (QuickPacker.Line ln : QuickPacker.pack(l).lines) out.add(ln.toString());
        return out;
    }

    @Test void anItemMovesWithTheArrowsAndResetTakesItBack() {
        MenuSpec spec = z9x;
        QuickCatalog cat = Catalogs.of(spec, ALL);
        QuickLayout d = QuickDefaults.of(spec, ALL);
        QuickEditor e = new QuickEditor(cat, d, d);
        int at = e.layout().indexOf("sound");
        assertWithMessage("move: right after the next tile")
                .that(e.move("sound", Arrow.RIGHT) == EditResult.DONE && e.layout().indexOf("sound") == at + 1 && e.layout().indexOf("focus") == at).isTrue();
        assertWithMessage("move: left back").that(e.move("sound", Arrow.LEFT) == EditResult.DONE && e.layout().sameMenu(d)).isTrue();
        assertWithMessage("move: up into the row above")
                .that(e.move("sound", Arrow.UP) == EditResult.DONE && QuickPacker.pack(e.layout()).lineOf("sound") == 0).isTrue();
        assertWithMessage("move: down again")
                .that(e.move("sound", Arrow.DOWN) == EditResult.DONE && QuickPacker.pack(e.layout()).lineOf("sound") == 1).isTrue();
        QuickEditor w = new QuickEditor(cat, d, d);
        String firstWide = null, secondWide = null;
        for (QuickPacker.Line ln : QuickPacker.pack(d).lines) {
            for (Placement p : ln.cells) {
                if (p.as != Presentation.WIDE) continue;
                if (firstWide == null) firstWide = p.id;
                else if (secondWide == null && QuickPacker.pack(d).lineOf(p.id) == QuickPacker.pack(d).lineOf(firstWide) + 1) secondWide = p.id;
            }
        }
        if (secondWide != null) {
            int lines = QuickPacker.pack(d).lines.size();
            assertWithMessage("move: a wide tile up swaps with the wide tile above, no hole")
                    .that(w.move(secondWide, Arrow.UP) == EditResult.DONE && QuickPacker.pack(w.layout()).lineOf(secondWide) == 0
                            && QuickPacker.pack(w.layout()).lineOf(firstWide) == 1 && QuickPacker.pack(w.layout()).lines.size() == lines).isTrue();
        }
        QuickEditor r = new QuickEditor(cat, d, d);
        assertWithMessage("move: a circle only among circles")
                .that(r.move("general", Arrow.LEFT) == EditResult.DONE && r.layout().indexOf("general") < r.layout().indexOf("edit")
                        && r.move("general", Arrow.UP) == EditResult.SAME).isTrue();
        assertWithMessage("move: the first circle stays first").that(r.move("general", Arrow.LEFT)).isEqualTo(EditResult.SAME);
        QuickEditor back = new QuickEditor(cat, d, r.layout());
        back.reset();
        assertWithMessage("reset: back to the default, the stored value goes")
                .that(back.changed() && back.wasReset() && back.toStore(r.layout()) == null && back.layout().sameMenu(d)).isTrue();
        QuickEditor again = new QuickEditor(cat, d, r.layout());
        again.reset();
        again.remove("eye");
        assertWithMessage("reset then a change: stored again").that(again.toStore(null) != null && !again.toStore(null).has("eye")).isTrue();
        QuickEditor taken = new QuickEditor(cat, d, r.layout());
        taken.reset();
        QuickLayout reset = taken.layout();
        taken.add("theme");
        taken.restore(reset);
        assertWithMessage("reset, then an item added and taken back: still a reset").that(taken.wasReset() && taken.toStore(r.layout()) == null).isTrue();
        QuickEditor none = new QuickEditor(cat, d, d);
        assertWithMessage("no change: nothing to store").that(none.changed()).isFalse();
    }

    @Test void whatTheEditorOffers() {
        QuickCatalog z = Catalogs.of(z9x, ALL), x = Catalogs.of(x50, ALL);
        assertWithMessage("catalogue: the iris only where the profile has it").that(x.has("picture.iris") && !z.has("picture.iris")).isTrue();
        assertWithMessage("catalogue: the volume on every model, never in the default")
                .that(z.has("sound.volume") && x.has("sound.volume") && !QuickDefaults.of(z9x, ALL).has("sound.volume")
                        && z.get("sound.volume").group.equals("sound")).isTrue();
        assertWithMessage("catalogue: mirroring only with its receiver").that(Catalogs.of(z9x, id -> !"mirroring".equals(id)).has("mirroring")).isFalse();
        assertWithMessage("catalogue: the picture sliders of the profile")
                .that(z.has("picture.pq.contrast") && z.get("picture.pq.contrast").kind == ItemKind.SLIDER).isTrue();
        assertWithMessage("catalogue: the pencil and All settings are pinned").that(z.get("edit").pinned() && z.get("general").pinned()).isTrue();
        assertWithMessage("catalogue: the light level is a slider under Picture")
                .that(z.get("lamp").kind == ItemKind.SLIDER && z.get("lamp").group.equals("picture")).isTrue();
        assertWithMessage("catalogue: eye protection is a choice under General")
                .that(z.get("eye").kind == ItemKind.CHOICE && z.get("eye").group.equals("general")).isTrue();
    }

    /** MEMC and dynamic black as tiles, the model rules, the stored value across models, the search. */
    @Test void aSettingAsATileAndOnAModelWithoutIt() {
        QuickCatalog z = Catalogs.of(z9x, ALL), x = Catalogs.of(x50, ALL);
        assertWithMessage("any setting: MEMC is a choice of Picture on Z9X and X50")
                .that(z.get("picture.memc") != null && z.get("picture.memc").kind == ItemKind.CHOICE && "picture".equals(z.get("picture.memc").section)
                        && x.get("picture.memc") != null && "picture".equals(x.get("picture.memc").group)).isTrue();
        assertWithMessage("any setting: dynamic black is a switch of Picture on X50")
                .that(x.get("picture.dynamic_black") != null && x.get("picture.dynamic_black").kind == ItemKind.TOGGLE
                        && "picture".equals(x.get("picture.dynamic_black").section)).isTrue();
        assertWithMessage("any setting: dynamic black on Z9X too (a row of its professional settings), but not the X50 page of it")
                .that(z.has("picture.dynamic_black") && !z.has("picture.db_page.switch")).isTrue();
        assertWithMessage("any setting: the X50 dynamic black page and its rows")
                .that(x.has("picture.db_page") && x.has("picture.db_page.switch") && x.get("picture.db_page.switch").section.equals("picture")).isTrue();
        assertWithMessage("any setting: a slider row of a page (white balance)")
                .that(!x.has("picture.wb2.red_gain") || x.get("picture.wb2.red_gain").kind == ItemKind.SLIDER).isTrue();
        MenuProfile noMemc = MenuProfile.parse(MenuOfModelsTest.without(Model.of("g0111").json, "picture.memc"));
        assertWithMessage("any setting: the profile without MEMC parses " + noMemc.problems()).that(noMemc.ok()).isTrue();
        QuickCatalog n = Catalogs.of(MenuSpec.of(noMemc), ALL);
        assertWithMessage("any setting: a model without MEMC does not offer it").that(!n.has("picture.memc") && n.has("picture.dynamic_black")).isTrue();
        assertWithMessage("any setting: MEMC only while the menu has its row now")
                .that(Catalogs.of(x50, ALL, id -> !"picture.memc".equals(id)).has("picture.memc")).isFalse();
        QuickLayout d = QuickDefaults.of(x50, ALL);
        QuickEditor full = new QuickEditor(x, d, d);
        EditResult fr = full.add("picture.memc");
        assertWithMessage("any setting: a card with no room refuses MEMC with the note (CONTRACT 22), no tile goes (" + fr + ")")
                .that(fr == EditResult.DONE || fr == EditResult.FULL && full.layout().sameMenu(d)).isTrue();
        QuickEditor e = new QuickEditor(x, d, topOnly(d));
        assertWithMessage("any setting: MEMC added").that(e.add("picture.memc") == EditResult.DONE && e.layout().has("picture.memc")).isTrue();
        assertWithMessage("any setting: dynamic black added").that(e.add("picture.dynamic_black")).isEqualTo(EditResult.DONE);
        assertWithMessage("any setting: a row of the dynamic black page added").that(e.add("picture.db_page.switch")).isEqualTo(EditResult.DONE);
        QuickLayout stored = e.toStore(null);
        QuickLayout back = QuickLayoutJson.reconcile(QuickLayoutJson.parse(QuickLayoutJson.write(stored)), x, d);
        assertWithMessage("any setting: order and looks survive the stored value (the settings backup holds it)")
                .that(back.has("picture.memc") && back.has("picture.dynamic_black")
                        && back.indexOf("picture.memc") < back.indexOf("picture.dynamic_black") && back.sameMenu(stored)).isTrue();
        QuickLayout onZ = QuickLayoutJson.reconcile(QuickLayoutJson.parse(QuickLayoutJson.write(stored)), z,
                QuickDefaults.of(z9x, ALL));
        assertWithMessage("any setting: an X50 menu restored on Z9X keeps MEMC and dynamic black, drops the row that Z9X has not")
                .that(onZ.has("picture.memc") && onZ.has("picture.dynamic_black") && !onZ.has("picture.db_page.switch")).isTrue();
        QuickLayout onN = QuickLayoutJson.reconcile(QuickLayoutJson.parse(QuickLayoutJson.write(stored)), n, d);
        assertWithMessage("any setting: on a model without MEMC the stored tile is dropped")
                .that(!onN.has("picture.memc") && onN.has("picture.dynamic_black")).isTrue();
        assertWithMessage("any setting: remove").that(e.remove("picture.memc") == EditResult.DONE && !e.layout().has("picture.memc")).isTrue();
    }

    @Test void theSearchFindsAPartOfAName() {
        QuickCatalog x = Catalogs.of(x50, ALL);
        assertWithMessage("search: case and yo ignored").that(QuickCatalog.matches("Динамический чёрный", "ЧЕРН") && QuickCatalog.matches("MEMC", "memc")).isTrue();
        assertWithMessage("search: every word")
                .that(QuickCatalog.matches("Dynamic black", "dyn bla") && !QuickCatalog.matches("Dynamic black", "dyn white")).isTrue();
        assertWithMessage("search: empty finds nothing").that(!QuickCatalog.matches("MEMC", " ") && !QuickCatalog.matches(null, "m")).isTrue();
        List<QuickItem> found = x.find("memc", id -> id.equals("picture.memc") ? "Motion smoothing" : "x");
        assertWithMessage("search: the menu's own word finds MEMC whatever its name " + found)
                .that(found.size() == 1 && found.get(0).id.equals("picture.memc")).isTrue();
        List<QuickItem> black = x.find("Чёрн", id -> id.equals("picture.dynamic_black") ? "Динамический черный" : "x");
        assertWithMessage("search: a part of the name finds dynamic black " + black)
                .that(black.size() >= 1 && black.get(0).id.equals("picture.dynamic_black")).isTrue();
    }

    @Test void aNewTileGoesBehindTheTilesAndAboveTheSliders() {
        QuickCatalog x = Catalogs.of(x50, ALL);
        QuickLayout d = QuickDefaults.of(x50, ALL);
        QuickEditor at = new QuickEditor(x, d, topOnly(d));
        at.add("picture.pq.contrast");
        at.add("picture.memc");
        assertWithMessage("add: a new tile goes above the sliders").that(at.layout().indexOf("picture.memc") < at.layout().indexOf("picture.pq.contrast")).isTrue();
        QuickEditor after = new QuickEditor(x, d, topOnly(d));
        after.add("picture.pq.contrast");
        after.add("picture.dynamic_black");
        after.add("picture.memc");
        assertWithMessage("add: a new tile goes right after the last tile, still above the sliders")
                .that(after.layout().indexOf("picture.memc") == after.layout().indexOf("picture.dynamic_black") + 1
                        && after.layout().indexOf("picture.memc") < after.layout().indexOf("picture.pq.contrast")).isTrue();
    }

    @Test void theEditorListsTheGroupsOfTheMenu() {
        QuickCatalog x = Catalogs.of(x50, ALL);
        assertWithMessage("editor: the groups in the rail order (General first, option B)")
                .that(x.groups().indexOf("general") == 0 && x.groups().indexOf("keystone") < x.groups().indexOf("picture")).isTrue();
        List<QuickItem> pic = x.group("picture");
        assertWithMessage("editor: MEMC, AI contrast and dynamic black in the list itself, no detour " + pic)
                .that(pic.contains(x.get("picture.memc")) && pic.contains(x.get("picture.ai_contrast")) && pic.contains(x.get("picture.dynamic_black"))).isTrue();
        assertWithMessage("editor: a switch comes as a small tile, a choice as a wide one, a range as a slider row")
                .that(x.get("picture.ai_contrast").preferred() == Presentation.SMALL && x.get("picture.memc").preferred() == Presentation.WIDE
                        && x.get("picture.black_tuning").preferred() == Presentation.SLIDER).isTrue();
    }

    @Test void threeSettingsInPlaceOfTheLastTiles() {
        QuickCatalog x = Catalogs.of(x50, ALL);
        QuickLayout d = QuickDefaults.of(x50, ALL);
        QuickEditor three = new QuickEditor(x, d, d);
        for (String id : new String[]{"game", "mirroring", "eye"}) three.remove(id);
        assertWithMessage("X50: MEMC, dynamic black and AI contrast fit in place of the last tile row")
                .that(three.add("picture.memc") == EditResult.DONE && three.add("picture.dynamic_black") == EditResult.DONE
                        && three.add("picture.ai_contrast") == EditResult.DONE && QuickPacker.pack(three.layout()).fits()).isTrue();
        QuickLayout kept = QuickLayoutJson.reconcile(QuickLayoutJson.parse(QuickLayoutJson.write(three.toStore(null))), x, d);
        assertWithMessage("X50: the three tiles survive the stored value")
                .that(kept.has("picture.memc") && kept.has("picture.dynamic_black") && kept.has("picture.ai_contrast") && kept.sameMenu(three.layout())).isTrue();
        three.reset();
        assertWithMessage("X50: reset gives the default card and stores nothing").that(three.layout().sameMenu(d) && three.toStore(null) == null).isTrue();
    }

    /** The default with only its top row (room for any item on every model; the full card refuses with a note). */
    static QuickLayout topOnly(QuickLayout d) {
        List<Placement> keep = new ArrayList<>();
        for (Placement p : d.items) if (p.as == Presentation.ROUND) keep.add(p);
        return d.with(keep);
    }
}
