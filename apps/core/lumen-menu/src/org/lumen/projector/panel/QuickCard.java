// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.IrisRule;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.RowForm;
import org.lumen.menu.RowLook;
import org.lumen.menu.Section;
import org.lumen.menu.ThreeDMode;
import org.lumen.menu.quick.Density;
import org.lumen.menu.quick.EditResult;
import org.lumen.menu.quick.ItemKind;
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
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeMode;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The card of the quick menu: its tiles and sliders in the order the user gave them with the pencil, what each of them says
 * (from the values of the store, never from a row), and the editor behind the pencil. What a press of a tile opens is the
 * {@link MenuWindow}'s.
 */
final class QuickCard {
    private static final String TAG = MenuController.TAG;

    private final MenuController menu;
    private final Context app;
    private final MenuSpec spec;
    private final RowBinder rows;
    final QuickCardView card;
    /** The first page of every window of the menu: the card. */
    final Page root;
    private final QuickStore store;
    private String json;
    private QuickCatalog catalog;
    private QuickLayout defaults, stored, shown;
    /** Tiles by id and look ("id|kind"), so a look change in the editor keeps each look's view. */
    private final Map<String, CardTile> tileViews = new HashMap<>();
    private CardSliderRow lamp;
    private Boolean lastBoost;
    /** The eye tile and the state its icon shows; the theme and the 3D mode shown (their motion plays when they change). */
    private CardTile eyeTile, themeTile;
    private boolean eyeOffShown;
    private ThemeMode shownTheme;
    private ThreeDMode shown3d;

    QuickCard(MenuController menu) {
        this.menu = menu;
        this.app = menu.app;
        this.spec = menu.spec;
        this.rows = menu.rows;
        store = new SecureQuickStore(app);
        card = new QuickCardView(app);
        root = new Page(menu.s(R.string.lumen_m_panel_title));
        root.setOnShown(() -> { menu.refresh(); menu.window.live(null); });
    }

    /** The sliders that every model with the feature has: the light level, the iris under it. */
    void build() {
        for (MenuSpec.Tile t : spec.sliders) if (menu.has(t.feature)) slider(t.feature);
        lamp = menu.has(FeatureId.LAMP) && spec.hasTile(FeatureId.LAMP.id) ? slider(FeatureId.LAMP) : null;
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
        catalog = catalog();
        defaults = QuickDefaults.of(spec, this::present);
        json = store.load();
        stored = QuickLayoutJson.parse(json);
        shown = QuickLayoutJson.reconcile(stored, catalog, defaults);
        show(shown);
    }

    /** A window opens: another user's quick menu, or one that was reset, shows at once. */
    void loadChanged() { if (edit == null && !Objects.equals(store.load(), json)) load(); }

    /** The items to choose from have changed. */
    void reload() {
        tileViews.keySet().removeIf(AddOnRows::isKey);          // a module that was replaced may bring another icon
        if (edit == null) load();
    }

    private QuickCatalog catalog() { return QuickCatalog.of(spec, this::present, this::rowPresent, AddOnRows.quickItems()); }

    /**
     * A feature tile exists when the feature is usable, screen mirroring only with its receiver installed, a section
     * tile when its section has rows; the theme button and the gear always.
     */
    private boolean present(String id) {
        if (MenuSpec.GENERAL.equals(id) || MenuSpec.THEME.equals(id) || QuickCatalog.EDIT.equals(id)) return true;
        if (FeatureId.MIRRORING.id.equals(id)) return menu.own.mirroring() != null;
        FeatureId f = FeatureId.of(id);
        return f != null ? menu.has(f.row()) : spec.hasSection(id);          // a picture slider: the picture.pq row
    }

    /** A row of All settings the full menu built for this projector (its page there): it can be a tile. */
    private boolean rowPresent(String id) {
        FeatureId f = FeatureId.of(id);
        return f != null && present(id) && (rows.row(f) != null || rows.form(f) == RowForm.RADIOS);
    }

