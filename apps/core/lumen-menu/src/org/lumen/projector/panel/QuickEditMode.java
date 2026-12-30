// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;

import org.lumen.menu.Arrow;
import org.lumen.menu.quick.Density;
import org.lumen.menu.quick.EditResult;
import org.lumen.menu.quick.Presentation;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickEditor;
import org.lumen.menu.quick.QuickItem;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.menu.quick.QuickLayoutJson;
import org.lumen.projector.R;
import org.lumen.projector.panel.QuickEditSheet.Pick;
import org.lumen.ui.KeySound;

import java.util.List;

/**
 * The editor of the quick menu (the pencil) on screen: the user's card stays on the left as a
 * live preview, the sheet is on the right. Catalogue: the menu look, the search, every item of this projector by group
 * (the card's own items and every setting of the model's full menu: В меню, Добавить, Новое),
 * Вернуть как было. OK on a card item: its inspector (looks, Переместить, Убрать из меню). Moving:
 * arrows move the item, OK puts it there, BACK puts it back. Every change goes through QuickEditor (refused when the
 * card would not fit, with a plain note); BACK in the catalogue is Готово: the menu is stored only when it changed.
 */
final class QuickEditMode {
    interface Host {
        /** Draws {@code l} on the card now (the preview). */
        void preview(QuickLayout l);
        QuickCardView card();
        MenuView panel();
        CharSequence title(String id);
        int icon(String id);
        /** The icon that a module brings for its row, a fresh copy, or null. */
        Drawable own(String id);
        CharSequence groupTitle(String group);
        void toast(int res);
        /** The editor is closed: {@code store} true writes {@code value} (null deletes the stored menu). */
        void done(boolean store, QuickLayout value);
        /** The text screen for the editor's search, {@code then} gets the text typed (false: it cannot open). */
        boolean search(String now, java.util.function.Consumer<String> then);
    }

    private enum Mode {
        /** every item of this projector by group */
        CATALOGUE,
        /** what the search found */
        FOUND,
        /** the looks of one item */
        INSPECTOR,
        /** the arrows move it on the card */
        MOVE
    }

    private static final String DENSITY = "density.", RESET = "reset", LOOK = "look.", MOVE_KEY = "move", REMOVE = "remove",
            SEARCH = "search";

    private final Context app;
    private final Host host;
    private final QuickEditor ed;
    private final QuickLayout stored, start;
    private final QuickEditSheet sheet;
    private Mode mode = Mode.CATALOGUE;
    private String selected;
    private QuickLayout beforeMove;
    private boolean moveFromAdd;
    /** The list the inspector and a move go back to: the catalogue or what the search of {@link #query} found. */
    private Mode list = Mode.CATALOGUE;
    private String query;

    QuickEditMode(Context app, Host host, QuickCatalog cat, QuickLayout defaults, QuickLayout shown, QuickLayout stored) {
        this.app = app;
        this.host = host;
        this.ed = new QuickEditor(cat, defaults, shown);
        this.stored = stored;
        this.start = shown;
        this.sheet = new QuickEditSheet(app);
    }

    void start() {
        host.panel().showSide(sheet);
        host.preview(ed.layout());
        showCatalogue(null);
    }

    private CharSequence s(int res) { return app.getText(res); }

    private QuickCardView card() { return host.card(); }

    /** The menu sits on the right (MenuLook): the sheet is left of the card, so LEFT / RIGHT swap between them. */
    private boolean right() { return host.panel().isRight(); }

    // ------------------------------------------------------------------ keys

    /** Every key while the editor shows (BACK comes through {@link #onBack}); true = done here. */
    boolean onKey(KeyEvent ev) {
        int k = ev.getKeyCode();
        Arrow dir = Arrow.of(k);
        boolean ok = KeySound.isOk(k), down = ev.getAction() == KeyEvent.ACTION_DOWN;
        boolean pressed = ok && ev.getAction() == KeyEvent.ACTION_UP && !ev.isCanceled();
        if (!ok && dir == null) return false;
        if (mode == Mode.MOVE) {
            if (dir != null && down) move(dir);
            if (pressed) drop();
            return true;
        }
        if (card().findFocus() != null) {
            if (dir != null && down) cardMove(dir);
            String key = pressed ? card().focusedKey() : null;
            if (key != null) select(key);
            return true;
        }
        if (dir != null) {
            if (down) sheetMove(dir);
            return true;
        }
        if (sheet.findFocus() != null) return false;          // OK: the focused pick runs itself
        focusSheet(null);
        return true;
    }

