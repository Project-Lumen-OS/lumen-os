// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.menu.Arrow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.Section;
import org.lumen.menu.TileGate;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.projector.R;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.EqBandsRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.remote.keys.KeyBindActivity;
import org.lumen.system.SettingsPage;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The menu's window: what opens in it and where BACK leads, the keys before the rows get them, and the ways in: the gear, a
 * remote key, a tile of Lumen Home, another app's request ({@link MenuRequest}). A window is one {@link MenuView}: the card with
 * the pages on it, or the slim bar of the light level. There is one at a time.
 */
final class MenuWindow {
    private static final String TAG = MenuController.TAG;
    private static final String KEY_LAST_TILE = "last_tile";
    /** Values older than this are read again before a closed menu says no: they are those of the last time it was open. */
    static final long FRESH_MS = 2_000;

    private final MenuController menu;
    private final Context app;
    private final MenuSpec spec;
    private final RowBinder rows;
    private final MenuPages pages;
    private final QuickCard quick;
    private final PanelHost host;
    private final SharedPreferences prefs;
    private final LightKeys light;
    private final PictureStrip strip;
    private MenuView panel;
    /** The category that All settings showed last. */
    private String lastAllCat;
    /** A popup opened on its checked row and no key since: a read-back moves the focus to the checked row. */
    private boolean untouched;
    /** Opens of a page stack: {@link #keyOpened} names the key's page after one. */
    private int opens;
    /** The request of now comes from a remote key ({@link #showByKey}). */
    private boolean byKey;
    /** A repaint of the open page: its shown hook must not read again (RepaintGate). */
    private final RepaintGate repaint = new RepaintGate();

    MenuWindow(MenuController menu) {
        this.menu = menu;
        this.app = menu.app;
        this.spec = menu.spec;
        this.rows = menu.rows;
        this.pages = menu.pages;
        this.quick = menu.quick;
        this.host = menu.host;
        this.light = new LightKeys(menu);
        this.strip = new PictureStrip(menu, () -> panel);
        this.prefs = app.getSharedPreferences(MenuController.PREFS, Context.MODE_PRIVATE);
    }

    /** The tile that had the focus last, also before a restart. */
    void restoreTile() {
        String last = prefs.getString(KEY_LAST_TILE, null);
        if ("manual_keystone".equals(last)) last = MenuSpec.KEYSTONE;           // a tile of older versions, the Keystone tile now
        if (last != null) quick.card.remember(last);
    }

    // ================================================================== what is on screen

    /** This menu is the panel on screen. */
    boolean ours() { return showing() && host.current() == panel; }

    /** Its window is up, also under another panel. */
    boolean showing() { return panel != null && panel.isShowing(); }

    boolean gone() { return panel == null; }

    /** The menu with its pages is on screen, not the bar of the light level. */
    boolean full() { return ours() && !panel.isBar(); }

    boolean holds(MenuView p) { return panel == p && showing(); }

    boolean onTop(Page p) { return showing() && panel.currentPage() == p; }

    /** Nobody pressed a key since the popup opened. */
    boolean untouched() { return untouched; }

    boolean quiet() { return repaint.quiet(); }

    void push(Page p) { if (p != null && showing()) panel.push(p); }

    /** A list that is still being read: the focus may go to the marked row when it comes. */
    void pushUntouched(Page p) {
        untouched = true;
        push(p);
    }

    void pop() { if (showing()) panel.pop(); }

    void dismiss() { if (showing()) host.dismiss(panel); }

    /** Leaves {@code from} when it is the page shown (an answer that comes later never closes another page). */
    void back(Page from) { if (onTop(from)) panel.pop(); }

    /** Draws the page on screen anew as if it had just opened, with the focus on row {@code focus} (-1: where it is). */
    void redraw(int focus) { if (showing()) panel.refreshPage(focus); }

    /** The rows of {@code page} (null: whichever is on screen) changed: painted again, nothing is read for that. */
    void repaint(Page page, int focus) {
        MenuView p = panel;
        if (showing() && (page == null || p.currentPage() == page)) repaint.repaint(() -> p.refreshPage(focus));
    }