    /** Draws {@code l} on the card: one view per item in its look (a tile per look, each slider once). */
    private void show(QuickLayout l) {
        Map<String, View> views = new HashMap<>();
        boolean list = l.density == Density.LIST, named = list;
        for (Placement pl : l.items) {                        // a slider the user added: every slider says its name
            if (pl.as == Presentation.SLIDER && spec.sliders.stream().noneMatch(t -> t.id.equals(pl.id))) named = true;
        }
        for (Placement pl : l.items) {
            View v = cell(pl, list, named);
            if (v != null) views.put(pl.id, v);
        }
        card.setContent(QuickPacker.pack(l), views);
        if (list) for (CardTile t : card.tiles()) t.setChevron(t.kind == CardTile.Kind.LIST && opensPanel(t.key));
        show(menu.now());
    }

    /** A list row that opens a panel (a chevron at its end): a section, a mode, All settings, not an action. */
    private boolean opensPanel(String key) {
        if (MenuSpec.GENERAL.equals(key)) return true;
        FeatureId f = FeatureId.of(key);
        return (f == null || f.kind != FeatureKind.ACTION) && hasPanel(key);
    }

    /** Something opens beside the card for {@code key} (RIGHT on the last tile of a row). */
    boolean hasPanel(String key) {
        FeatureId f = FeatureId.of(key);
        if (f == FeatureId.EYE && !eyeHasModes()) return false;       // a switch only: OK is all it does
        if (isItem(key)) return f != null && f.kind != FeatureKind.ACTION && menu.pages.quickPage(f) != null;
        return !MenuSpec.allSettingsOnly(key) && menu.pages.popup(key) != null;
    }

    boolean eyeHasModes() { return rows.form(FeatureId.EYE) == RowForm.MODES; }

    private View cell(Placement pl, boolean list, boolean named) {
        if (pl.as == Presentation.SLIDER) {
            FeatureId f = FeatureId.of(pl.id);
            CardSliderRow r = f == null ? null : slider(f);
            if (r != null) r.setNamed(named || !spec.hasTile(pl.id));     // the model's own sliders show no name
            return r;
        }
        CardTile.Kind kind = kind(pl, list);
        return tileViews.computeIfAbsent(pl.id + "|" + kind, k -> tile(pl.id, kind));
    }

    /** The footer has All settings as a row and the pencil as a circle. */
    private static CardTile.Kind kind(Placement pl, boolean list) {
        boolean footer = pl.as == Presentation.FOOTER;
        if (pl.as == Presentation.ROUND || footer && QuickCatalog.EDIT.equals(pl.id)) return CardTile.Kind.ROUND;
        if (footer || list) return CardTile.Kind.LIST;
        return pl.as == Presentation.WIDE ? CardTile.Kind.WIDE : CardTile.Kind.SMALL;
    }

    /** The slider of {@code f}: the light level, a choice with one step per option (the iris), a number; null: it cannot be one. */
    private CardSliderRow slider(FeatureId f) {
        boolean number = f.kind == FeatureKind.SLIDER;
        if (!number && (!MenuSpec.isSliderTile(f.id) || !menu.has(f))) return null;
        return rows.cardSlider(f, number ? title(f.id) : menu.s(f.title), number ? icon(f.id) : f.icon);
    }

    private CardTile tile(String id, CardTile.Kind kind) {
        CardTile t = new CardTile(app, id, kind, icon(id), title(id), () -> MenuController.safe("tile " + id, () -> menu.window.onTile(id)));
        if (AddOnRows.isKey(id) && AddOnRows.icon(id) != null) t.setIcon(() -> AddOnRows.icon(id));
        if (FeatureId.KEYSTONE_AK_NOW.id.equals(id)) t.setValue(menu.s(R.string.lumen_qpd_autocorrect_value));
        FeatureId f = FeatureId.of(id);
        if (f == FeatureId.EYE && eyeHasModes()) t.setOnLongOk(() -> MenuController.safe("eye popup", () -> menu.window.openPopup(id)));
        if (f != null && rows.form(f) == RowForm.STEPS && isItem(id)) {
            t.setOnLongOk(() -> MenuController.safe("chooser " + id, () -> menu.window.openChooser(id)));
        }
        return t;
    }