    private void cardMove(Arrow dir) {
        QuickCardView c = card();
        int[] at = c.focusedCell();
        if (at == null) { c.focusRemembered(); return; }
        MenuLayout.Step to = MenuLayout.move(c.rows(), at[0], at[1], dir, k -> false, k -> false, false, c::span);
        if (to == null) {
            if (dir.toward(right()) == Arrow.RIGHT) focusSheet(null);   // the key towards the sheet
            return;
        }
        View v = c.cell(c.rows().get(to.row()).get(to.col()));
        if (v != null) v.requestFocus();
    }

    private void sheetMove(Arrow dir) {
        View f = sheet.findFocus();
        if (f == null) { focusSheet(null); return; }
        int fd = switch (dir) {
            case UP -> View.FOCUS_UP;
            case DOWN -> View.FOCUS_DOWN;
            case LEFT -> View.FOCUS_LEFT;
            case RIGHT -> View.FOCUS_RIGHT;
        };
        View n = android.view.FocusFinder.getInstance().findNextFocus(sheet, f, fd);   // inside the sheet only
        if (n != null) { n.requestFocus(fd); return; }
        if (dir.toward(right()) == Arrow.LEFT) {         // the key towards the card
            if (selected != null && card().cell(selected) != null) card().cell(selected).requestFocus();
            else card().focusRemembered();
        }
    }

    private void focusSheet(String key) {
        View v = key == null ? null : sheet.pick(key);
        if (v == null) v = sheet.first();
        if (v != null) v.requestFocus();
    }

    /** BACK: the move goes back, the inspector closes, the catalogue is Готово. */
    boolean onBack() {
        switch (mode) {
            case MOVE -> cancelMove();
            case INSPECTOR -> {
                String was = selected;
                letGo();
                View v = was == null || list != Mode.CATALOGUE ? null : card().cell(was);
                if (v != null) v.requestFocus();
            }
            case FOUND -> showCatalogue(SEARCH);
            case CATALOGUE -> finish();
        }
        return true;
    }

    /** The item is not chosen any more: the list it was taken from, on its line. */
    private void letGo() {
        String was = selected;
        card().unmark();
        selected = null;
        backToList(was);
    }

    // ------------------------------------------------------------------ catalogue
    /** One item of a list: its icon and name, В меню or Добавить; OK adds it or opens its inspector. */
    private Pick itemPick(QuickItem it, boolean isNew) {
        Pick p = new Pick(app, Pick.Style.ROW, it.id, host.icon(it.id), host.title(it.id), null);
        p.own = host.own(it.id);
        p.badge = ed.inMenu(it.id) ? Pick.Badge.IN_MENU : Pick.Badge.ADD;
        if (isNew) p.newText = s(R.string.lumen_qe_new);
        p.onOk = () -> { if (ed.inMenu(it.id)) select(it.id); else add(it.id); };
        return p;
    }

    /** The list the inspector or a move came from, the focus on {@code key}. */
    private void backToList(String key) {
        if (list == Mode.FOUND) showRows(key);
        else showCatalogue(key);
    }

    // ------------------------------------------------------------------ the search
    /** The items the search of {@link #query} found, by group ("memc" finds Motion smoothing). */
    private void showRows(String focusKey) {
        mode = list = Mode.FOUND;
        sheet.clear();
        List<QuickItem> items = ed.catalog().find(query, host::title);
        sheet.head.set(R.drawable.lumen_ic_search, s(R.string.lumen_qe_search_title), query, s(R.string.lumen_qe_edit));
        card().setHeading(s(R.string.lumen_qe_your_menu), s(R.string.lumen_qe_hint_select));
        if (items.isEmpty()) sheet.note(sheet.list, s(R.string.lumen_qe_nothing));
        String shown = null;
        for (QuickItem it : items) {
            if (!it.group.equals(shown)) sheet.label(sheet.list, host.groupTitle(shown = it.group), true);
            sheet.add(sheet.list, itemPick(it, false));
        }
        keys(s(R.string.lumen_qe_back));
        sheet.post(() -> focusSheet(focusKey));
    }

    /** The text screen; the words typed show the items they find (nothing typed: the whole list again). */
    private void search() {
        if (!host.search(query, text -> {
            if (host.panel() == null || !host.panel().hasSide() || mode != Mode.CATALOGUE && mode != Mode.FOUND) return;   // the editor closed meanwhile
            query = text == null || text.trim().isEmpty() ? null : text.trim();
            if (query == null) showCatalogue(SEARCH);
            else showRows(null);
        })) host.toast(R.string.lumen_m_toast_failed);
    }