    /** {@code a} or {@code b} got other rows. */
    void changed(Page a, Page b) { if (onTop(a) || b != null && onTop(b)) panel.refreshPage(); }

    /** New values stand on the rows: a list that was opened before its value was read lands on the marked row now. */
    void valuesShown() {
        if (showing()) repaint(null, MenuLayout.popupFocus(untouched && !panel.isAllMode(), checkedIndex(panel.currentPage()), -1));
        strip.sync();
    }

    /** A question on top of the page that is shown; the focus starts on Cancel, or on its yes where stock has it there. */
    void ask(CharSequence title, CharSequence message, CharSequence ok, boolean okFirst, Runnable yes) {
        if (!showing()) return;
        Page p = DialogPanel.confirmPage(app, panel::pop, title, message, ok, menu.s(R.string.lumen_m_cancel), () -> MenuController.safe("confirm", yes));
        if (okFirst) p.setInitialFocus(message == null ? 0 : 1);        // the message, then its two buttons
        panel.push(p);
    }

    // ================================================================== the ways in

    void toggle() {
        if (full()) host.dismiss(panel);
        else show(null);
    }

    /**
     * Opens the card, or the popup of a section ("general" = All settings, "lamp" = the light bar). A place a remote
     * key opened (MenuRequest.KEY) opens the same way, and BACK on its page closes the menu ({@link #showByKey}).
     */
    void show(String place) {
        String quickRow = MenuRequest.pinQuick(place), keyRow = MenuRequest.pinKeys(place);
        String page = MenuRequest.after(place, MenuRequest.PAGE), row = MenuRequest.after(place, MenuRequest.ROW), rowPage = MenuRequest.after(place, MenuRequest.ROW_PAGE);
        if (quickRow != null) quick.pin(quickRow);
        else if (keyRow != null) KeyBindActivity.assign(app, AddOnRows.keyAction(keyRow));
        else if (MenuRequest.byKey(place)) showByKey(MenuRequest.unkey(place));
        else if (page != null) showPage(page);
        else if (row != null) showRow(row);
        else if (rowPage != null) showRowPage(rowPage);
        else if (MenuRequest.PRO_PAGE.equals(place)) showProPage();
        else if (MenuRequest.GAME_MENU_PLACE.equals(place)) showGameMenu();
        else if (FeatureId.SETTINGS_HDMI.id.equals(place)) menu.own.openHdmi();
        else if (FeatureId.SETTINGS_PARENTAL.id.equals(place)) {   // the parental controls' old address
            openAll(MenuSpec.GENERAL, null);
            menu.own.openParental();
        } else if (!MenuRequest.STOCK_SYSTEM.equals(place) || !menu.own.openStockSystem()) open(place);
    }

    /** The game menu; a model without one has its game page. */
    private void showGameMenu() {
        GameMenuEntry game = GameMenuEntry.get();
        if (game != null) game.onRequest(app);
        else open(MenuSpec.GAME);
    }

    private void open(String section) { unlessRefused(section, () -> show(section, null)); }

    /** {@code open}, unless the device refuses the page of {@code section} now: its note. */
    private void unlessRefused(String section, Runnable open) {
        unlessRefused(() -> menu.changes.refusal(section), n -> menu.changes.notePage(n, section), open);
    }

    /**
     * Opens a place unless the device refuses it now. A menu that is closed knows the values of the last time it was open:
     * a refusal by them counts only after they were read again (read on Home, the input changed, the key pressed: "only on
     * HDMI" was wrong).
     */
    private void unlessRefused(Supplier<Note> refusal, Consumer<Note> refused, Runnable open) {
        Note old = refusal.get();
        if (old == null) { open.run(); return; }
        if (ours()) { refused.accept(old); return; }
        final boolean key = byKey;
        menu.fresh(FRESH_MS, () -> {
            int before = opens;
            Note n = refusal.get();
            if (n == null) open.run();
            else refused.accept(n);
            if (key) keyOpened(before);
        });
    }