    /** The name of a quick menu item (the pencil, a picture slider, a tile, a row, a section). */
    CharSequence title(String id) {
        if (QuickCatalog.EDIT.equals(id)) return menu.s(R.string.lumen_qe_edit);
        if (QuickCatalog.PICTURE_PAGE.equals(id)) return menu.s(R.string.lumen_qpd_picture_more);
        if (MenuSpec.THEME.equals(id)) return menu.s(R.string.lumen_qpd_theme);
        if (AddOnRows.isKey(id)) return AddOnRows.title(id);                 // a Store module's row: its own text
        FeatureId f = FeatureId.of(id);
        if (f != null) return menu.s(f.tile);
        Section s = Section.of(id);
        return s == null ? "" : menu.s(s.tile);
    }

    /** The icon of an item, else that of the page it is a row of by its id, else that of its category in All settings. */
    int icon(String id) {
        if (QuickCatalog.EDIT.equals(id)) return R.drawable.lumen_ic_edit;
        if (QuickCatalog.PICTURE_PAGE.equals(id)) return Section.PICTURE.icon;
        if (MenuSpec.THEME.equals(id)) return MenuLabels.themeIcon(ThemeMode.LIGHT);
        for (String of = id; ; of = of.substring(0, of.lastIndexOf('.'))) {
            int own = ownIcon(of);
            if (own != 0) return own;
            if (of.lastIndexOf('.') <= 0) break;
        }
        QuickItem it = catalog == null ? null : catalog.get(id);
        return it == null || it.section == null ? 0 : ownIcon(it.section);
    }

    private static int ownIcon(String id) {
        FeatureId f = FeatureId.of(id);
        if (f != null && f.icon != 0) return f.icon;
        Section s = Section.of(id);
        return s == null ? 0 : s.icon;
    }

    /** True for an item from the editor's catalogue that is no tile of the model's card (or a slider tile in a tile look). */
    private boolean isItem(String id) {
        if (AddOnRows.isKey(id)) return catalog != null && catalog.has(id);
        FeatureId f = FeatureId.of(id);
        return f != null && (!spec.hasTile(id) || card.tile(id) != null && spec.sliders.stream().anyMatch(t -> t.id.equals(id)));
    }

    /** An item of the slider kind (the light level, the iris, a picture slider): the card can draw it as a slider. */
    private boolean slides(String id) {
        QuickItem it = catalog == null ? null : catalog.get(id);
        return it != null && it.kind == ItemKind.SLIDER;
    }

    /**
     * OK on an item from the catalogue does what OK on its row of the full menu does, through that row (any
     * setting as a tile): a switch flips, a choice steps to its next option (held OK: its chooser), a slider opens
     * the stock three row strip at the bottom, a page, screen or action opens or runs; what is greyed or hidden now
     * (signal, picture mode) only says so. Items without a row of their own open their panel right of the card. A
     * choice the card can draw as a slider (the iris) opens its row beside the card in every tile look, as the light
     * level opens its panel: a circle or a small tile shows no value, so a blind step would change it unseen.
     * False for a tile of the model's card.
     */
    boolean press(String id) {
        if (!isItem(id)) return false;
        if (AddOnRows.isKey(id)) { pressGuest(id); return true; }
        FeatureId f = FeatureId.of(id);
        RowLook look = rows.look(f, menu.now());
        if (!look.shown || !look.open) {
            menu.host.toast(R.string.lumen_qe_unavailable);
            return true;
        }
        if (rows.row(f) == null) menu.pages.quickPage(f);        // the volume: its row stands on no page of the menu
        Row row = rows.row(f);
        if (row instanceof SliderRow) menu.window.adjust(row);
        else if (row instanceof ChoiceRow && slides(id)) return menu.window.openChooser(id);
        else if (row instanceof ChoiceRow && !((ChoiceRow) row).opensOnCenter()) ((ChoiceRow) row).cycle();
        else if (row != null) row.activate();
        else if (rows.form(f) == RowForm.RADIOS) menu.window.openPopup(MenuSpec.sectionOf(f));       // a radio list of its section
        else if (f.kind == FeatureKind.ACTION) menu.changes.action(f);
        else return menu.window.openChooser(id);
        items(menu.now());
        return true;
    }

