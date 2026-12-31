// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;
import android.view.View;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.quick.Density;
import org.lumen.menu.quick.EditResult;
import org.lumen.menu.quick.Placement;
import org.lumen.menu.quick.Presentation;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickDefaults;
import org.lumen.menu.quick.QuickItem;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.menu.quick.QuickLayoutJson;
import org.lumen.menu.quick.QuickPacker;
import org.lumen.menu.quick.QuickPin;
import org.lumen.menu.quick.QuickStore;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.Page;
import org.lumen.ui.Newest;
import org.lumen.ui.Palette;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The card of the quick menu: its tiles and sliders in the order the user gave them with the pencil, and the editor behind the
 * pencil. What a tile is, says and does it asks the {@link QuickSource} that has it.
 */
final class QuickCard implements QuickSource.Card {
    private static final String TAG = MenuController.TAG;
    /** A held OK opens the editor when it lasts as long as on a tile of Lumen Home: the first repeat comes earlier, and an OK that is only slow stays an OK. */
    private static final long EDIT_HOLD_MS = 600;
    /** A row of the Lumen Store waits this long at most for what the sources have: an HDMI app that hangs does not keep it away. */
    private static final long PIN_WAIT_MS = 1_500;

    private final MenuController menu;
    private final Context app;
    private final MenuSpec spec;
    final QuickCardView card;
    /** The first page of every window of the menu: the card. */
    final Page root;
    private final QuickStore store;
    private final QuickSources sources;
    private String json;
    private QuickCatalog catalog;
    private QuickLayout defaults, stored, shown;
    /** Tiles by id and look ("id|kind"), so a look change in the editor keeps each look's view. */
    private final Map<String, CardTile> tileViews = new HashMap<>();
    private CardSliderRow lamp;
    private Boolean lastBoost;

    QuickCard(MenuController menu) {
        this.menu = menu;
        this.app = menu.app;
        this.spec = menu.spec;
        store = new SecureQuickStore(app);
        sources = new QuickSources(menu, this);
        card = new QuickCardView(app);
        root = new Page(menu.s(R.string.lumen_m_panel_title));
        root.setOnShown(() -> { menu.refresh(); menu.window.live(null); });
    }

    /** The sliders that every model with the feature has: the light level, the iris under it. The bar shows the light level also without its place on the card. */
    void build() {
        sources.catalog();
        for (MenuSpec.Tile t : spec.sliders) {
            CardSliderRow r = slider(t.id);
            if (t.feature == FeatureId.LAMP) lamp = r;
        }
        load();
    }

    /** The light slider of the card, null on a model without one. */
    CardSliderRow lamp() { return lamp; }

    // ================================================================== the user's quick menu

    /**
     * The quick menu to show: the stored one (Settings.Secure lumen_quick_menu of the current user) repaired for this
     * projector now, or the card of the model when nothing is stored (QuickDefaults: the card MenuSpec gives, the pencil beside
     * the gear). Read again at every open, so another user's or a reset menu shows at once.
     */
    void load() {
        read();
        look(false);
    }

    private void read() {
        json = store.load();
        stored = QuickLayoutJson.parse(json);
        arrange();
    }

    /** What is stored with the items that there are now. */
    private void arrange() {
        catalog = sources.catalog();
        defaults = QuickDefaults.of(spec, catalog::has);
        shown = QuickLayoutJson.reconcile(stored, catalog, defaults);
        tileViews.values().removeIf(t -> !catalog.has(t.key));
        show(shown);
    }

    /** The sources ask again for what stands on the card, or for everything while the editor lists it. */
    private void look(boolean every) {
        Set<String> ids = new HashSet<>();
        for (Placement p : (stored != null ? stored : shown).items) ids.add(p.id);
        sources.look(ids, every);
    }

    /** A window opens: another user's quick menu, or one that was reset, shows at once. */
    void loadChanged() { if (edit == null && !Objects.equals(store.load(), json)) load(); }

    /** The card came on screen, or went. */
    void live(boolean on) {
        if (on && edit == null) look(false);
        sources.watch(on);
    }

    @Override public void replaced() {
        if (edit != null) {
            catalog = sources.catalog();
            edit.offer(catalog);
            return;
        }
        keepFocus(this::arrange);
    }