    /**
     * A place a remote key opened (MenuRequest.KEY: a key action of the stock custom keys, the picture keys, the keystone
     * key): as {@link #show(String)}, and BACK on the page it opened closes the menu at once; a page the user opens from
     * there goes back to it first (MenuView KeyEntry). Stock newsettings SettingTreeCell.pageBack closes the settings
     * window when its stack holds the one page an outside caller opened.
     */
    private void showByKey(String place) {
        int before = opens;
        byKey = true;
        try {
            show(place);
        } finally {
            byKey = false;
        }
        keyOpened(before);
    }

    /** After a key's open: the page now on top of the menu window is the key's, when that open showed a page stack. */
    private void keyOpened(int before) { if (opens != before && full()) panel.keyOpened(); }

    /**
     * The full page of a section, above its popup (BACK goes to the popup): what a remote key for a section's expert
     * settings opens (the PRO_SETTING key of a remote, stock image mode_setting). A section without its own full page opens
     * as {@link #show(String)}.
     */
    void showPage(String section) {
        if (section == null || !spec.hasSection(section)) return;
        unlessRefused(section, () -> {
            Page full = pages.page(section), popup = pages.popup(section);
            boolean own = full != null && popup != null && popup != full && !full.rows().isEmpty();
            show(section, own ? full.rows().get(0) : null);
        });
    }

    /**
     * The picture's professional settings (stock image/mode_setting: the remote's Professional settings action, the
     * PRO_SETTING key): that page above the picture page on its row, so BACK goes there. Its stock refusal (the AI
     * picture mode) shows on that row instead. A model without the page gets the picture page.
     */
    private void showProPage() {
        FeatureId f = pages.proRow();
        if (f != null) openRowPage(f);
        else showPage(MenuSpec.PICTURE);
    }

    /** The page the row {@code f} opens, above its section on that row; the row alone with the note when stock refuses the page. */
    private void openRowPage(FeatureId f) {
        View row = rows.row(f);
        String sec = pages.home(f);
        unlessRefused(sec, () -> unlessRefused(() -> menu.store.refusal(f, null),
                n -> { show(sec, row); menu.changes.note(n, f); },
                () -> {
                    Page behind = pages.behind(f);
                    if (behind != null) behind.setInitialFocus(-1);
                    List<Page> above = behind == null ? List.of() : List.of(behind);
                    if (MenuSpec.allSettingsOnly(sec)) openAll(sec, row, above);      // General has no popup: its page in All settings, and that page on top
                    else openSection(sec, row, above);
                }));
    }

    /** One row of the menu focused where its section shows it (the remote's iris action), else the card. */
    private void showRow(String id) {
        FeatureId f = FeatureId.known(id);
        View row = f == null ? null : rows.row(f);
        String sec = row == null ? null : pages.home(f);
        if (sec == null) show(null, null);
        else unlessRefused(sec, () -> show(sec, row));
    }

    /**
     * The page the row {@code id} opens, above the popup of its section on that row (BACK goes to the row), its stock
     * refusal shown on the row instead: what the screen tip's OK opens (stock VideoCurtainGuideHelper.navigateToSettings,
     * the screen page of the format). A model without the row gets the picture page.
     */
    private void showRowPage(String id) {
        FeatureId f = FeatureId.known(id);
        if (f == null || rows.row(f) == null || pages.home(f) == null) showPage(MenuSpec.PICTURE);
        else openRowPage(f);
    }

    /** Opens the menu on the page of the row {@code f} for a caller without a screen; false when no page of the menu is behind it. */
    boolean openPageOf(FeatureId f) {
        if (rows.row(f) == null || pages.home(f) == null || pages.behind(f) == null) return false;
        openRowPage(f);
        return true;
    }

    /** A remote key opens a page of the professional settings: that page, then what {@code row} of it opens. BACK on it closes. */
    void openPro(Page pro, Row row) {
        int before = opens;
        showProPage();
        if (row != null && pro != null && onTop(pro)) row.activate();
        keyOpened(before);
    }

