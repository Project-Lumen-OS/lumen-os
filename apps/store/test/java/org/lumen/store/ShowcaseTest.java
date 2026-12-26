// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.ModuleRows;

/**
 * The showcase of option A: Shelf (tabs, card order, the state of each card), ShelfFocus (the remote's arrows over the
 * grid and the tabs, the grid scrolling past nine cards), Steps (an install's steps and bar) and Actions (a module's
 * buttons and the menu places they open).
 */
public final class ShowcaseTest {
    static final String KEY = CatalogTest.KEY;

    /** A format 3 entry: id, kind, level, category (null: none named), its English name. */
    static Catalog.Module mod(String id, String kind, String category, String name) throws Exception {
        String cat = category == null ? "" : ", \"category\": \"" + category + "\"";
        String pre = "app".equals(kind) ? ", \"preinstalled\": true" : "";
        String signer = "app".equals(kind) ? CatalogTest.OTHER : KEY;          // an app is never signed by the module key
        String json = "{\"format\": 3, \"serial\": 5, \"modules\": [{\"id\": \"" + id + "\", \"package\": \"org.lumen.module." + id
                + "\", \"kind\": \"" + kind + "\", \"level\": \"optional\"" + pre + ", \"name\": {\"en\": \"" + name + "\"}" + cat
                + ", \"builds\": [{\"version_code\": 3, \"version_name\": \"1.2\", \"url\": \"https://api.lumen-os.net/a.apk\","
                + " \"sha256\": \"" + CatalogTest.SHA + "\", \"size\": 59000, \"signer\": \"" + signer + "\", \"models\": [\"*\"],"
                + " \"min_os\": \"1.0.10-beta32\", \"min_os_code\": 132}]}]}";
        return Catalog.parse(json, KEY).modules.get(0);
    }

    static Access.Offer offer(Catalog.Module m, Access.State st, boolean removable, Access.Kept kept) {
        Catalog.Build b = st == Access.State.INSTALLED || st == Access.State.REFUSED || st == Access.State.HIDDEN ? null : m.builds.get(0);
        return new Access.Offer(m, st, b, removable, kept);
    }

    static Access.Offer offer(String id, String category, Access.State st) throws Exception {
        return offer(mod(id, "module", category, id), st, st == Access.State.INSTALLED || st == Access.State.UPDATE, Access.Kept.NONE);
    }

    static Shelf shelf(List<Access.Offer> offers, Map<String, StoreView.Op> ops) {
        return Shelf.of(offers, StoreView.of(offers, Collections.emptyMap(), ops));
    }

    static List<String> ids(List<Shelf.Card> cards) {
        List<String> out = new ArrayList<>();
        for (Shelf.Card c : cards) out.add(c.module().id);
        return out;
    }

    // ------------------------------------------------------------------ Shelf
    @Test
    public void tabsAreAllUpdatesThenEachCategoryWithCards() throws Exception {
        List<Access.Offer> offers = Arrays.asList(offer("ab", "sound", Access.State.INSTALL),
                offer("cd", "picture", Access.State.UPDATE), offer("ef", null, Access.State.INSTALLED),
                offer("gh", "picture", Access.State.INSTALL), offer("ij", "3d", Access.State.HIDDEN),
                offer("kl", "picture", Access.State.UPDATE));
        Shelf s = shelf(offers, StoreViewTest.NONE);
        assertThat(s.tabs).hasSize(5);
        assertThat(s.tabs.get(0).kind).isEqualTo(Shelf.Tab.Kind.ALL);
        assertThat(s.tabs.get(0).count).isEqualTo(5);                          // the hidden one is not a card
        assertThat(s.tabs.get(1).kind).isEqualTo(Shelf.Tab.Kind.UPDATES);
        assertThat(s.tabs.get(1).count).isEqualTo(2);
        assertThat(s.updates()).isEqualTo(2);
        assertThat(s.tabs.get(2).category).isEqualTo(Catalog.Category.PICTURE);
        assertThat(s.tabs.get(2).count).isEqualTo(3);
        assertThat(s.tabs.get(3).category).isEqualTo(Catalog.Category.SOUND);
        assertThat(s.tabs.get(3).count).isEqualTo(1);
        assertThat(s.tabs.get(4).category).isEqualTo(Catalog.Category.OTHER);   // a module that names none
        // cards: by category, then in catalog order
        assertThat(ids(s.cards)).containsExactly("cd", "gh", "kl", "ab", "ef").inOrder();
        assertThat(ids(s.cards(s.tabs.get(0)))).containsExactly("cd", "gh", "kl", "ab", "ef").inOrder();
        assertThat(ids(s.cards(s.tabs.get(1)))).containsExactly("cd", "kl").inOrder();
        assertThat(ids(s.cards(s.tabs.get(2)))).containsExactly("cd", "gh", "kl").inOrder();
        assertThat(ids(s.cards(s.tabs.get(4)))).containsExactly("ef");
        // no update: no Updates tab; an empty catalog: only All
        Shelf quiet = shelf(Arrays.asList(offer("ab", "sound", Access.State.INSTALL)), StoreViewTest.NONE);
        assertThat(quiet.tabs).hasSize(2);
        assertThat(quiet.tabs.get(1).kind).isEqualTo(Shelf.Tab.Kind.CATEGORY);
        assertThat(quiet.updates()).isEqualTo(0);
        Shelf none = shelf(Collections.emptyList(), StoreViewTest.NONE);
        assertThat(none.tabs).hasSize(1);
        assertThat(none.tabs.get(0).count).isEqualTo(0);
    }