    /** A Store module's row: Core flips it, steps it or opens its screen; a slider has the strip where its page is in the menu. */
    private void pressGuest(String key) {
        Row row = menu.pages.guests.row(key);
        if (row instanceof SliderRow && AddOnRows.value(app, key) != null) menu.window.adjust(row);
        else if (!AddOnRows.press(app, key)) menu.host.toast(R.string.lumen_qe_unavailable);
        items(menu.now());
    }

    // ================================================================== what the tiles say

    /** The values of {@code st} on every tile. The sliders are rows (RowBinder). */
    void show(MenuState st) {
        tiles(st);
        items(st);
        showTheme();
        Boolean boost = st == null || lamp == null || !menu.has(FeatureId.BOOST) ? null : st.on(FeatureId.BOOST);
        if (MenuLayout.boostNoticeDue(lastBoost, boost)) menu.host.note(menu.s(R.string.lumen_m_panel_boost), menu.s(R.string.lumen_qpd_boost_note));
        if (boost != null) lastBoost = boost;
    }

    /** The tiles of the model's card that have words of their own. */
    private void tiles(MenuState st) {
        CardTile picture = card.tile(MenuSpec.PICTURE), input = card.tile(FeatureId.INPUT.id), game = card.tile(MenuSpec.GAME);
        if (picture != null) picture.setValue(pictureName(st));
        if (input != null) input.setValue(menu.text.input(st));
        if (game != null) game.setValue(menu.text.game(st, menu.changes.refusal(MenuSpec.GAME) != null));
        CardTile threeD = card.tile(FeatureId.PICTURE_3D.id);
        if (threeD != null) show3d(threeD, st);
        showEye(card.tile(MenuSpec.EYE), st == null ? null : st.get(FeatureId.EYE));
    }

    /** "ISF Night (HDR10)": the picture mode, with the format of the content where it has a name, as the full menu names it. */
    private CharSequence pictureName(MenuState st) {
        CharSequence mode = menu.text.tile(FeatureId.PICTURE_MODE, st);
        HdrFormat f = st == null ? null : st.format();
        return mode == null || f == null || !f.namedOnTile() ? mode : app.getString(R.string.lumen_m_mode_with_format, mode, menu.text.format(f));
    }

    private void show3d(CardTile t, MenuState st) {
        ThreeDMode m = st == null ? null : ThreeDMode.of(st.get(FeatureId.PICTURE_3D));
        boolean on = m != null && m.on();
        t.setState(on ? menu.text.option(FeatureId.PICTURE_3D, m.token, st) : null);
        t.setActive(on);
        if (m == null) return;
        if (shown3d != null && m != shown3d) t.playIcon();
        shown3d = m;
    }

    /** The eye is crossed out only when it reads off. */
    private void showEye(CardTile t, String mode) {
        boolean off = RowForm.OFF.equals(mode);
        if (mode != null && !off) menu.changes.rememberEye(mode);
        if (t == null || off == eyeOffShown && t == eyeTile) return;
        eyeOffShown = off;
        eyeTile = t;
        t.setIcon(off ? R.drawable.lumen_qpd_ic_eyeoff : R.drawable.lumen_qpd_ic_eye);
    }

    /** The items that the user put on the card (a slider, a mode, a switch) and eye protection: the words of their rows. */
    void items(MenuState st) {
        for (CardTile t : card.tiles()) {
            FeatureId f = FeatureId.of(t.key);
            if (AddOnRows.isKey(t.key)) showGuest(t);
            else if (f == FeatureId.LAMP) {                     // no level while the iris holds the light, as its rows
                boolean held = IrisRule.holdsLight(menu.profile, st);
                t.setUsable(!held);
                t.setValue(held ? null : rows.boostOn() ? menu.s(R.string.lumen_m_panel_boost) : rows.words(f, st));
            } else if (f == FeatureId.EYE) t.setValue(menu.text.now(f, st));
            else if (f != null && isItem(t.key)) {
                RowLook l = rows.look(f, st);
                t.setUsable(l.shown && l.open);
                t.setActive(Boolean.TRUE.equals(l.on));
                t.setValue(rows.words(f, st));
            }
        }
    }