    /**
     * All settings on Picture with the focus on its first row (as the stock settings window opened on a
     * section); closes the menu when it is open. A model without a Picture page, or a picture page the device refuses
     * now (its note), gets the card / the note as {@link #show(String)}. The page is the one the settings button
     * opened: ONE BACK closes the menu, as the stock window (KeyEntry); a page opened from it goes back to it first.
     */
    void togglePicture() {
        if (full()) {
            host.dismiss(panel);
            return;
        }
        if (!spec.allSettings.contains(MenuSpec.PICTURE) || pages.page(MenuSpec.PICTURE) == null) {
            show(null);
            return;
        }
        unlessRefused(MenuSpec.PICTURE, () -> {
            pages.order.load(false);                            // the user's own order: its first row
            List<View> first = pages.page(MenuSpec.PICTURE).rows();
            int before = opens;
            openAll(MenuSpec.PICTURE, first.isEmpty() ? null : first.get(0));
            keyOpened(before);                                // the settings button's page: BACK on it closes
        });
    }

    // ================================================================== opening

    /** {@code section}'s popup with the focus on {@code focusRow} (a row of that page), or on its first row. */
    private void show(String section, View focusRow) {
        if (MenuSpec.allSettingsOnly(section)) { openAll(section, focusRow); return; }
        if (MenuSpec.LAMP.equals(section)) { showBar(); return; }
        if (FeatureId.MIRRORING.id.equals(section) && pages.popup(section) == null) section = null;
        if (section != null && pages.popup(section) == null) Log.i(TAG, "place " + section + ": not in this menu, the card opens");
        openSection(section, focusRow, List.of());
    }

    /** {@code key}'s popup (null: the card), with {@code above} (the page that {@code focusRow} opens, one that a row of that opens) on top: BACK leads to the row. */
    private void openSection(String key, View focusRow, List<Page> above) {
        opens++;
        List<Page> open = pagesTo(key, focusRow);
        untouched = !open.isEmpty() && focusRow == null;
        if (!open.isEmpty()) {
            quick.card.remember(key);
            if (pages.isGamePopup(open.get(0))) pages.layGamePopup();
        }
        boolean anew = !full();
        MenuView v = anew ? window(false) : panel;              // a window has a page stack of its own, the rows are used again
        while (v.pop()) { /* back to the card */ }
        for (Page p : open) v.push(p);                          // before a new window exists: no slide
        if (key == null || !open.isEmpty()) for (Page p : above) v.pushOver(p);
        if (anew) {
            quick.card.settle();
            put(v);
        } else v.resetAutoHide();
    }

    /** The popup of {@code key}, and its full page over it where only that one has {@code focusRow}; the focus of each on its row. */
    private List<Page> pagesTo(String key, View focusRow) {
        List<Page> open = new ArrayList<>();
        Page popup = pages.popup(key), full = pages.page(key);
        if (popup == null) return open;
        open.add(popup);
        popup.setInitialFocus(focusRow == null ? checkedIndex(popup) : popup.rows().indexOf(focusRow));
        if (focusRow != null && full != null && !popup.rows().contains(focusRow) && full.rows().contains(focusRow)) {
            full.setInitialFocus(full.rows().indexOf(focusRow));
            open.add(full);
        }
        return open;
    }

    /**
     * Remote brightness: the slider alone in a slim bar, closing a moment after the last key. A model without a light level has the brightness
     * of its picture on the picture page ("brightness", said to the voice assistant).
     */
    private void showBar() {
        if (quick.lamp() == null) { show(menu.profile.items(FeatureId.PICTURE_PQ).contains("brightness") ? MenuSpec.PICTURE : null, null); return; }
        if (ours() && panel.isBar()) panel.resetAutoHide();
        else put(window(true));
    }

    void openAll(String category, View focusRow) { openAll(category, focusRow, List.of()); }