    /** {@code change} may put other views on the card. */
    private void keepFocus(Runnable change) {
        boolean focused = card.findFocus() != null;
        change.run();
        if (focused) card.focusRemembered();
    }

    @Override public void changed() { faces(menu.now()); }

    /** Draws {@code l} on the card: one view per item in its look (a tile per look, each slider once). */
    private void show(QuickLayout l) {
        Map<String, View> views = new HashMap<>();
        boolean list = l.density == Density.LIST;
        // a slider the user added: every slider says its name
        boolean named = list || l.items.stream().anyMatch(p -> p.as == Presentation.SLIDER && !spec.ownSlider(p.id));
        for (Placement p : l.items) {
            View v = p.as == Presentation.SLIDER ? named(p.id, named) : tile(p.id, kind(p, list), list);
            if (v != null) views.put(p.id, v);
        }
        card.setContent(QuickPacker.pack(l), views);
        show(menu.now());
    }

    private CardSliderRow slider(String id) {
        QuickSource s = sources.of(id);
        return s == null ? null : s.slider(id);
    }

    private CardSliderRow named(String id, boolean named) {
        CardSliderRow r = slider(id);
        if (r != null) r.setNamed(named || !spec.hasTile(id));     // the model's own sliders show no name
        return r;
    }

    /** The footer has All settings as a row and the pencil as a circle. */
    private static CardTile.Kind kind(Placement pl, boolean list) {
        boolean footer = pl.as == Presentation.FOOTER;
        if (pl.as == Presentation.ROUND || footer && QuickCatalog.EDIT.equals(pl.id)) return CardTile.Kind.ROUND;
        if (footer || list) return CardTile.Kind.LIST;
        return pl.as == Presentation.WIDE ? CardTile.Kind.WIDE : CardTile.Kind.SMALL;
    }

    /** The view of the item in that look; one whose source has nothing for it any more keeps what it had. */
    private CardTile tile(String id, CardTile.Kind kind, boolean list) {
        CardTile t = tileViews.computeIfAbsent(id + "|" + kind, k -> new CardTile(app, id, kind, () -> menu.window.onTile(id)));
        QuickSource s = sources.of(id);
        if (s == null) return t;
        t.is(s.title(id), icon(id));
        t.setChevron(list && kind == CardTile.Kind.LIST && s.leads(id));
        Runnable held = s.held(id);
        if (held == null && !catalog.get(id).pinned()) t.setOnLongOk(() -> menu.window.editTile(id), EDIT_HOLD_MS);
        else t.setOnLongOk(held, 0);
        return t;
    }

    /** Its own, else that of the setting or the section it is, else of the page of All settings that it stands on. */
    TileIcon icon(String id) {
        QuickSource s = sources.of(id);
        TileIcon own = s == null ? null : s.icon(id);
        if (own != null) return own;
        int res = MenuLabels.icon(id);
        QuickItem it = catalog.get(id);
        return TileIcon.of(res == 0 && it != null && it.section != null ? MenuLabels.icon(it.section) : res);
    }

    private CharSequence title(String id) {
        QuickSource s = sources.of(id);
        return s == null ? "" : s.title(id);
    }

    /** OK on the tile {@code id}. */
    void press(String id) {
        QuickSource s = sources.of(id);
        if (s != null) s.press(id);
        changed();
    }

    /** What opens beside the card for {@code id} (RIGHT on the last tile of a row), null: nothing. */
    Runnable panel(String id) {
        QuickSource s = sources.of(id);
        return s == null ? null : s.panel(id);
    }

    // ================================================================== what the tiles say

    /** The values of {@code st} on every tile. The sliders are rows (RowBinder). */
    void show(MenuState st) {
        faces(st);
        Boolean boost = st == null || lamp == null || !menu.has(FeatureId.BOOST) ? null : st.on(FeatureId.BOOST);
        if (MenuLayout.boostNoticeDue(lastBoost, boost)) menu.host.note(menu.s(R.string.lumen_m_panel_boost), menu.s(R.string.lumen_qpd_boost_note));
        if (boost != null) lastBoost = boost;
    }

    private void faces(MenuState st) {
        for (CardTile t : card.tiles()) {
            QuickSource s = sources.of(t.key);
            if (s != null) t.show(s.now(t.key, st));
        }
    }

