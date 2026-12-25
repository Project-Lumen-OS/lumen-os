// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.icons.IconText;
import org.lumen.menu.FeatureId;
import org.lumen.menu.IrisRule;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.PressAgain;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.SliderOff;
import org.lumen.menu.TileGate;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.projector.R;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.EqBandsRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PageAccess;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.system.SettingsPage;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The menu's window: what opens in it and where BACK leads, the keys before the rows get them, and the ways in: the gear, a
 * remote key, a tile of Lumen Home, another app's request ({@link MenuRequest}). A window is one {@link QpdPanel}: the card with
 * the pages on it, or the slim bar of the light level. There is one at a time.
 */
final class MenuWindow {
    private static final String TAG = MenuController.TAG;
    private static final String KEY_LAST_TILE = "last_tile";
    private static final long BOOST_PRESS_WINDOW_MS = 3_000;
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
    private QpdPanel panel;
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
        this.prefs = app.getSharedPreferences(MenuController.PREFS, Context.MODE_PRIVATE);
    }

    /** The tile that had the focus last, also before a restart. */
    void restoreTile() {
        String last = prefs.getString(KEY_LAST_TILE, null);
        if ("manual_keystone".equals(last)) last = MenuSpec.KEYSTONE;           // the v6.3 tile is the Keystone tile now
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

    boolean holds(QpdPanel p) { return panel == p && showing(); }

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
        QpdPanel p = panel;
        if (showing() && (page == null || p.currentPage() == page)) repaint.repaint(() -> p.refreshPage(focus));
    }

    /** {@code a} or {@code b} got other rows. */
    void changed(Page a, Page b) { if (onTop(a) || b != null && onTop(b)) panel.refreshPage(); }

    /** New values stand on the rows: a list that was opened before its value was read lands on the marked row now. */
    void valuesShown() {
        if (showing()) repaint(null, QpdLayout.popupFocus(untouched && !panel.isAllMode(), checkedIndex(panel.currentPage()), -1));
        if (adjust != null) adjust.sync();                    // the strip shows the values read back
    }

    /** A question on top of the page that is shown; the focus starts on Cancel, or on its yes where stock has it there. */
    void ask(CharSequence title, CharSequence message, CharSequence ok, boolean okFirst, Runnable yes) {
        if (!showing()) return;
        Page p = DialogPanel.confirmPage(app, panel, title, message, ok, menu.s(R.string.lumen_m_cancel), () -> MenuController.safe("confirm", yes));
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
    void show(String section) {
        String pin = MenuRequest.pinQuick(section);
        if (pin != null) { quick.pin(pin); return; }
        pin = MenuRequest.pinKeys(section);
        if (pin != null) { org.lumen.remote.keys.KeyBindActivity.assign(app, AddOnRows.keyAction(pin)); return; }
        if (MenuRequest.byKey(section)) { showByKey(MenuRequest.unkey(section)); return; }
        if (section != null && section.startsWith(MenuRequest.PAGE)) { showPage(section.substring(MenuRequest.PAGE.length())); return; }
        if (MenuRequest.PRO_PAGE.equals(section)) { showProPage(); return; }
        if (section != null && section.startsWith(MenuRequest.ROW)) { showRow(section.substring(MenuRequest.ROW.length())); return; }
        if (section != null && section.startsWith(MenuRequest.ROW_PAGE)) { showRowPage(section.substring(MenuRequest.ROW_PAGE.length())); return; }
        if (MenuRequest.GAME_MENU_PLACE.equals(section)) {
            GameMenuEntry game = GameMenuEntry.get();
            if (game != null) game.onRequest(app);
            else open(MenuSpec.GAME);                         // a model without a game menu: its game page
            return;
        }
        if (FeatureId.SETTINGS_HDMI.id.equals(section)) { menu.own.openHdmi(); return; }
        if (MenuRequest.XGIMI_SYSTEM.equals(section)) { menu.own.openXgimiSystem(); return; }
        if (FeatureId.SETTINGS_PARENTAL.id.equals(section)) {   // the parental controls' old address
            openAll(MenuSpec.GENERAL, null);
            menu.own.openParental();
            return;
        }
        open(section);
    }

    private void open(String section) { unlessRefused(section, () -> show(section, null)); }

    /** {@code open}, unless the device refuses the page of {@code section} now: its note. */
    private void unlessRefused(String section, Runnable open) {
        unlessRefused(() -> menu.refusal(section), n -> menu.notePage(n, section), open);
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
     * there goes back to it first (QpdPanel KeyEntry). Stock newsettings SettingTreeCell.pageBack closes the settings
     * window when its stack holds the one page an outside caller opened. TITAN Noir Max user, beta19: BACK went to the
     * card first, a second BACK closed.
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
     * settings opens (the RS30 PRO_SETTING key, stock image mode_setting). A section without its own full page opens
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
     * RS30 PRO_SETTING key): that page above the picture page on its row, so BACK goes there. Its stock refusal (the AI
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
                n -> { openSection(sec, row, null); menu.note(n, f); },
                () -> {
                    Page above = pages.behind(f);
                    if (above != null) above.setInitialFocus(-1);
                    openSection(sec, row, above);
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
        if (pro != null && onTop(pro)) PageAccess.activate(row);
        keyOpened(before);
    }

    /**
     * All settings on Picture with the focus on its first row (the stock settings window opened on a section, TITAN
     * stock); closes the menu when it is open. A model without a Picture page, or a picture page the device refuses
     * now (its note), gets the card / the note as {@link #show(String)}. The page is the one the settings button
     * opened: ONE BACK closes the menu, as the stock window (KeyEntry); a page opened from it goes back to it first.
     * TITAN Noir Max user, beta19: BACK went to the quick menu instead of back to the picture of the input.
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
            pages.loadFull(false);                            // the user's own order: its first row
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
        openSection(section, focusRow, null);
    }

    /** {@code key}'s popup, with {@code above} (a page that {@code focusRow} opens) on top: BACK leads to the row. */
    private void openSection(String key, View focusRow, Page above) {
        opens++;
        List<Page> open = new ArrayList<>();
        Page target = pages.popup(key);
        untouched = target != null && focusRow == null;
        if (target != null) {
            quick.card.remember(key);
            Page full = pages.page(key);
            if (focusRow != null && full != null && full != target && !target.rows().contains(focusRow)
                    && full.rows().contains(focusRow)) {
                target.setInitialFocus(-1);
                open.add(target);
                full.setInitialFocus(full.rows().indexOf(focusRow));
                open.add(full);
            } else {
                target.setInitialFocus(focusRow == null ? checkedIndex(target) : target.rows().indexOf(focusRow));
                open.add(target);
            }
            if (pages.isGamePopup(target)) pages.layGamePopup();
            if (above != null) open.add(above);
        }
        // the page under above keeps its row: a push stores the focus the page shows, none before it was ever shown
        Page under = above == null || open.size() < 2 ? null : open.get(open.size() - 2);
        int underRow = PageAccess.focusIndex(under);
        if (full()) {
            while (panel.pop()) { /* back to the card */ }
            for (Page p : open) panel.push(p);
            PageAccess.setFocusIndex(under, underRow);
            panel.resetAutoHide();
            return;
        }
        QpdPanel v = window(false);                             // fresh page stack each open; rows are reused
        for (Page p : open) v.push(p);                          // before the window exists: no slide
        PageAccess.setFocusIndex(under, underRow);
        quick.card.settle();
        put(v);
    }

    /** Remote brightness: the slider alone in a slim bar, closing a moment after the last key. */
    private void showBar() {
        if (quick.lamp() == null) { show(null, null); return; }
        if (ours() && panel.isBar()) panel.resetAutoHide();
        else put(window(true));
    }

    void openAll(String category, View focusRow) {
        untouched = false;
        opens++;
        pages.loadFull(false);
        List<QpdPanel.Cat> cats = new ArrayList<>();
        for (String c : spec.allSettings) {
            Page p = pages.page(c);
            if (p != null) cats.add(new QpdPanel.Cat(c, menu.s(MenuLabels.category(c)), MenuLabels.icon(c), p));
        }
        if (cats.isEmpty()) return;
        String want = category != null ? category : lastAllCat;
        int at = 0;
        for (int i = 0; i < cats.size(); i++) if (cats.get(i).key.equals(want)) at = i;
        lastAllCat = cats.get(at).key;
        quick.card.remember(MenuSpec.GENERAL);                // BACK from All settings lands on the gear
        if (full()) {
            panel.openAll(cats, at, MenuSpec.GENERAL, focusRow);
            panel.resetAutoHide();
            return;
        }
        QpdPanel v = window(false);
        v.openAll(cats, at, MenuSpec.GENERAL, focusRow);      // before the window exists: no slide
        quick.card.settle();
        put(v);
    }

    /** A new window in the colours and with the quick menu of now, not on screen yet. The one before it ends first. */
    private QpdPanel window(boolean bar) {
        leaving(panel);
        menu.opening();
        restyle(LumenTheme.palette(app));
        quick.loadChanged();
        return new QpdPanel(quick.root, quick.card, qpdHost, bar);
    }

    private void put(QpdPanel v) {
        if (showing()) host.dismiss(panel);
        panel = v;
        if (!host.show(v)) Log.w(TAG, "the menu's window could not be added");
    }

    /**
     * Another window replaces {@code old} (the brightness bar, a section opened by a remote key, All settings over the
     * bar): the editor and the picture strip of {@code old} end first, as when it closes.
     */
    private void leaving(QpdPanel old) {
        if (old == null) return;
        quick.endEditor(old);
        if (stripPanel == old) stopStrip();
    }

    private static int checkedIndex(Page p) {
        List<View> r = p.rows();
        for (int i = 0; i < r.size(); i++) {
            View v = r.get(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v instanceof CheckRow && ((CheckRow) v).isChecked()) return i;
            if (v instanceof QpdRowFrame.Radio && ((QpdRowFrame.Radio) v).radioSelected()) return i;
        }
        return -1;
    }

    // ================================================================== tiles

    /** The tile rule now (TileGate): the menu's window, the window on screen holding the card, the pencil editor. */
    private TileGate.Act tileAct() {
        QpdPanel shown = cardWindow();
        return TileGate.of(showing(), shown != null && shown != panel, quick.editor(panel) != null,
                panel != null && panel.sideSeen());
    }

    /** The host's window on screen when it is one of this menu's windows and holds the card, else null. */
    private QpdPanel cardWindow() {
        Panel cur = host.current();
        if (!(cur instanceof QpdPanel) || !cur.isShowing()) return null;
        QpdPanel q = (QpdPanel) cur;
        return q.holdsCard() ? q : null;
    }

    void onTile(String id) {
        TileGate.Act act = tileAct();
        if (act == TileGate.Act.ADOPT) {                      // the press came from the window on screen: it is ours
            QpdPanel shown = cardWindow();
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
        if (act == TileGate.Act.CLOSED) { Log.i(TAG, "tile " + id + ": the menu closed during the press"); return; }
        if (act != TileGate.Act.RUN) return;                  // the editor takes OK itself
        quick.card.remember(id);
        if (MenuSpec.GENERAL.equals(id)) { openAll(null, null); return; }
        if (MenuSpec.THEME.equals(id)) { quick.nextTheme(); return; }
        if (QuickCatalog.EDIT.equals(id)) { openEditor(); return; }
        if (quick.press(id)) return;
        FeatureId f = FeatureId.known(id);
        if (f != null) {
            switch (f) {
                case KEYSTONE_AK_NOW: menu.action(f); return;
                case EYE: menu.toggleEye(); return;
                case ZOOM:
                case ZOOM_DIGITAL:
                    if (!menu.store.open(f, () -> show(null, null))) Log.w(TAG, id + " cannot open now");   // BACK comes back here
                    return;
                case BLUETOOTH:                               // the menu's Bluetooth page, else Android's
                case NETWORK:                                 // the popup with the hotspot where it works, else Wi-Fi
                    if (!menu.setupDone(id)) return;
                    if (pages.popup(id) == null) {
                        menu.closeThen(() -> menu.openAndroid(f == FeatureId.NETWORK ? SettingsPage.NETWORK : SettingsPage.BLUETOOTH));
                        return;
                    }
                    if (f == FeatureId.NETWORK) menu.watchHotspot();
                    break;
                case SIGNAL_PANEL:
                case SENSORS_PANEL:
                    menu.screen(f);
                    return;
                case INPUT:                                   // the input picker (SourcePage), every model
                    if (!menu.setupDone(id)) return;
                    break;
                default:
                    break;
            }
        }
        openPopup(id);
    }

    /** The tile's popup beside it (RIGHT on the last tile of a row, a tile's OK, eye protection's held OK). */
    void openPopup(String id) {
        if (!showing()) return;
        String sec = QuickCatalog.PICTURE_PAGE.equals(id) ? MenuSpec.PICTURE : id;
        if (spec.hasSection(sec) && menu.refusedPage(sec)) return;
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

    // ================================================================== the picture strip

    /** The stock picture adjustment: the menu hides, a three row strip adjusts (null until first used). */
    private AdjustMode adjust;
    /** The window the strip shows in, null without one. It ends with that window. */
    private QpdPanel stripPanel;

    private AdjustMode strip() {
        if (adjust == null) adjust = new AdjustMode(app, new AdjustMode.Menu() {
            @Override public void showStrip(AdjustStrip strip) {
                if (strip != null) stripPanel = panel;
                QpdPanel in = strip == null && stripPanel != null ? stripPanel : panel;
                if (strip == null) stripPanel = null;
                if (in != null) in.showStrip(strip);
                if (strip != null && onProPages()) followReads();
            }
            @Override public List<View> pageRows() {
                Page p = panel == null ? null : panel.currentPage();
                return p == null ? Collections.emptyList() : p.rows();
            }
        }, this::adjustable);
        return adjust;
    }

    /** OK on a setting of the picture pages opens the strip (stock type 54 rows), never on the light slider. */
    private boolean adjustable(View v) {
        if (!AdjustMode.adjustableKind(v)) return false;
        FeatureId f = rows.of(v);
        if (f != null) return f != FeatureId.LAMP && f.id.startsWith(MenuSpec.PICTURE + ".");
        return onProPages() && !AddOnRows.isKey(((Row) v).key());         // a family's own professional pages are picture pages too
    }

    /** The page on screen is a professional page of the family's own, or one that was opened from it. */
    private boolean onProPages() { return pages.familyPro() != null && showing() && panel.has(pages.familyPro()); }

    private boolean following;

    /** Such a page reads for itself, the store does not hear of it: the strip shows what each of its reads brought. */
    private void followReads() {
        if (following) return;
        following = true;
        pages.familyPro().whenRead(() -> {
            following = false;
            if (!adjust.active() || !onProPages()) return;
            adjust.sync();
            if (adjust.active()) followReads();
        });
    }

    /** The strip on {@code row} from its tile: it walks the page of the full menu that has the row, else the row alone. */
    void adjust(Row row) {
        Page p = pages.with(row);
        strip().startOn(row, p == null ? Collections.singletonList(row) : p.rows());
    }

    private void stopStrip() { if (adjust != null && adjust.active()) adjust.stop(); }

    // ================================================================== keys

    private final PressAgain boostAsk = new PressAgain(BOOST_PRESS_WINDOW_MS);
    /** LEFT at the lowest brightness asks while its hint is on screen (the note's slide in and hold). */
    private final SliderOff sliderOff = new SliderOff(Theme.Motion.XGIMI_NOTIFY_SLIDE + Theme.Motion.XGIMI_NOTIFY_HOLD);

    /** Every key of the menu window, before the rows (QpdPanel.onKeyEvent). */
    private boolean onKey(KeyEvent ev) {
        int k = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, first = down && ev.getRepeatCount() == 0;
        if (down) untouched = false;                         // the user's own focus from now on
        View f = focusedView();
        boolean onLamp = rows.isLamp(f);
        int towardsStart = onLamp && ((SliderRow) f).isRtl() ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
        if (down) sliderOff.key(onLamp && k == towardsStart);    // any other key drops the light-off question
        int towardsEnd = towardsStart == KeyEvent.KEYCODE_DPAD_LEFT ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
        int sliderDir = !onLamp ? 0 : k == towardsEnd ? 1 : k == towardsStart ? -1 : 0;
        if (down) boostAsk.key(sliderDir);    // any other key drops the Boost question too
        QuickEditMode editor = quick.editor(panel);
        if (editor != null) return editor.onKey(ev);          // the pencil editor's keys
        if (pages.editor() != null && panel != null && pages.editor().onKey(ev, panel.currentPage())) return true;   // a row taken in the All settings editor
        if (strip().onKey(ev, f)) return true;                // OK on a picture setting: the strip, its UP / DOWN / OK / BACK
        // BACK while an equalizer band is being adjusted only ends adjusting
        if (f instanceof EqBandsRow && ((EqBandsRow) f).isEditing() && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE)) {
            if (ev.getAction() == KeyEvent.ACTION_UP && !ev.isCanceled()) ((EqBandsRow) f).stopEditing();
            return true;
        }
        boolean step = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (step && (f instanceof SliderRow || f instanceof ChoiceRow)) {
            FeatureId feat = rows.of(f);
            Note n = feat == null ? null : menu.store.refusal(feat, null);
            if (n != null) {                                  // stock: a locked row does not move, one note per press
                if (first) menu.note(n, feat);
                return true;
            }
            if (down) rows.stepped(f);                        // the option list the user steps through stays until commit
        }
        // leaving Boost: at "Boost" a press towards the start arms, a second one within 3 s turns it off
        if (onLamp && k == towardsStart && rows.boostOn()) {
            if (first) boostPress(-1);
            return true;
        }
        return false;
    }

    private View focusedView() {
        for (QpdSliderRow s : quick.card.sliders()) if (s.isFocused()) return s;
        View v = focused(panel == null ? null : panel.currentPage());
        return v != null ? v : rows.focused();
    }

    private static View focused(Page p) {
        if (p == null) return null;
        for (View v : p.rows()) if (v.isFocused()) return v;
        return null;
    }

    /** Boost: two presses beyond the top level to enter, two below Boost to leave. dir +1 enter, -1 leave. */
    private void boostPress(int dir) {
        if (boostAsk.press(dir, SystemClock.uptimeMillis())) {
            menu.change(FeatureId.BOOST, dir > 0 ? "on" : "off");
            return;
        }
        host.note(IconText.keys(app, menu.s(dir > 0 ? R.string.lumen_m_panel_boost_press_again
                : R.string.lumen_m_panel_boost_leave_press_again)));
    }

    /**
     * A light slider is pressed past its end. LEFT at the lowest level asks like Boost, then goes the way of the "Turn off
     * screen" row (the menu closes first). RIGHT at the top is the step to Boost, only where this projector reads it: never a
     * dead step, never past a device top below the profile's (f/5.5 and f/7 under Allow lowering brightness: the end there is
     * the stock light).
     */
    void lampEdge(SliderRow row, int dir) {
        switch (sliderOff.edge(menu.has(FeatureId.LAMP_OFF), row.isKnown() ? row.getValue() : null, row.getMin(), dir, 0,
                SystemClock.uptimeMillis())) {
            case HINT: host.note(IconText.keys(app, menu.s(R.string.lumen_m_lamp_off_press_again))); return;
            case OFF: MenuController.safe("lamp off", () -> menu.action(FeatureId.LAMP_OFF)); return;
            default: break;
        }
        if (dir > 0 && spec.boostLevel() > 0 && menu.has(FeatureId.BOOST) && "off".equals(menu.value(FeatureId.BOOST))
                && IrisRule.boostPastEnd(menu.now(), rows.lampMin(), rows.lampMax())) {
            MenuController.safe("boost", () -> boostPress(1));
        }
    }

    // ================================================================== the way back

    /**
     * After the autofocus card (R7): reopens the menu where it is now, the section page with its focused row, All
     * settings on its category, or the card; null when the menu is not the panel shown.
     */
    Runnable restorer() {
        if (!ours()) return null;
        Page top = panel.currentPage();
        if (panel.isAllMode()) {
            final String cat = panel.allCategory();
            final View r = focused(top);
            return () -> openAll(cat, r);
        }
        final String sec = top == quick.root ? null : pages.sectionOf(top);
        final View row = sec == null ? null : focused(top);
        Log.i(TAG, "restorer: " + (sec == null ? "card" : sec + (row == null ? "" : ", focused row")));
        if (FeatureId.INPUT.id.equals(sec) || FeatureId.MIRRORING.id.equals(sec)) return () -> openSection(sec, row, null);
        return () -> show(sec, row);
    }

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

    private void closed(QpdPanel p) {
        quick.endEditor(p);                                    // closed while editing: as Готово
        if (panel == p || stripPanel == p) stopStrip();       // closed while adjusting: the strip goes too
        if (p.allCategory() != null) lastAllCat = p.allCategory();
        boostAsk.cancel();
        sliderOff.cancel();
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

    private final QpdPanel.Host qpdHost = new QpdPanel.Host() {
        @Override public boolean onKey(KeyEvent ev) { return MenuWindow.this.onKey(ev); }
        @Override public void onClosed(QpdPanel p) { closed(p); }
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
            QpdTile t = k == null ? null : quick.card.tile(k);
            return t == null || t.kind == QpdTile.SMALL || t.kind == QpdTile.ROUND ? null : t.value();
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