    /** The same with {@code above} on the category's page, as {@link #openSection}. */
    private void openAll(String category, View focusRow, List<Page> above) {
        untouched = false;
        opens++;
        pages.order.load(false);
        List<MenuView.Cat> cats = new ArrayList<>();
        for (String c : spec.allSettings) {
            Page p = pages.page(c);
            if (p != null) cats.add(new MenuView.Cat(c, menu.s(Section.of(c).category()), Section.of(c).icon, p));
        }
        if (cats.isEmpty()) return;
        String want = category != null ? category : lastAllCat;
        int at = 0;
        for (int i = 0; i < cats.size(); i++) if (cats.get(i).key().equals(want)) at = i;
        lastAllCat = cats.get(at).key();
        quick.card.remember(MenuSpec.GENERAL);                // BACK from All settings lands on the gear
        if (full()) {
            panel.openAll(cats, at, MenuSpec.GENERAL, focusRow);
            for (Page p : above) panel.pushOver(p);
            panel.resetAutoHide();
            return;
        }
        MenuView v = window(false);
        v.openAll(cats, at, MenuSpec.GENERAL, focusRow);      // before the window exists: no slide
        for (Page p : above) v.pushOver(p);
        quick.card.settle();
        put(v);
    }

    /** A new window in the colours and with the quick menu of now, not on screen yet. The one before it ends first. */
    private MenuView window(boolean bar) {
        leaving(panel);
        menu.opening();
        restyle(LumenTheme.palette(app));
        quick.loadChanged();
        return new MenuView(quick.root, quick.card, qpdHost, bar);
    }

    private void put(MenuView v) {
        if (showing()) host.dismiss(panel);
        panel = v;
        if (!host.show(v)) Log.w(TAG, "the menu's window could not be added");
    }

    /**
     * Another window replaces {@code old} (the brightness bar, a section opened by a remote key, All settings over the
     * bar): the editor and the picture strip of {@code old} end first, as when it closes.
     */
    private void leaving(MenuView old) {
        if (old == null) return;
        quick.endEditor(old);
        if (strip.isIn(old)) strip.stop();
    }

    private static int checkedIndex(Page p) {
        List<View> r = p.rows();
        for (int i = 0; i < r.size(); i++) {
            View v = r.get(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v instanceof CheckRow && ((CheckRow) v).isChecked()) return i;
            if (v instanceof MenuRowFrame.Radio && ((MenuRowFrame.Radio) v).radioSelected()) return i;
        }
        return -1;
    }

    // ================================================================== tiles

    /** The tile rule now (TileGate): the menu's window, the window on screen holding the card, the pencil editor. */
    private TileGate.Act tileAct() {
        MenuView shown = cardWindow();
        return TileGate.of(showing(), shown != null && shown != panel, quick.editor(panel) != null,
                panel != null && panel.sideSeen());
    }

    /** The host's window on screen when it is one of this menu's windows and holds the card, else null. */
    private MenuView cardWindow() {
        Panel cur = host.current();
        if (!(cur instanceof MenuView) || !cur.isShowing()) return null;
        MenuView q = (MenuView) cur;
        return q.holdsCard() ? q : null;
    }

    void onTile(String id) {
        if (!runs(id)) return;
        quick.card.remember(id);
        if (MenuSpec.GENERAL.equals(id)) openAll(null, null);
        else if (MenuSpec.THEME.equals(id)) quick.nextTheme();
        else if (QuickCatalog.EDIT.equals(id)) openEditor();
        else if (!quick.press(id) && opensPopup(id)) openPopup(id);
    }

    /** The press on the tile {@code id} counts: the window on screen is this menu's, and no editor takes the OK. */
    private boolean runs(String id) {
        TileGate.Act act = tileAct();
        if (act == TileGate.Act.ADOPT) {                      // the press came from the window on screen: it is ours
            MenuView shown = cardWindow();
            Log.w(TAG, "tile " + id + ": the menu's window was out of step, the window on screen taken");
            if (panel != null && panel != shown) quick.endEditor(panel);
            panel = shown;
            act = tileAct();
        }
        if (act == TileGate.Act.END_EDITOR) {
            Log.w(TAG, "tile " + id + ": the pencil editor's sheet is gone, the editor ends");
            quick.endEditor(panel);
            act = tileAct();
        }
        if (act == TileGate.Act.CLOSED) Log.i(TAG, "tile " + id + ": the menu closed during the press");
        return act == TileGate.Act.RUN;
    }