    /** The colours of {@code p} on the card; false when they are there already. */
    boolean restyle(Palette p) {
        if (!MenuStyle.theme(!p.dark)) return false;
        card.retheme();
        return true;
    }

    // ================================================================== the pencil

    private QuickEditMode edit;
    /**
     * The menu window the pencil editor lives in (its sheet beside that window's card). The editor ends with that
     * window: when it closes, and before another window replaces it: the brightness key and then
     * the settings key put a new card on screen while the editor's window is still on its way out, whose close would never
     * reach the editor, and every tile's OK would go to an editor that is not there.
     */
    private MenuView editPanel;

    /** The editor beside the card (the card is its live preview); {@code start} says what it begins with. */
    void edit(MenuView in, Consumer<QuickEditMode> start) {
        read();
        editPanel = in;
        edit = new QuickEditMode(app, editHost, catalog, defaults, shown, stored);
        start.accept(edit);
    }

    /** The editor that shows in {@code in} (its sheet beside the card) and takes OK itself, else null. */
    QuickEditMode editor(MenuView in) { return edit != null && in != null && in == editPanel && in.hasSide() ? edit : null; }

    /**
     * {@code in} closes, or another window replaces it: the editor in it ends as Готово does (a move is given back, the rest
     * stored when changed), also when its close fails: the editor never outlives its window.
     */
    void endEditor(MenuView in) {
        QuickEditMode e = editPanel == in ? edit : null;
        if (e == null) return;
        MenuController.safe("editor close", e::close);
        if (edit != e) return;
        edit = null;
        editPanel = null;
        load();
    }

    private final QuickEditMode.Host editHost = new QuickEditMode.Host() {
        @Override public void preview(QuickLayout l) { show(l); }
        @Override public QuickCardView card() { return card; }
        @Override public MenuView panel() { return editPanel; }
        @Override public CharSequence title(String id) { return QuickCard.this.title(id); }
        @Override public TileIcon icon(String id) { return QuickCard.this.icon(id); }
        @Override public CharSequence groupTitle(String g) { return menu.s(MenuLabels.group(g)); }
        @Override public void toast(int res) { menu.host.toast(res); }
        @Override public void listed() { look(true); }
        @Override public boolean search(String now, Consumer<String> then) { return QuickSearch.open(app, now, then); }
        @Override public void done(boolean save, QuickLayout value, String focus) {
            MenuView own = editPanel;
            edit = null;
            editPanel = null;
            if (save && !(value == null ? store.clear() : store.save(QuickLayoutJson.write(value)))) {
                menu.host.toast(R.string.lumen_m_toast_failed);
            }
            load();
            card.remember(focus);
            if (own != null && menu.window.holds(own)) card.focusRemembered();
        }
    };

    private final Newest pins = new Newest();

    /**
     * The Lumen Store's "To the quick menu" (MenuRequest.PIN_QUICK): the card opens, and the module row joins the user's quick menu as the
     * pencil adds it (QuickPin, where the card has room), the menu is stored and the card shows it; on a full card the editor asks which
     * tile it replaces, a row already there just shows the card. The store is read fresh, as every open does. First the sources have to say what
     * they have: the place of an app that is not read yet looks free.
     */
    void pin(String key) {
        menu.show(null);
        Consumer<String> once = pins.only(this::pinNow);
        sources.settled(() -> once.accept(key));
        Ui.main().postDelayed(() -> once.accept(key), PIN_WAIT_MS);
    }

    private void pinNow(String key) {
        pins.drop();
        QuickCatalog now = sources.catalog();
        QuickPin.Out out = QuickPin.add(now, QuickDefaults.of(spec, now::has), QuickLayoutJson.parse(store.load()), key);
        Log.i(TAG, "pin " + key + " to the quick menu: " + out.result);
        if (out.store != null && !store.save(QuickLayoutJson.write(out.store))) Log.w(TAG, "pin " + key + ": not stored");
        keepFocus(this::loadChanged);
        if (out.result == EditResult.FULL && !menu.window.edit(e -> e.startReplacing(key))) menu.host.toast(R.string.lumen_qe_no_room);
    }
}