    /** The row of a Store module: Core has its value. */
    private void showGuest(CardTile t) {
        AddOnRows.Value v = AddOnRows.value(app, t.key);
        t.setUsable(v != null);
        t.setActive(v != null && Boolean.TRUE.equals(v.on));
        t.setValue(v == null ? null : v.on == null ? v.words : menu.s(v.on ? R.string.lumen_on : R.string.lumen_off));
    }

    // ================================================================== the theme button

    /** The icon of the mode in force (sun, moon, half disc) and its name for the screen reader. */
    void showTheme() {
        CardTile t = card.tile(MenuSpec.THEME);
        if (t == null) return;
        ThemeMode m = LumenTheme.mode(app);
        if (m != shownTheme || t != themeTile) {
            shownTheme = m;
            themeTile = t;
            t.setIcon(MenuLabels.themeIcon(m));
        }
        t.setTitle(menu.s(R.string.lumen_qpd_theme) + ". " + menu.s(MenuLabels.themeLabel(m)));
    }

    /** One press: light, dark, automatic, light through the shared switch; Home and Setup follow at once. */
    void nextTheme() {
        ThemeMode next = LumenTheme.mode(app).next();
        if (!LumenTheme.setMode(app, next)) {
            menu.host.toast(R.string.lumen_m_toast_failed);
            return;
        }
        menu.window.theme();
        showTheme();
        CardTile t = card.tile(MenuSpec.THEME);
        if (t != null) t.playIcon();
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

    /** The pencil: the editor beside the card (the card is its live preview). */
    void edit(MenuView in) {
        load();
        editPanel = in;
        edit = new QuickEditMode(app, editHost, catalog, defaults, shown, stored);
        edit.start();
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
        @Override public int icon(String id) { return QuickCard.this.icon(id); }
        @Override public Drawable own(String id) { return AddOnRows.isKey(id) ? AddOnRows.icon(id) : null; }
        @Override public CharSequence groupTitle(String g) {
            return menu.s(Section.of(g).category());
        }
        @Override public void toast(int res) { menu.host.toast(res); }
        @Override public boolean search(String now, java.util.function.Consumer<String> then) {
            return QuickSearch.open(app, now, then);
        }
        @Override public void done(boolean save, QuickLayout value) {
            MenuView own = editPanel;
            edit = null;
            editPanel = null;
            if (save && !(value == null ? store.clear() : store.save(QuickLayoutJson.write(value)))) {
                menu.host.toast(R.string.lumen_m_toast_failed);
            }
            load();
            card.remember(QuickCatalog.EDIT);
            if (own != null && menu.window.holds(own)) card.focusRemembered();   // Готово: back on the pencil
        }
    };

    /**
     * The Lumen Store's "To the quick menu" (MenuRequest.PIN_QUICK): the module row joins the user's quick menu as the
     * pencil adds it (QuickPin, where the card has room), the menu is stored and the card shows it; a full card says so
     * (the pencil makes room), a row already there just shows the card. The store is read fresh, as every open does.
     */
    void pin(String key) {
        QuickPin.Out out = QuickPin.add(catalog(), QuickDefaults.of(spec, this::present), QuickLayoutJson.parse(store.load()), key);
        Log.i(TAG, "pin " + key + " to the quick menu: " + out.result);
        if (out.store != null && !store.save(QuickLayoutJson.write(out.store))) Log.w(TAG, "pin " + key + ": not stored");
        menu.show(null);
        if (out.result == EditResult.FULL) menu.host.toast(R.string.lumen_qe_full);
    }
}