    /** OK on the tile {@code id} leads to its popup; false: it did something else instead, or may not open now. */
    private boolean opensPopup(String id) {
        FeatureId f = FeatureId.known(id);
        if (f == null) return true;
        switch (f) {
            case KEYSTONE_AK_NOW -> menu.changes.action(f);
            case EYE -> menu.changes.toggleEye();
            case ZOOM, ZOOM_DIGITAL -> {                      // BACK comes back here
                if (!menu.store.open(f, () -> show(null, null))) Log.w(TAG, id + " cannot open now");
            }
            case SIGNAL_PANEL, SENSORS_PANEL -> menu.screen(f);
            case INPUT -> { return menu.setupDone(id); }      // the input picker (SourcePage), every model
            case BLUETOOTH, NETWORK -> {                      // the menu's own popup (the hotspot, the Bluetooth page), else Android's
                if (!menu.setupDone(id)) return false;
                boolean own = pages.popup(id) != null;
                if (!own) menu.closeThen(() -> menu.openAndroid(f == FeatureId.NETWORK ? SettingsPage.NETWORK : SettingsPage.BLUETOOTH));
                else if (f == FeatureId.NETWORK) menu.watchHotspot();
                return own;
            }
            default -> { return true; }
        }
        return false;
    }

    /** The tile's popup beside it (RIGHT on the last tile of a row, a tile's OK, eye protection's held OK). */
    void openPopup(String id) {
        if (!showing()) return;
        String sec = QuickCatalog.PICTURE_PAGE.equals(id) ? MenuSpec.PICTURE : id;
        if (spec.hasSection(sec) && menu.changes.refusedPage(sec)) return;
        Page p = pages.popup(id);
        if (p == null) return;
        if (pages.isGamePopup(p)) pages.layGamePopup();
        beside(id, p, checkedIndex(p));                       // radio lists open on the current choice, others on row 1
        untouched = true;
        panel.push(p);
    }

    /** The item's row alone in the panel right of the card (a choice tile's held OK, the light level's panel). */
    boolean openChooser(String id) {
        Page p = pages.quickPage(FeatureId.of(id));
        if (p == null || !showing()) return false;
        beside(id, p, 0);
        untouched = false;
        panel.push(p);
        return true;
    }

    /** {@code p} comes beside the tile {@code id}, in the place of what is there. */
    private void beside(String id, Page p, int focus) {
        quick.card.remember(id);
        while (panel.depth() > 1 && panel.pop()) { /* one popup at a time */ }
        quick.card.settle();
        p.setInitialFocus(focus);
    }

    /** The pencil: the editor beside the card (the card is its live preview). */
    private void openEditor() {
        if (!showing() || panel.isBar()) return;
        while (panel.depth() > 1 && panel.pop()) { /* the editor takes the panel's place */ }
        quick.edit(panel);
    }

    /** The picture strip on {@code row} from its tile. */
    void adjust(Row row) { strip.on(row); }

    // ================================================================== keys

    /** A light slider is pressed past its end. */
    void lampEdge(SliderRow row, int dir) { light.edge(row, dir); }

    /** Every key of the menu window, before the rows (MenuView.onKeyEvent). */
    private boolean onKey(KeyEvent ev) {
        int k = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, first = down && ev.getRepeatCount() == 0;
        if (down) untouched = false;                         // the user's own focus from now on
        View f = focusedView();
        if (down) light.heard(f, k);
        QuickEditMode editor = quick.editor(panel);
        if (editor != null) return editor.onKey(ev);          // the pencil editor's keys
        FullEditPages order = pages.order.editor();
        if (order != null && panel != null && order.onKey(ev, panel.currentPage())) return true;   // a row taken in the All settings editor
        if (strip.onKey(ev, f)) return true;                // OK on a picture setting: the strip, its UP / DOWN / OK / BACK
        Arrow arrow = Arrow.of(k);
        boolean steps = arrow != null && arrow.sideways() && (panel == null || panel.steps(f));   // else LEFT leads out of the row
        return endsBand(ev, f) || steps && (lockedStep(f, down, first) || light.leavesBoost(f, k, first));
    }