    @Test
    public void aRefreshKeepsTheTab() throws Exception {
        Shelf a = shelf(Arrays.asList(offer("ab", "sound", Access.State.INSTALL), offer("cd", "picture", Access.State.UPDATE)),
                StoreViewTest.NONE);
        Shelf.Tab sound = a.tabs.get(3);
        assertThat(sound.category).isEqualTo(Catalog.Category.SOUND);
        Shelf b = shelf(Arrays.asList(offer("ab", "sound", Access.State.INSTALLED), offer("cd", "picture", Access.State.INSTALLED)),
                StoreViewTest.NONE);
        assertThat(b.find(sound).category).isEqualTo(Catalog.Category.SOUND);   // the same tab, one tab further left
        assertThat(b.find(a.tabs.get(1)).kind).isEqualTo(Shelf.Tab.Kind.ALL);   // the updates went: back to All
        assertThat(b.find(null).kind).isEqualTo(Shelf.Tab.Kind.ALL);
        assertThat(b.card("org.lumen.module.cd").module().id).isEqualTo("cd");
        assertThat(b.card("org.lumen.module.zz")).isNull();
        assertThat(sound.same(b.tabs.get(1))).isFalse();
        assertThat(sound.same(null)).isFalse();
    }

    @Test
    public void everyLineHasItsCardState() throws Exception {
        Catalog.Module air = mod("airplay", "app", null, "AirPlay");
        List<Access.Offer> offers = Arrays.asList(offer("aa", "picture", Access.State.INSTALL),
                offer("bb", "picture", Access.State.INSTALLED), offer("cc", "picture", Access.State.UPDATE),
                offer("dd", "picture", Access.State.NEEDS_OS), offer("ee", "picture", Access.State.REFUSED),
                offer(air, Access.State.INSTALLED, false, Access.Kept.BUILT_IN),
                offer("ff", "picture", Access.State.INSTALL), offer("gg", "picture", Access.State.INSTALL),
                offer("hh", "picture", Access.State.INSTALLED), offer("ii", "picture", Access.State.INSTALL));
        Map<String, StoreView.Op> ops = new HashMap<>();
        ops.put("org.lumen.module.ff", new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, 40));
        ops.put("org.lumen.module.gg", new StoreView.Op(StoreView.Op.Kind.INSTALLING, 0));
        ops.put("org.lumen.module.hh", new StoreView.Op(StoreView.Op.Kind.REMOVING, 0));
        ops.put("org.lumen.module.ii", StoreView.Op.failed(StoreView.Op.Why.CHECK));
        List<Access.Offer> all = new ArrayList<>(offers);
        all.add(offer("jj", "picture", Access.State.NEEDS_CORE));
        all.add(offer("kk", "picture", Access.State.RESTART));
        Shelf s = shelf(all, ops);
        assertThat(s.card("org.lumen.module.jj").state).isEqualTo(Shelf.State.NEEDS_CORE);
        assertThat(s.card("org.lumen.module.kk").state).isEqualTo(Shelf.State.RESTART);
        assertThat(s.updates()).isEqualTo(1);                                  // only an UPDATE waits in the Updates tab
        assertThat(s.card("org.lumen.module.aa").state).isEqualTo(Shelf.State.AVAILABLE);
        assertThat(s.card("org.lumen.module.bb").state).isEqualTo(Shelf.State.INSTALLED);
        assertThat(s.card("org.lumen.module.cc").state).isEqualTo(Shelf.State.UPDATE);
        assertThat(s.card("org.lumen.module.dd").state).isEqualTo(Shelf.State.NEEDS_OS);
        assertThat(s.card("org.lumen.module.ee").state).isEqualTo(Shelf.State.REFUSED);
        assertThat(s.card("org.lumen.module.airplay").state).isEqualTo(Shelf.State.BUILT_IN);
        assertThat(s.card("org.lumen.module.ff").state).isEqualTo(Shelf.State.DOWNLOADING);
        assertThat(s.card("org.lumen.module.gg").state).isEqualTo(Shelf.State.INSTALLING);
        assertThat(s.card("org.lumen.module.hh").state).isEqualTo(Shelf.State.REMOVING);
        assertThat(s.card("org.lumen.module.ii").state).isEqualTo(Shelf.State.FAILED);
        assertThat(s.card("org.lumen.module.ii").item.why).isEqualTo(StoreView.Op.Why.CHECK);
        assertThat(s.card("org.lumen.module.airplay").module().category).isEqualTo(Catalog.Category.SYSTEM);
        assertThat(s.cards.get(s.cards.size() - 1).module().id).isEqualTo("airplay");   // System comes last
        for (Shelf.State st : Shelf.State.values()) {
            boolean running = st == Shelf.State.DOWNLOADING || st == Shelf.State.INSTALLING || st == Shelf.State.REMOVING;
            assertThat(st.running()).isEqualTo(running);
        }
    }

    @Test
    public void betaMarkIsATagNotPartOfTheName() {
        assertThat(Shelf.plainName("Dynamic laser (beta)")).isEqualTo("Dynamic laser");
        assertThat(Shelf.beta("Dynamic laser (beta)")).isTrue();
        assertThat(Shelf.plainName("Динамический лазер (бета)")).isEqualTo("Динамический лазер");
        assertThat(Shelf.beta("Lumen HDR (Beta) ")).isTrue();
        assertThat(Shelf.plainName("ClipGuard")).isEqualTo("ClipGuard");
        assertThat(Shelf.beta("ClipGuard")).isFalse();
        assertThat(Shelf.beta("(beta)")).isFalse();                             // a mark alone is a name
        assertThat(Shelf.plainName("(beta)")).isEqualTo("(beta)");
        assertThat(Shelf.beta("Betamax")).isFalse();
        assertThat(Shelf.beta(null)).isFalse();
        assertThat(Shelf.beta("ClipGuard (FenceMan)")).isFalse();              // a parenthesis that is no beta mark
        assertThat(Shelf.plainName("ClipGuard (FenceMan)")).isEqualTo("ClipGuard (FenceMan)");
        assertThat(Shelf.plainName("Auto 3D (Bild) (beta)")).isEqualTo("Auto 3D (Bild)");
    }

    // ------------------------------------------------------------------ ShelfFocus
    @Test
    public void arrowsMoveAlongTheGrid() {
        // 8 cards: rows [0 1 2] [3 4 5] [6 7]
        assertThat(ShelfFocus.move(0, 8, ShelfFocus.Dir.END)).isEqualTo(1);
        assertThat(ShelfFocus.move(2, 8, ShelfFocus.Dir.END)).isEqualTo(2);     // end of a row: stays
        assertThat(ShelfFocus.move(3, 8, ShelfFocus.Dir.START)).isEqualTo(3);   // start of a row: stays
        assertThat(ShelfFocus.move(4, 8, ShelfFocus.Dir.START)).isEqualTo(3);
        assertThat(ShelfFocus.move(7, 8, ShelfFocus.Dir.END)).isEqualTo(7);     // the last card
        assertThat(ShelfFocus.move(1, 8, ShelfFocus.Dir.DOWN)).isEqualTo(4);
        assertThat(ShelfFocus.move(5, 8, ShelfFocus.Dir.DOWN)).isEqualTo(7);    // over the short last row: its last card
        assertThat(ShelfFocus.move(6, 8, ShelfFocus.Dir.DOWN)).isEqualTo(6);    // the last row: stays
        assertThat(ShelfFocus.move(7, 8, ShelfFocus.Dir.UP)).isEqualTo(4);
        assertThat(ShelfFocus.move(3, 8, ShelfFocus.Dir.UP)).isEqualTo(0);     // the second row's first card: up a row
        assertThat(ShelfFocus.move(2, 8, ShelfFocus.Dir.UP)).isEqualTo(ShelfFocus.TABS);
        assertThat(ShelfFocus.move(0, 0, ShelfFocus.Dir.DOWN)).isEqualTo(ShelfFocus.TABS);   // nothing to focus
        assertThat(ShelfFocus.move(12, 8, ShelfFocus.Dir.UP)).isEqualTo(4);     // a stale index is clamped first
        assertThat(ShelfFocus.move(-1, 8, ShelfFocus.Dir.END)).isEqualTo(1);
        assertThat(ShelfFocus.move(0, 1, ShelfFocus.Dir.END)).isEqualTo(0);
        assertThat(ShelfFocus.move(2, 3, ShelfFocus.Dir.DOWN)).isEqualTo(2);    // one row
    }

    @Test
    public void moreThanNineCardsScrollByRows() {
        assertThat(ShelfFocus.rows(9)).isEqualTo(3);
        assertThat(ShelfFocus.rows(10)).isEqualTo(4);
        assertThat(ShelfFocus.rows(0)).isEqualTo(0);
        assertThat(ShelfFocus.top(8, 0, 9)).isEqualTo(0);                       // nine: never scrolls
        assertThat(ShelfFocus.top(9, 0, 10)).isEqualTo(1);                      // the tenth card: one row down
        assertThat(ShelfFocus.top(6, 1, 10)).isEqualTo(1);                      // its row still shows: unchanged
        assertThat(ShelfFocus.top(2, 1, 10)).isEqualTo(0);                      // back up: the least scroll
        assertThat(ShelfFocus.top(14, 0, 16)).isEqualTo(2);
        assertThat(ShelfFocus.top(15, 0, 16)).isEqualTo(3);
        assertThat(ShelfFocus.top(3, 3, 16)).isEqualTo(1);
        assertThat(ShelfFocus.top(0, 5, 4)).isEqualTo(0);                       // never past the last screen
        assertThat(ShelfFocus.top(10, 3, 12)).isEqualTo(1);                     // a stale scroll: the last full screen
        assertThat(ShelfFocus.top(-1, 0, 4)).isEqualTo(0);
        // walking down the whole grid keeps every focused card on screen
        int top = 0;
        for (int i = 0; i < 20; i = ShelfFocus.move(i, 20, ShelfFocus.Dir.DOWN) == i ? 99 : ShelfFocus.move(i, 20, ShelfFocus.Dir.DOWN)) {
            top = ShelfFocus.top(i, top, 20);
            assertThat(ShelfFocus.row(i)).isAtLeast(top);
            assertThat(ShelfFocus.row(i)).isLessThan(top + ShelfFocus.ROWS);
        }
        assertThat(top).isEqualTo(ShelfFocus.rows(20) - ShelfFocus.ROWS);
    }

    @Test
    public void tabsMoveAlongAndDownEntersTheGrid() {
        assertThat(ShelfFocus.tab(0, 4, ShelfFocus.Dir.START)).isEqualTo(0);
        assertThat(ShelfFocus.tab(0, 4, ShelfFocus.Dir.END)).isEqualTo(1);
        assertThat(ShelfFocus.tab(3, 4, ShelfFocus.Dir.END)).isEqualTo(3);
        assertThat(ShelfFocus.tab(2, 4, ShelfFocus.Dir.START)).isEqualTo(1);
        assertThat(ShelfFocus.tab(2, 4, ShelfFocus.Dir.UP)).isEqualTo(2);
        assertThat(ShelfFocus.tab(2, 4, ShelfFocus.Dir.DOWN)).isEqualTo(2);
        assertThat(ShelfFocus.enter(4, 9)).isEqualTo(4);                        // back to the card left
        assertThat(ShelfFocus.enter(9, 9)).isEqualTo(0);                        // gone: the first
        assertThat(ShelfFocus.enter(-1, 9)).isEqualTo(0);
        assertThat(ShelfFocus.enter(0, 9)).isEqualTo(0);
    }

    // ------------------------------------------------------------------ Steps
    static StoreView.Item item(StoreView.Line line, int percent, StoreView.Op.Why why) throws Exception {
        return new StoreView.Item(offer("aa", "picture", Access.State.INSTALL), line, "1.2", percent, why);
    }

    @Test
    public void installStepsFollowTheOperation() throws Exception {
        StoreView.Item dl = item(StoreView.Line.DOWNLOADING, 50, StoreView.Op.Why.NONE);
        assertThat(Steps.now(dl)).isEqualTo(Steps.Step.DOWNLOAD);
        assertThat(Steps.number(Steps.now(dl))).isEqualTo(1);
        assertThat(Steps.progress(dl)).isWithin(1e-6f).of(0.275f);
        assertThat(Steps.progress(item(StoreView.Line.DOWNLOADING, 100, StoreView.Op.Why.NONE))).isWithin(1e-6f).of(0.55f);
        assertThat(Steps.progress(item(StoreView.Line.DOWNLOADING, 0, StoreView.Op.Why.NONE))).isWithin(1e-6f).of(0f);
        StoreView.Item in = item(StoreView.Line.INSTALLING, 0, StoreView.Op.Why.NONE);
        assertThat(Steps.now(in)).isEqualTo(Steps.Step.INSTALL);
        assertThat(Steps.number(Steps.now(in))).isEqualTo(3);
        assertThat(Steps.progress(in)).isWithin(1e-6f).of(Steps.INSTALLING);
        assertThat(Steps.mark(Steps.Step.DOWNLOAD, Steps.Step.INSTALL, false)).isEqualTo(Steps.Mark.DONE);
        assertThat(Steps.mark(Steps.Step.CHECK, Steps.Step.INSTALL, false)).isEqualTo(Steps.Mark.DONE);
        assertThat(Steps.mark(Steps.Step.INSTALL, Steps.Step.INSTALL, false)).isEqualTo(Steps.Mark.NOW);
        assertThat(Steps.mark(Steps.Step.ROW, Steps.Step.INSTALL, false)).isEqualTo(Steps.Mark.WAITING);
        assertThat(Steps.mark(Steps.Step.ROW, null, false)).isEqualTo(Steps.Mark.WAITING);
        assertThat(Steps.COUNT).isEqualTo(4);
        for (StoreView.Line l : new StoreView.Line[] {StoreView.Line.INSTALLED, StoreView.Line.AVAILABLE, StoreView.Line.REMOVING,
                StoreView.Line.UPDATE, StoreView.Line.NEEDS_OS}) {
            assertThat(Steps.now(item(l, 0, StoreView.Op.Why.NONE))).isNull();
            assertThat(Steps.progress(item(l, 0, StoreView.Op.Why.NONE))).isEqualTo(0f);
        }
    }

    @Test
    public void aFailureStopsAtItsStep() throws Exception {
        assertThat(Steps.now(item(StoreView.Line.FAILED, 0, StoreView.Op.Why.DOWNLOAD))).isEqualTo(Steps.Step.DOWNLOAD);
        StoreView.Item check = item(StoreView.Line.FAILED, 0, StoreView.Op.Why.CHECK);
        assertThat(Steps.now(check)).isEqualTo(Steps.Step.CHECK);
        assertThat(Steps.progress(check)).isWithin(1e-6f).of(0.55f);
        assertThat(Steps.mark(Steps.Step.CHECK, Steps.Step.CHECK, true)).isEqualTo(Steps.Mark.FAILED);
        assertThat(Steps.mark(Steps.Step.DOWNLOAD, Steps.Step.CHECK, true)).isEqualTo(Steps.Mark.DONE);
        assertThat(Steps.mark(Steps.Step.INSTALL, Steps.Step.CHECK, true)).isEqualTo(Steps.Mark.WAITING);
        StoreView.Item install = item(StoreView.Line.FAILED, 0, StoreView.Op.Why.INSTALL);
        assertThat(Steps.now(install)).isEqualTo(Steps.Step.INSTALL);
        assertThat(Steps.progress(install)).isWithin(1e-6f).of(0.6f);
        assertThat(Steps.now(item(StoreView.Line.FAILED, 0, StoreView.Op.Why.REMOVE))).isNull();
        assertThat(Steps.now(item(StoreView.Line.FAILED, 0, StoreView.Op.Why.NONE))).isNull();
    }

    // ------------------------------------------------------------------ Actions
    static final String ROWS = "row\tpicture\tblack_frame\ttoggle\tlumen_m_black_frame\nsummary\tblack_frame\tlumen_qpd_tip_black_frame\n"
            + "default\tblack_frame\ton\npin\tblack_frame\tquick\tkeys\nrun\tblack_frame\n";

    static StoreView.Item listed(Access.Offer o, Map<String, StoreView.Op> ops) {
        StoreView v = StoreView.of(Collections.singletonList(o), Collections.singletonMap(o.module.pkg, "1.1"), ops);
        return (v.installed.isEmpty() ? v.available : v.installed).get(0);
    }

    @Test
    public void buttonsOfAModulesPage() throws Exception {
        Actions.Facts rows = Actions.Facts.of(ModuleRows.parse(ROWS), false);
        assertThat(rows.opens).isTrue();
        assertThat(rows.quick).isTrue();
        assertThat(rows.keys).isTrue();
        Actions.Facts quickOnly = Actions.Facts.of(ModuleRows.parse("row\tpicture\tcg\tscreen\tclipguard_row\t.SettingsActivity\n"
                + "pin\tcg\tquick\n"), false);
        assertThat(quickOnly.quick).isTrue();
        assertThat(quickOnly.keys).isFalse();
        Actions.Facts app = Actions.Facts.of(ModuleRows.none(), true);
        assertThat(app.opens).isTrue();
        assertThat(app.quick || app.keys).isFalse();
        assertThat(Actions.Facts.of(ModuleRows.none(), false).opens).isFalse();

        Access.Offer avail = offer("aa", "picture", Access.State.INSTALL);
        assertThat(Actions.of(listed(avail, StoreViewTest.NONE), Actions.Facts.NONE)).containsExactly(Actions.Action.INSTALL);
        Access.Offer upd = offer("bb", "picture", Access.State.UPDATE);
        assertThat(Actions.of(listed(upd, StoreViewTest.NONE), rows)).containsExactly(Actions.Action.UPDATE, Actions.Action.OPEN,
                Actions.Action.PIN_QUICK, Actions.Action.PIN_KEY, Actions.Action.REMOVE).inOrder();
        Access.Offer inst = offer("cc", "picture", Access.State.INSTALLED);
        assertThat(Actions.of(listed(inst, StoreViewTest.NONE), quickOnly)).containsExactly(Actions.Action.OPEN,
                Actions.Action.PIN_QUICK, Actions.Action.REMOVE).inOrder();
        Access.Offer air = offer(mod("airplay", "app", null, "AirPlay"), Access.State.INSTALLED, false, Access.Kept.BUILT_IN);
        assertThat(Actions.of(listed(air, StoreViewTest.NONE), app)).containsExactly(Actions.Action.OPEN);
        assertThat(Actions.of(listed(air, StoreViewTest.NONE), Actions.Facts.NONE)).containsExactly(Actions.Action.BACK);
        Access.Offer needs = offer("dd", "picture", Access.State.NEEDS_OS);
        assertThat(Actions.of(listed(needs, StoreViewTest.NONE), Actions.Facts.NONE)).containsExactly(Actions.Action.BACK);
        Access.Offer refused = offer(mod("ee", "module", "picture", "ee"), Access.State.REFUSED, true, Access.Kept.NONE);
        assertThat(Actions.of(listed(refused, StoreViewTest.NONE), rows)).containsExactly(Actions.Action.BACK);
        // a build that needs a newer Lumen Core offers that update first; a staged Core update is installed
        Access.Offer core = offer("ff", "picture", Access.State.NEEDS_CORE);
        assertThat(Actions.of(listed(core, StoreViewTest.NONE), Actions.Facts.NONE)).containsExactly(Actions.Action.UPDATE_CORE);
        Access.Offer staged = offer(mod("gg", "module", "picture", "gg"), Access.State.RESTART, false, Access.Kept.NONE);
        assertThat(Actions.of(listed(staged, StoreViewTest.NONE), rows)).containsExactly(Actions.Action.RESTART, Actions.Action.OPEN,
                Actions.Action.PIN_QUICK, Actions.Action.PIN_KEY).inOrder();
        assertThat(Actions.of(listed(staged, StoreViewTest.NONE), Actions.Facts.NONE)).containsExactly(Actions.Action.RESTART);
        // the page of an update names the installed version too
        assertThat(listed(upd, StoreViewTest.NONE).have).isEqualTo("1.1");
        assertThat(listed(upd, StoreViewTest.NONE).version).isEqualTo("1.2");
        assertThat(listed(inst, StoreViewTest.NONE).have).isEqualTo("1.1");
        assertThat(listed(avail, StoreViewTest.NONE).have).isEmpty();
        // a running operation: only Back; a failed install offers it again
        Map<String, StoreView.Op> ops = new HashMap<>();
        ops.put("org.lumen.module.aa", new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, 10));
        ops.put("org.lumen.module.bb", new StoreView.Op(StoreView.Op.Kind.INSTALLING, 0));
        ops.put("org.lumen.module.cc", new StoreView.Op(StoreView.Op.Kind.REMOVING, 0));
        assertThat(Actions.of(listed(avail, ops), rows)).containsExactly(Actions.Action.BACK, Actions.Action.CANCEL).inOrder();
        assertThat(Actions.of(listed(upd, ops), rows)).containsExactly(Actions.Action.BACK);
        assertThat(Actions.of(listed(inst, ops), rows)).containsExactly(Actions.Action.BACK);
        Map<String, StoreView.Op> failed = Collections.singletonMap("org.lumen.module.aa", StoreView.Op.failed(StoreView.Op.Why.DOWNLOAD));
        assertThat(Actions.of(listed(avail, failed), Actions.Facts.NONE)).containsExactly(Actions.Action.INSTALL);
    }

    @Test
    public void menuPlacesOfTheButtons() throws Exception {
        assertThat(Actions.page("picture")).isEqualTo("page:picture");
        assertThat(Actions.page(null)).isNull();
        // the pin buttons name the module's row itself: the projector app adds it to the quick menu or waits for the key
        ModuleRows dl = ModuleRows.parse("row\tpicture\tdynamic_light\tchoice\tlumen_m_dynamic_light\toff=a\tbalanced=b\n"
                + "pin\tdynamic_light\tquick\tkeys\n");
        assertThat(Actions.pin(Actions.Action.PIN_QUICK, "org.lumen.module.dynamiclight", dl))
                .isEqualTo("pin:quick:org.lumen.module.dynamiclight/dynamic_light");
        assertThat(Actions.pin(Actions.Action.PIN_KEY, "org.lumen.module.dynamiclight", dl))
                .isEqualTo("pin:keys:org.lumen.module.dynamiclight/dynamic_light");
        ModuleRows quickOnly = ModuleRows.parse("row\tpicture\tcg\tscreen\tclipguard_row\t.SettingsActivity\n"
                + "row\tpicture\tcg2\ttoggle\tclipguard_row2\n" + "pin\tcg2\tquick\n");
        assertThat(Actions.pin(Actions.Action.PIN_QUICK, "org.lumen.module.clipguard", quickOnly))
                .isEqualTo("pin:quick:org.lumen.module.clipguard/cg2");
        // no row allows the place: as before (the card, the remote keys row)
        assertThat(Actions.pin(Actions.Action.PIN_KEY, "org.lumen.module.clipguard", quickOnly)).isEqualTo("row:settings.remote_keys");
        assertThat(Actions.pin(Actions.Action.PIN_QUICK, "x", ModuleRows.none())).isNull();
        assertThat(Actions.pin(Actions.Action.PIN_KEY, "x", null)).isEqualTo("row:settings.remote_keys");
        assertThat(Actions.pin(Actions.Action.OPEN, "x", dl)).isNull();
    }

    @Test
    public void failedOperationsSayWhere() {
        assertThat(StoreView.Op.failed(StoreView.Op.Why.INSTALL).why).isEqualTo(StoreView.Op.Why.INSTALL);
        assertThat(StoreView.Op.failed(StoreView.Op.Why.INSTALL).kind).isEqualTo(StoreView.Op.Kind.FAILED);
        assertThat(new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, 3, StoreView.Op.Why.CHECK).why).isEqualTo(StoreView.Op.Why.NONE);
        assertThat(new StoreView.Op(StoreView.Op.Kind.FAILED, 0).why).isEqualTo(StoreView.Op.Why.NONE);
        Map<String, StoreView.Op> ops = Collections.singletonMap("org.lumen.module.aa", StoreView.Op.failed(StoreView.Op.Why.REMOVE));
        try {
            assertThat(listed(offer("aa", "picture", Access.State.INSTALLED), ops).why).isEqualTo(StoreView.Op.Why.REMOVE);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