    private void keys(CharSequence back) {
        sheet.keys.set(s(R.string.lumen_qe_select), back);
        sheet.bottom.addView(sheet.keys, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void showCatalogue(String focusKey) {
        mode = list = Mode.CATALOGUE;
        sheet.clear();
        sheet.head.set(0, s(R.string.lumen_qe_edit), s(R.string.lumen_qe_subtitle), null);
        card().setHeading(s(R.string.lumen_qe_your_menu), s(R.string.lumen_qe_hint_select));
        sheet.label(sheet.top, s(R.string.lumen_qe_density), false);
        LinearLayout pair = sheet.pair(sheet.top);
        for (Density d : Density.values()) {
            boolean tiles = d == Density.TILES;
            Pick p = new Pick(app, Pick.Style.CARD, DENSITY + d.token,
                    tiles ? R.drawable.lumen_ic_tiles : R.drawable.lumen_ic_list, s(tiles ? R.string.lumen_qe_tiles : R.string.lumen_qe_list),
                    s(tiles ? R.string.lumen_qe_tiles_sub : R.string.lumen_qe_list_sub));
            p.checked = ed.layout().density == d;
            p.onOk = () -> density(d);
            sheet.add(pair, p);
        }
        sheet.label(sheet.top, s(R.string.lumen_qe_show), false);
        Pick find = new Pick(app, Pick.Style.ROW, SEARCH, R.drawable.lumen_ic_search,
                s(R.string.lumen_qe_search_title), query);
        find.onOk = this::search;
        sheet.add(sheet.list, find);
        for (String g : ed.catalog().groups()) {           // every setting of the full menu, by category
            sheet.label(sheet.list, host.groupTitle(g), true);
            for (QuickItem it : ed.catalog().group(g)) sheet.add(sheet.list, itemPick(it, QuickEditor.isNew(stored, it.id)));
        }
        Pick reset = new Pick(app, Pick.Style.PILL, RESET, R.drawable.lumen_ic_restore,
                s(R.string.lumen_qe_reset), null);
        reset.onOk = this::reset;
        sheet.add(sheet.bottom, reset);
        keys(s(R.string.lumen_qe_done));
        if (focusKey != null) sheet.post(() -> focusSheet(focusKey));
    }

    private void density(Density d) {
        EditResult r = ed.setDensity(d);
        if (r == EditResult.FULL) { host.toast(d == Density.LIST ? R.string.lumen_qe_list_full : R.string.lumen_qe_full); return; }
        host.preview(ed.layout());
        showCatalogue(DENSITY + d.token);
    }

    private void reset() {
        ed.reset();
        host.preview(ed.layout());
        showCatalogue(RESET);
    }

    private void add(String id) {
        QuickLayout before = ed.layout();
        EditResult r = ed.add(id);
        if (r == EditResult.FULL) { host.toast(R.string.lumen_qe_full); return; }
        if (r != EditResult.DONE) return;
        host.preview(ed.layout());
        selected = id;
        beforeMove = before;
        moveFromAdd = true;
        startMove(before);
    }

    // ------------------------------------------------------------------ inspector
    private void select(String id) {
        if (ed.catalog().get(id) == null) return;
        selected = id;
        mode = Mode.INSPECTOR;
        card().setMark(id, CardTile.Mark.SELECTED);
        showInspector(null);
    }

    private static int lookName(Presentation p) {
        switch (p) {
            case SLIDER: return R.string.lumen_qe_slider;
            case WIDE: return R.string.lumen_qe_wide;
            case SMALL: return R.string.lumen_qe_small;
            case ROUND: return R.string.lumen_qe_round;
            default: return R.string.lumen_qe_footer;
        }
    }

    private static int lookLine(Presentation p) {
        switch (p) {
            case SLIDER: return R.string.lumen_qe_slider_sub;
            case WIDE: return R.string.lumen_qe_wide_sub;
            case SMALL: return R.string.lumen_qe_small_sub;
            case ROUND: return R.string.lumen_qe_round_sub;
            default: return R.string.lumen_qe_footer_sub;
        }
    }

    private void showInspector(String focusKey) {
        mode = Mode.INSPECTOR;
        QuickItem it = ed.catalog().get(selected);
        Presentation now = ed.look(selected);
        sheet.clear();
        sheet.head.set(host.icon(selected), host.title(selected),
                now == null ? null : app.getString(R.string.lumen_qe_now, app.getString(lookName(now))), s(R.string.lumen_qe_edit));
        sheet.head.own(host.own(selected));
        card().setHeading(s(R.string.lumen_qe_your_menu), s(R.string.lumen_qe_preview));
        sheet.label(sheet.top, s(R.string.lumen_qe_how), false);
        LinearLayout pair = null;
        int n = 0;
        for (Presentation p : it.allowed()) {
            if (n++ % 2 == 0) pair = sheet.pair(sheet.list);
            Pick c = new Pick(app, Pick.Style.LOOK, LOOK + p.token, 0, s(lookName(p)), s(lookLine(p)));
            c.preview = p;
            c.checked = p == now;
            c.onOk = () -> look(p);
            sheet.add(pair, c);
        }
        sheet.endPair(pair);
        if (it.allows(Presentation.SLIDER)) sheet.note(sheet.list, s(R.string.lumen_qe_panel_note));
        sheet.label(sheet.list, s(R.string.lumen_qe_place), false);
        Pick mv = new Pick(app, Pick.Style.ROW, MOVE_KEY, R.drawable.lumen_ic_move, s(R.string.lumen_qe_move), null);
        mv.onOk = () -> { moveFromAdd = false; startMove(ed.layout()); };
        sheet.add(sheet.list, mv);
        if (it.pinned()) {
            sheet.note(sheet.list, s(R.string.lumen_qe_pinned));
        } else {
            Pick rm = new Pick(app, Pick.Style.ROW, REMOVE, R.drawable.lumen_ic_remove,
                    s(R.string.lumen_qe_remove), null);
            rm.onOk = this::remove;
            sheet.add(sheet.list, rm);
        }
        keys(s(R.string.lumen_qe_back));
        String want = focusKey != null ? focusKey : now == null ? null : LOOK + now.token;
        sheet.post(() -> focusSheet(want));
    }

    private void look(Presentation p) {
        EditResult r = ed.setLook(selected, p);
        if (r == EditResult.FULL) { host.toast(R.string.lumen_qe_full); return; }
        if (r != EditResult.DONE) return;
        host.preview(ed.layout());
        card().setMark(selected, CardTile.Mark.SELECTED);
        showInspector(LOOK + p.token);
    }

    private void remove() {
        String was = selected;
        if (ed.remove(selected) != EditResult.DONE) return;
        card().unmark();
        selected = null;
        host.preview(ed.layout());
        backToList(was);
    }

    // ------------------------------------------------------------------ move
    private void startMove(QuickLayout before) {
        beforeMove = before;
        mode = Mode.MOVE;
        sheet.clear();
        sheet.head.set(0, s(R.string.lumen_qe_moving), app.getString(R.string.lumen_qe_move_line, host.title(selected)),
                s(R.string.lumen_qe_edit));
        card().setHeading(s(R.string.lumen_qe_moving), app.getString(R.string.lumen_qe_move_new_place, host.title(selected)));
        sheet.legend(sheet.top, s(R.string.lumen_qe_move_keys), R.drawable.lumen_ic_key_left, R.drawable.lumen_ic_key_right,
                R.drawable.lumen_ic_key_up, R.drawable.lumen_ic_key_down);
        sheet.legend(sheet.top, s(R.string.lumen_qe_put), "OK");
        sheet.legend(sheet.top, s(R.string.lumen_qe_move_cancel), R.drawable.lumen_ic_arrow_back);
        sheet.note(sheet.top, s(R.string.lumen_qe_move_hint));
        markMoving();
    }

    private void markMoving() {
        card().setMark(selected, CardTile.Mark.MOVING);
        View v = card().cell(selected);
        if (v != null) v.requestFocus();
        else card().post(() -> { View w = card().cell(selected); if (w != null) w.requestFocus(); });
    }

    private void move(Arrow dir) {
        EditResult r = ed.move(selected, dir);
        if (r == EditResult.FULL) { host.toast(R.string.lumen_qe_full); return; }
        if (r != EditResult.DONE) return;
        host.preview(ed.layout());
        markMoving();
    }

    private void drop() {
        if (moveFromAdd) {
            letGo();
            return;
        }
        card().setMark(selected, CardTile.Mark.SELECTED);
        showInspector(MOVE_KEY);
    }

    private void cancelMove() {
        ed.restore(beforeMove);
        host.preview(ed.layout());
        drop();
    }

    // ------------------------------------------------------------------ done
    /** The menu window closes while editing: a move goes back, the rest is kept as with Готово. */
    void close() {
        if (mode == Mode.MOVE) {
            ed.restore(beforeMove);
            mode = Mode.INSPECTOR;
        }
        finish();
    }

    private void finish() {
        host.panel().hideSide();
        card().setHeading(null, null);
        card().unmark();
        if (ed.wasReset()) {
            host.done(stored != null, null);
            return;
        }
        if (!ed.layout().sameMenu(start)) {
            host.done(true, ed.toStore(stored));
            return;
        }
        if (stored != null && !stored.seen.containsAll(ed.catalog().ids())) {   // the Новое marks were seen
            host.done(true, QuickLayoutJson.toStore(stored, ed.layout(), ed.catalog()));
            return;
        }
        host.done(false, null);
    }
}