    /** BACK while an equalizer band is being adjusted only ends adjusting. */
    private static boolean endsBand(KeyEvent ev, View f) {
        boolean back = ev.getKeyCode() == KeyEvent.KEYCODE_BACK || ev.getKeyCode() == KeyEvent.KEYCODE_ESCAPE;
        if (!back || !(f instanceof EqBandsRow bands) || !bands.isEditing()) return false;
        if (ev.getAction() == KeyEvent.ACTION_UP && !ev.isCanceled()) bands.stopEditing();
        return true;
    }

    /** LEFT or RIGHT on a row that the stock has locked now: it does not move, one note per press. */
    private boolean lockedStep(View f, boolean down, boolean first) {
        if (!(f instanceof SliderRow || f instanceof ChoiceRow)) return false;
        FeatureId feature = rows.of(f);
        Note no = feature == null ? null : menu.store.refusal(feature, null);
        if (no == null) {
            if (down) rows.stepped(f);                        // the option list the user steps through stays until commit
            return false;
        }
        if (first) menu.changes.note(no, feature);
        return true;
    }

    private View focusedView() {
        for (CardSliderRow s : quick.card.sliders()) if (s.isFocused()) return s;
        View v = focused(panel == null ? null : panel.currentPage());
        return v != null ? v : rows.focused();
    }

    private static View focused(Page p) {
        if (p == null) return null;
        for (View v : p.rows()) if (v.isFocused()) return v;
        return null;
    }

    // ================================================================== the way back

    /**
     * Reopens the menu where it is now, after the autofocus card or a screen that covered it: the section page with its focused row and
     * the pages behind its rows that stand above it, each on its row, All settings on its category, or the card; null when the menu is not
     * the panel shown. What the menu makes only for the moment (a question, a list of modes) does not come again, the page under it does.
     */
    Runnable restorer() {
        if (!ours()) return null;
        final boolean all = panel.isAllMode();
        String sec = panel.allCategory();
        View focus = null;
        final List<Page> above = new ArrayList<>();
        final List<View> rowOf = new ArrayList<>();
        for (Page p : panel.pages()) {
            View row = p == panel.currentPage() ? focused(p) : row(p, p.getInitialFocus());
            if (pages.behindRow(p)) {
                above.add(p);
                rowOf.add(row);
                continue;
            }
            String home = pages.sectionOf(p);
            if (home == null || !above.isEmpty()) break;
            if (!all) sec = home;                             // the list beside a tile, then perhaps the whole page over it
            focus = row;
        }
        Log.i(TAG, "restorer: " + (sec == null ? "card" : sec) + (focus == null ? "" : ", focused row") + (above.isEmpty() ? "" : ", pages above: " + above.size()));
        final String key = sec;
        final View on = focus;
        return () -> {
            for (int i = 0; i < above.size(); i++) above.get(i).setInitialFocus(above.get(i).rows().indexOf(rowOf.get(i)));
            if (all) openAll(key, on, above);
            else if (above.isEmpty() && !FeatureId.INPUT.id.equals(key) && !FeatureId.MIRRORING.id.equals(key)) show(key, on);
            else openSection(key, on, above);
        };
    }

    private static View row(Page p, int i) { return i >= 0 && i < p.rows().size() ? p.rows().get(i) : null; }

    /**
     * BACK of a screen that the row {@code f} opened (a device screen, an Android settings page): its section's page with the
     * focus on that row, All settings when it is shown; null for a row of no section. After a new system language (the System
     * language page) this menu's texts are old: the app's own menu request opens the section in a menu its owner builds anew.
     */
    Runnable backTo(FeatureId f) {
        final String section = pages.home(f);
        if (section == null) return null;
        final View row = focused(pages.page(section));
        final boolean all = showing() && panel.isAllMode();
        final Locale was = menu.locale();
        return () -> {
            if (!was.equals(menu.locale())) {
                app.sendBroadcast(new Intent(MenuRequest.SHOW_PANEL).setPackage(app.getPackageName()).putExtra("section", section));
            } else if (all) openAll(section, row);
            else show(section, row);
        };
    }

