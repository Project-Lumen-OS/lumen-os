// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.text.TextUtils;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import org.lumen.menu.Arrow;
import org.lumen.menu.quick.Density;
import org.lumen.menu.quick.EditResult;
import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.Presentation;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickEditor;
import org.lumen.menu.quick.QuickItem;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.projector.R;
import org.lumen.projector.panel.QuickEditSheet.Pick;
import org.lumen.ui.KeySound;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The editor of the quick menu (the pencil) on screen: the user's card stays on the left as a
 * live preview, the sheet is on the right. Catalogue: the menu look, the search, what people add most, then every item of this projector by group
 * (the inputs, the apps, the card's own items and every setting of the model's full menu: В меню, Добавить, Новое),
 * Вернуть как было. OK on a card item, or a held OK on it while the menu is just open: its inspector (Переместить, Убрать из меню, its looks).
 * Moving: arrows move the item, OK puts it there, BACK puts it back. An item that has no room on the card comes in the place of the tile that
 * the user chooses then. Every change goes through QuickEditor; BACK in the catalogue is Готово: the menu is stored only when it changed.
 */
final class QuickEditMode {
    interface Host {
        /** Draws {@code l} on the card now (the preview). */
        void preview(QuickLayout l);
        QuickCardView card();
        MenuView panel();
        CharSequence title(String id);
        TileIcon icon(String id);
        CharSequence groupTitle(String group);
        void toast(int res);
        /** The list of all items shows from now on: {@link #offer} brings those that are still being read. */
        void listed();
        /** The editor is closed: {@code store} true writes {@code value} (null deletes the stored menu). The tile {@code focus} has the focus then. */
        void done(boolean store, QuickLayout value, String focus);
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
        MOVE,
        /** the arrows choose the tile whose place it takes on a full card */
        REPLACE
    }

    /** The key of a line: that of its item, with {@link #OFTEN} in the short group at the top, or one of these. */
    private static final String DENSITY = "density.", RESET = "reset", LOOK = "look.", MOVE_KEY = "move", REMOVE = "remove",
            SEARCH = "search", OFTEN = "often.";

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
    /** The line of the list that the focus comes back to from the card, a move or the inspector; null: it came from the tile. */
    private String line;
    /** The same in the inspector, where a look at the card leads back to. */
    private String inspected;
    /** The line for after an item was added: the next one of the short group, else its own. */
    private String next;
    /** The editor is there for one tile alone (a held OK, the Store): BACK from it ends the editor. */
    private boolean single;
    /** The tile with the focus at the end: the pencil, or the one that the editor is there for. */
    private String home = QuickCatalog.EDIT;
    private boolean listed;
    /** The parts of the list on screen by group, {@link #OFTEN} is the short one. */
    private final Map<String, LinearLayout> parts = new LinkedHashMap<>();
    /** Whether an item of the kind has room, asked once for a list. */
    private final Map<ItemKind, Boolean> room = new EnumMap<>(ItemKind.class);

    QuickEditMode(Context app, Host host, QuickCatalog cat, QuickLayout defaults, QuickLayout shown, QuickLayout stored) {
        this.app = app;
        this.host = host;
        this.ed = new QuickEditor(cat, defaults, shown);
        this.stored = stored;
        this.start = shown;
        this.sheet = new QuickEditSheet(app);
    }

    /** The pencil: the list, on what people add most. */
    void start() {
        open();
        showCatalogue(null);
        sheet.post(() -> focusSheet(sheet.nextGroup(null)));
    }

    /** A held OK on the tile {@code id}. */
    void startOn(String id) {
        open();
        home = id;
        single = true;
        select(id, null);
        if (selected == null) showCatalogue(SEARCH);           // it went just now, with its module
    }

    /** The Store brings {@code id} and the card has no room for it. */
    void startReplacing(String id) {
        open();
        home = id;
        single = true;
        replaceWith(id);
    }

    private void open() {
        host.panel().showSide(sheet);
        host.preview(ed.layout());
    }