    // ================================================================== a page that changes by itself

    /** The section last told to a ProjectorFeatures.Live adapter, and the generation of its live callback. */
    private String liveSection;
    private int liveGen;

    /** Tells a Live adapter the section on screen (null: the card or no menu); a change starts a new callback. */
    void live(String section) {
        if (!(menu.dev instanceof ProjectorFeatures.Live)) return;
        if (section == null ? liveSection == null : section.equals(liveSection)) return;
        liveSection = section;
        final int gen = ++liveGen;
        MenuController.safe("live " + section, () -> ((ProjectorFeatures.Live) menu.dev).onScreen(section, section == null ? null : part -> {
            if (gen != liveGen || part == null) return;
            menu.store.live(part);
            rows.live(part);
        }));
    }

    // ================================================================== the panel asks

    /** Card and pages in the colours of {@code p}: for a new window, or live under the window's cross fade (ThemeFade). */
    private void restyle(Palette p) { if (quick.restyle(p) && panel != null) panel.retheme(); }

    /** The theme button was pressed: the same cross fade as Home and Setup, the old look freezes and the new one shows through. */
    void theme() {
        Palette p = LumenTheme.palette(app);
        if (panel != null && panel.fade() != null) panel.fade().apply(p);
        else restyle(p);
    }

    private void closed(MenuView p) {
        quick.endEditor(p);                                    // closed while editing: as Готово
        if (panel == p || strip.isIn(p)) strip.stop();       // closed while adjusting: the strip goes too
        if (p.allCategory() != null) lastAllCat = p.allCategory();
        light.drop();
        quick.card.settle();
        String last = quick.card.lastKey();
        if (last != null && !last.equals(prefs.getString(KEY_LAST_TILE, null))) prefs.edit().putString(KEY_LAST_TILE, last).apply();
        if (panel == p) {
            panel = null;
            live(null);
            menu.closed();
        }
        menu.checkIdle();
    }

    private final MenuView.Host qpdHost = new MenuView.Host() {
        @Override public boolean onKey(KeyEvent ev) { return MenuWindow.this.onKey(ev); }
        @Override public void onClosed(MenuView p) { closed(p); }
        @Override public void onTheme(Palette p) { MenuController.safe("theme", () -> { restyle(p); quick.showTheme(); }); }
        @Override public View tipFor(Page p) { return pages.tip(p); }
        @Override public View tipForRow(View row) { return pages.tip(row); }
        @Override public String anchorFor(Page sectionPage) {
            String q = pages.quickKeyOf(sectionPage);
            if (q == null && QuickCatalog.PICTURE_PAGE.equals(quick.card.lastKey()) && sectionPage == pages.page(MenuSpec.PICTURE)) {
                return QuickCatalog.PICTURE_PAGE;             // opened by its own tile, not from the Picture tile's list
            }
            return q != null ? q : pages.sectionOf(sectionPage);
        }
        @Override public int iconFor(Page p) {
            String k = anchorFor(p);
            return k == null ? 0 : quick.icon(k);
        }
        @Override public CharSequence valueFor(Page p) {
            String k = anchorFor(p);
            CardTile t = k == null ? null : quick.card.tile(k);
            return t == null || t.kind == CardTile.Kind.SMALL || t.kind == CardTile.Kind.ROUND ? null : t.value();
        }
        @Override public boolean onSideBack() {
            QuickEditMode e = quick.editor(panel);
            return e != null && e.onBack();
        }
        @Override public boolean hasPopup(String key) { return quick.hasPanel(key); }
        @Override public void openPopup(String key) {
            if (FeatureId.EYE.id.equals(key)) MenuWindow.this.openPopup(key);
            else onTile(key);
        }
    };
}