    /** Other items can be had now. The groups on screen that have them are filled anew, and the focus stays on its line. */
    void offer(QuickCatalog now) {
        ed.offer(now);
        if (mode != Mode.CATALOGUE && mode != Mode.FOUND) return;     // the next list has them
        String at = sheet.focused();
        if (mode == Mode.FOUND) { showRows(at); return; }
        for (String g : parts.keySet()) if (!stands(g)) fill(g);
        if (at == null) return;
        if (!at.equals(sheet.focused())) focusSheet(at);
        sheet.keepInSight();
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
            if (pressed) drop(true);
            return true;
        }
        if (mode == Mode.REPLACE || card().findFocus() != null) {
            if (dir != null && down) cardMove(dir);
            String key = pressed ? card().focusedKey() : null;
            if (key != null && mode == Mode.REPLACE) replace(key);
            else if (key != null) select(key, null);
            return true;
        }
        if (dir != null) {
            if (down) sheetMove(dir, ev.getRepeatCount() == 0);
            return true;
        }
        if (sheet.findFocus() != null) return false;          // OK: the focused pick runs itself
        focusSheet((String) null);
        return true;
    }

    /** The lines of the card for the arrows: while a tile is chosen to go, only what can go. */
    private List<List<String>> cells() {
        if (mode != Mode.REPLACE) return card().rows();
        List<List<String>> out = new ArrayList<>();
        for (List<String> row : card().rows()) {
            List<String> can = row.stream().filter(k -> ed.canReplace(k, selected)).toList();
            if (out.isEmpty() || !can.isEmpty()) out.add(can);   // the top row stays the first one, also without a button
        }
        return out;
    }

    private void cardMove(Arrow dir) {
        QuickCardView c = card();
        List<List<String>> rows = cells();
        String key = c.focusedKey();
        int at = 0;
        while (at < rows.size() && !rows.get(at).contains(key == null ? "" : key)) at++;
        if (at == rows.size()) { c.focusRemembered(); return; }
        MenuLayout.Step to = MenuLayout.move(rows, at, rows.get(at).indexOf(key), dir, k -> false, k -> false, false, c::span);
        if (to != null) focusTile(rows.get(to.row()).get(to.col()));
        else if (mode != Mode.REPLACE && dir.toward(right()) == Arrow.RIGHT) focusSheet(mode == Mode.INSPECTOR ? inspected : line);   // the key towards the sheet
    }

    private void focusTile(String key) {
        card().remember(key);
        View v = card().cell(key);
        if (v != null) v.requestFocus();
        if (mode == Mode.REPLACE) card().setHeading(s(R.string.lumen_qe_replace_title), app.getString(R.string.lumen_qe_replace_line, host.title(selected), host.title(key)));
    }

    private void sheetMove(Arrow dir, boolean fresh) {
        View f = sheet.findFocus();
        if (f == null) { focusSheet((String) null); return; }
        int fd = switch (dir) {
            case UP -> View.FOCUS_UP;
            case DOWN -> View.FOCUS_DOWN;
            case LEFT -> View.FOCUS_LEFT;
            case RIGHT -> View.FOCUS_RIGHT;
        };
        // LEFT and RIGHT only between two cards of one line: from a row they would find the button at the bottom, which is narrower
        View n = FocusFinder.getInstance().findNextFocus(dir.sideways() ? (ViewGroup) f.getParent() : sheet, f, fd);
        if (n != null) { n.requestFocus(fd); return; }
        if (dir.toward(right()) == Arrow.LEFT) {         // the key towards the card
            if (mode == Mode.INSPECTOR) inspected = sheet.focused();
            else line = sheet.focused();
            if (selected != null && card().cell(selected) != null) card().cell(selected).requestFocus();
            else card().focusRemembered();
        } else if (mode == Mode.CATALOGUE || mode == Mode.FOUND) beyond(dir, f, fresh);
    }

    /**
     * No line lies that way: the key away from the card goes to the next group, behind the last one to Reset. From there it goes round, as UP and DOWN
     * do at the ends, but not while a key is held: it rests at the end instead of running through the list again and again.
     */
    private void beyond(Arrow dir, View from, boolean fresh) {
        Pick reset = sheet.pick(RESET), on = !dir.sideways() || from == reset ? null : sheet.nextGroup(from);
        if (on == null && dir.sideways() && from != reset) on = reset;
        if (on == null && !fresh) return;
        focusSheet(on != null ? on : dir == Arrow.UP ? reset : dir == Arrow.DOWN ? null : sheet.nextGroup(null));
    }

    /** Null: the first line. */
    private void focusSheet(Pick p) {
        View v = p != null ? p : sheet.first();
        if (v != null) v.requestFocus();
    }

    /** The line {@code key}; an item that has left the short group has its line further down. */
    private void focusSheet(String key) {
        Pick p = key == null ? null : sheet.pick(key);
        focusSheet(p == null && key != null && key.startsWith(OFTEN) ? sheet.pick(key.substring(OFTEN.length())) : p);
    }

    /** BACK: the move goes back, a full card stays as it is, the inspector closes, the catalogue is Готово. */
    boolean onBack() {
        switch (mode) {
            case MOVE -> {
                ed.restore(beforeMove);
                host.preview(ed.layout());
                drop(false);
            }
            case REPLACE -> { if (single) finish(); else letGo(line); }
            case INSPECTOR -> {
                if (single) { finish(); break; }
                String was = selected;
                letGo(line);
                if (line == null) focusTile(was);
            }
            case FOUND -> showCatalogue(SEARCH);
            case CATALOGUE -> finish();
        }
        return true;
    }

    /** The item is not chosen any more: the list it was taken from, on the line {@code key}. */
    private void letGo(String key) {
        card().unmark();
        selected = null;
        single = false;
        if (list == Mode.FOUND) showRows(key);
        else showCatalogue(key);
    }

    // ------------------------------------------------------------------ catalogue
    /** One item of a list: its icon and name, В меню, Добавить or Заменить. OK adds it or opens its inspector; {@code then}: the line after it was added. */
    private Pick itemPick(String key, QuickItem it, String then) {
        Pick p = new Pick(app, Pick.Style.ROW, key, host.icon(it.id), host.title(it.id), null);
        boolean in = ed.inMenu(it.id);
        p.badge = in ? Pick.Badge.IN_MENU : room.computeIfAbsent(it.kind, ed::room) ? Pick.Badge.ADD : Pick.Badge.REPLACE;
        p.onOk = () -> {
            line = key;
            next = then;
            if (in) select(it.id, key);
            else add(it.id);
        };
        return p;
    }

    // ------------------------------------------------------------------ the search
    /** The items the search of {@link #query} found, by group ("memc" finds Motion smoothing). */
    private void showRows(String focusKey) {
        mode = list = Mode.FOUND;
        room.clear();
        sheet.clear();
        List<QuickItem> items = ed.catalog().find(query, host::title);
        sheet.head.set(TileIcon.of(R.drawable.lumen_ic_search), s(R.string.lumen_qe_search_title), query, s(R.string.lumen_qe_edit));
        card().setHeading(s(R.string.lumen_qe_your_menu), s(R.string.lumen_qe_hint_select));
        if (items.isEmpty()) sheet.note(sheet.list, s(R.string.lumen_qe_nothing));
        String shown = null;
        LinearLayout part = null;
        for (QuickItem it : items) {
            if (!it.group.equals(shown)) sheet.label(part = sheet.section(), host.groupTitle(shown = it.group), true);
            sheet.add(part, itemPick(it.id, it, it.id));
        }
        keys(s(R.string.lumen_qe_back));
        if (focusKey != null) sheet.post(() -> focusSheet(focusKey));
    }

    /** The text screen; the words typed show the items they find (nothing typed: the whole list again). */
    private void search() {
        if (!host.search(query, text -> {
            if (host.panel() == null || !host.panel().hasSide() || mode != Mode.CATALOGUE && mode != Mode.FOUND) return;   // the editor closed meanwhile
            query = text == null || text.trim().isEmpty() ? null : text.trim();
            if (query == null) showCatalogue(SEARCH);
            else {
                showRows(null);
                sheet.post(() -> focusSheet((String) null));
            }
        })) host.toast(R.string.lumen_m_toast_failed);
    }

    private void keys(CharSequence back) {
        sheet.keys.set(s(R.string.lumen_qe_select), back);
        sheet.bottom.addView(sheet.keys, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void showCatalogue(String focusKey) {
        mode = list = Mode.CATALOGUE;
        if (!listed) {
            listed = true;
            host.listed();
        }
        room.clear();
        sheet.clear();
        sheet.head.set(TileIcon.NONE, s(R.string.lumen_qe_edit), s(R.string.lumen_qe_subtitle), null);
        card().setHeading(s(R.string.lumen_qe_your_menu), s(R.string.lumen_qe_hint_select));
        sheet.label(sheet.top, s(R.string.lumen_qe_density), false);
        LinearLayout pair = sheet.pair(sheet.top);
        for (Density d : Density.values()) {
            boolean tiles = d == Density.TILES;
            Pick p = new Pick(app, Pick.Style.CARD, DENSITY + d.token,
                    TileIcon.of(tiles ? R.drawable.lumen_ic_tiles : R.drawable.lumen_ic_list), s(tiles ? R.string.lumen_qe_tiles : R.string.lumen_qe_list),
                    s(tiles ? R.string.lumen_qe_tiles_sub : R.string.lumen_qe_list_sub));
            p.checked = ed.layout().density == d;
            p.onOk = () -> density(d);
            sheet.add(pair, p);
        }
        sheet.legend(sheet.top, s(R.string.lumen_qe_next), right() ? R.drawable.lumen_ic_key_left : R.drawable.lumen_ic_key_right);
        Pick find = new Pick(app, Pick.Style.ROW, SEARCH, TileIcon.of(R.drawable.lumen_ic_search),
                s(R.string.lumen_qe_search_title), query);
        find.onOk = this::search;
        sheet.add(sheet.list, find);
        parts.clear();
        parts.put(OFTEN, sheet.section());
        for (String g : ed.catalog().order()) parts.put(g, sheet.section());
        parts.keySet().forEach(this::fill);
        Pick reset = new Pick(app, Pick.Style.PILL, RESET, TileIcon.of(R.drawable.lumen_ic_restore),
                s(R.string.lumen_qe_reset), null);
        reset.onOk = this::reset;
        sheet.add(sheet.bottom, reset);
        keys(s(R.string.lumen_qe_done));
        if (focusKey != null) sheet.post(() -> focusSheet(focusKey));
    }

    private List<QuickItem> items(String group) { return group.equals(OFTEN) ? ed.often(stored) : ed.catalog().group(group); }

    /** The key of an item's line in {@code group}. */
    private static String key(String group, QuickItem it) { return group.equals(OFTEN) ? OFTEN + it.id : it.id; }

    /**
     * The lines of {@code group}, nothing when it has none. An added item leaves the short group, so the focus goes on to the one behind it: several
     * come on the card one after the other.
     */
    private void fill(String group) {
        LinearLayout part = parts.get(group);
        part.removeAllViews();
        List<QuickItem> items = items(group);
        boolean often = group.equals(OFTEN);
        if (!items.isEmpty()) sheet.label(part, often ? s(R.string.lumen_qe_often) : host.groupTitle(group), true);
        for (int i = 0; i < items.size(); i++) {
            QuickItem it = items.get(i);
            int behind = !often ? i : i + 1 < items.size() ? i + 1 : Math.max(0, i - 1);
            Pick p = itemPick(key(group, it), it, key(group, items.get(behind)));
            if (!often && QuickEditor.isNew(stored, it)) p.newText = s(R.string.lumen_qe_new);
            sheet.add(part, p);
        }
    }

    /** The lines of {@code group} on screen are those that it has now. */
    private boolean stands(String group) {
        LinearLayout part = parts.get(group);
        List<QuickItem> items = items(group);
        if (Math.max(0, part.getChildCount() - 1) != items.size()) return false;      // the first one is the heading
        for (int i = 0; i < items.size(); i++) {
            Pick p = (Pick) part.getChildAt(i + 1);
            String id = items.get(i).id;
            if (!p.key.equals(key(group, items.get(i))) || !p.picture.equals(host.icon(id)) || !TextUtils.equals(p.title, host.title(id))) return false;
        }
        return true;
    }

    private void density(Density d) {
        EditResult r = ed.setDensity(d);
        if (r == EditResult.FULL) { host.toast(d == Density.LIST ? R.string.lumen_qe_list_full : R.string.lumen_qe_no_room); return; }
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
        if (r == EditResult.FULL) { replaceWith(id); return; }
        if (r != EditResult.DONE) return;
        host.preview(ed.layout());
        selected = id;
        moveFromAdd = true;
        startMove(before);
    }

    // ------------------------------------------------------------------ a full card
    /** The card has no room for {@code id}: it comes in the place of the tile that the user chooses, from the last one on. Nothing changes before OK. */
    private void replaceWith(String id) {
        Mode was = mode;
        selected = id;
        mode = Mode.REPLACE;
        String last = null;
        for (List<String> row : cells()) for (String k : row) if (last == null || !card().isSlider(k)) last = k;
        if (last == null) {                                    // nothing on the card is as tall as it needs
            mode = was;
            selected = null;
            host.toast(R.string.lumen_qe_no_room);
            if (single) finish();
            return;
        }
        sheet.clear();
        sheet.head.set(host.icon(id), host.title(id), null, s(R.string.lumen_qe_edit));
        sheet.note(sheet.top, s(R.string.lumen_qe_full));
        sheet.legend(sheet.top, s(R.string.lumen_qe_replace_keys), R.drawable.lumen_ic_key_left, R.drawable.lumen_ic_key_right,
                R.drawable.lumen_ic_key_up, R.drawable.lumen_ic_key_down);
        sheet.legend(sheet.top, s(R.string.lumen_qe_replace), "OK");
        sheet.legend(sheet.top, s(R.string.lumen_cancel), R.drawable.lumen_ic_arrow_back);
        sheet.note(sheet.top, s(R.string.lumen_qe_replace_note));
        focusTile(last);
    }

    private void replace(String old) {
        if (ed.replace(old, selected) != EditResult.DONE) return;
        host.preview(ed.layout());
        if (single) finish();
        else letGo(next);
    }

    // ------------------------------------------------------------------ inspector
    /** {@code from}: the line of the list, null: the tile itself. */
    private void select(String id, String from) {
        if (ed.catalog().get(id) == null) return;
        selected = id;
        line = from;
        card().setMark(id, CardTile.Mark.SELECTED);
        showInspector(MOVE_KEY);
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
        QuickItem it = ed.catalog().get(selected);
        if (it == null) { letGo(line); return; }               // an app that was removed in between
        mode = Mode.INSPECTOR;
        Presentation now = ed.look(selected);
        sheet.clear();
        sheet.head.set(host.icon(selected), host.title(selected),
                now == null ? null : app.getString(R.string.lumen_qe_now, app.getString(lookName(now))), s(R.string.lumen_qe_edit));
        card().setHeading(s(R.string.lumen_qe_your_menu), s(R.string.lumen_qe_preview));
        Pick mv = new Pick(app, Pick.Style.ROW, MOVE_KEY, TileIcon.of(R.drawable.lumen_ic_move), s(R.string.lumen_qe_move), null);
        mv.onOk = () -> { moveFromAdd = false; startMove(ed.layout()); };
        sheet.add(sheet.list, mv);
        if (it.pinned()) {
            sheet.note(sheet.list, s(R.string.lumen_qe_pinned));
        } else {
            Pick rm = new Pick(app, Pick.Style.ROW, REMOVE, TileIcon.of(R.drawable.lumen_ic_remove),
                    s(R.string.lumen_qe_remove), null);
            rm.onOk = this::remove;
            sheet.add(sheet.list, rm);
        }
        sheet.label(sheet.list, s(R.string.lumen_qe_how), false);
        LinearLayout pair = null;
        int n = 0;
        for (Presentation p : it.allowed()) {
            if (n++ % 2 == 0) pair = sheet.pair(sheet.list);
            Pick c = new Pick(app, Pick.Style.LOOK, LOOK + p.token, TileIcon.NONE, s(lookName(p)), s(lookLine(p)));
            c.preview = p;
            c.checked = p == now;
            c.onOk = () -> look(p);
            sheet.add(pair, c);
        }
        sheet.endPair(pair);
        if (it.allows(Presentation.SLIDER)) sheet.note(sheet.list, s(R.string.lumen_qe_panel_note));
        keys(s(single ? R.string.lumen_qe_done : R.string.lumen_qe_back));
        sheet.post(() -> focusSheet(focusKey));
    }

    private void look(Presentation p) {
        EditResult r = ed.setLook(selected, p);
        if (r == EditResult.FULL) { host.toast(R.string.lumen_qe_no_room); return; }
        if (r != EditResult.DONE) return;
        host.preview(ed.layout());
        card().setMark(selected, CardTile.Mark.SELECTED);
        showInspector(LOOK + p.token);
    }

    /** The item leaves the card, and the list opens on it: one more OK brings it back. */
    private void remove() {
        String was = selected;
        int at = ed.layout().indexOf(was);
        if (ed.remove(was) != EditResult.DONE) return;
        if (single) home = ed.layout().items.get(Math.min(at, ed.layout().items.size() - 1)).id;       // the one in its place
        host.preview(ed.layout());
        letGo(OFTEN + was);
    }

    // ------------------------------------------------------------------ move
    private void startMove(QuickLayout before) {
        beforeMove = before;
        mode = Mode.MOVE;
        sheet.clear();
        sheet.head.set(TileIcon.NONE, s(R.string.lumen_qe_moving), app.getString(R.string.lumen_qe_move_line, host.title(selected)),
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
        if (r == EditResult.FULL) { host.toast(R.string.lumen_qe_no_room); return; }
        if (r != EditResult.DONE) return;
        host.preview(ed.layout());
        markMoving();
    }

    /** The move ends, on its new place or ({@code there} false) where it was. */
    private void drop(boolean there) {
        if (moveFromAdd) {
            letGo(there ? next : line);
            return;
        }
        card().setMark(selected, CardTile.Mark.SELECTED);
        showInspector(MOVE_KEY);
    }

    // ------------------------------------------------------------------ done
    /** The menu window closes while editing: a move goes back, the rest is kept as with Готово. */
    void close() {
        if (mode == Mode.MOVE) ed.restore(beforeMove);
        finish();
    }

    private void finish() {
        host.panel().hideSide();
        card().setHeading(null, null);
        card().unmark();
        if (ed.wasReset()) host.done(stored != null, null, home);
        else if (ed.layout().sameMenu(start)) host.done(false, null, home);
        else host.done(true, ed.toStore(stored), home);
    }
}
