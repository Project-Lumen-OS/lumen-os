// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProKeyRule;
import org.lumen.menu.ProKeyRule.Act;
import org.lumen.menu.ProKeyRule.Kind;
import org.lumen.projector.R;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PageAccess;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.ToggleRow;
import org.lumen.remote.keys.KeyActions;
import org.lumen.remote.keys.KeyApp;

import java.util.ArrayList;
import java.util.List;

/**
 * A remote key given one setting of the professional settings page (2026-11-30: every option of the professional
 * menu may be given a remote button). The list is the page itself as the menu built it from the profile of this model
 * (picture.settings of the MT9681 models, picture.pro of the gmpf projectors and the Play 6): every row with a
 * key ({@link Row#key}) that holds a setting is a "Remote buttons" action (lumen-remote KeyActions.More, saved as
 * do:pro:&lt;row key&gt;), no list per model. A press acts on the row itself, so the menu's setters, locks, notes and
 * commits stay the one path:
 * <ul>
 *   <li>a switch flips and nothing shows ("не надо ничего показывать");</li>
 *   <li>a slider, or a choice that steps in place, shows the small bar at the bottom ({@link ProBar}): LEFT / RIGHT
 *       change it, it goes 3 s after the last key, BACK, OK or the same key again close it;</li>
 *   <li>a row that opens a page of its own (white balance, colour correction) opens the menu there, BACK leads to the
 *       professional page.</li>
 * </ul>
 * The row is read again first (the page's own read, {@link Page#whenRead}); a row stock keeps closed now (hidden,
 * greyed, the whole page refused in the AI picture mode) changes nothing and answers the stock note where the menu
 * would. Main thread.
 */
final class ProKeys {
    private static final String TAG = "LumenProKeys";
    /** What a saved value starts with after "do:". */
    static final String PREFIX = "pro:";
    /** A read that has not come by then (the HAL not ready): the press is dropped. */
    static final long READ_MS = 1_500;

    /** One row a key can be given. */
    static final class Item {
        final String key;
        final CharSequence title;
        final Kind kind;
        final Row row;

        Item(String key, CharSequence title, Kind kind, Row row) {
            this.key = key;
            this.title = title;
            this.kind = kind;
            this.row = row;
        }

        @Override public String toString() { return key + " " + kind + " " + title; }
    }

    /** What the keys need from the menu. */
    interface Menu {
        /** The model's professional settings page as the menu shows it, null when the model has none. */
        Page proPage();

        /** The row of a feature on any page of the menu, null when this model has none. */
        Row row(FeatureId f);

        /** Reads the values again, as when a page shows (it then calls {@link Page#valuesShown}). */
        void read();

        /** Runs {@code then} once the menu's values are those of now. */
        void fresh(Runnable then);

        /** True (its stock note shown) when the whole page is closed now (the AI picture mode). */
        boolean refused();

        /** True (its stock note shown) when stock keeps this menu row closed now. */
        boolean locked(Row row);

        /** The professional page in the menu, then the page {@code row} opens on top of it. */
        void openOn(Row row);

        PanelHost host();

        Context app();
    }

    /** How the projector app gets its menu (built on first use). */
    interface Menus {
        MenuController get(Context c);
    }

    private static volatile Menus menus;

    private final Menu menu;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int gen;
    private ProBar bar;

    ProKeys(Menu menu) {
        this.menu = menu;
    }

    /**
     * App start (every projector app): the professional settings rows become "Remote buttons" actions of this app, its
     * menu answers them. Cheap: nothing is built until the list or a key needs the menu. One more source next to the
     * others (KeyActions.addMore): the Store modules' rows (AddOnRows) stay offered whichever of the two the app's
     * start registers first (the MT9681 app registered the modules first, and this one used to replace every source).
     */
    static void install(Context c, Menus m) {
        menus = m;
        app = c.getApplicationContext();
        KeyActions.addMore(MORE);
        Log.i(TAG, "professional settings keys on");
    }

    /** The app (install), for a module row's icon (AddOnRows.KEYS). */
    private static volatile Context app;

    /** What a row of the page is to a key (ProKeyRule.kind): a switch, a slider or choice in place, a page, nothing. */
    static Kind kind(View v) {
        return ProKeyRule.kind(v instanceof ToggleRow, AdjustMode.adjustableKind(v), v instanceof NavRow,
                v instanceof NavRow && PageAccess.navChevron((NavRow) v));
    }

    /**
     * The rows of {@code page} a key can be given, in page order (every one, also those closed now): the stock rows,
     * and the Store modules' rows standing there whose module allows a key (AddOnRows.keysAllowed), so a module's row
     * beside a stock row is offered and pressed the same way.
     */
    static List<Item> items(Page page) {
        List<Item> out = new ArrayList<>();
        if (page == null) return out;
        List<View> rows = page.rows();
        List<String> keys = new ArrayList<>();
        List<Kind> kinds = new ArrayList<>();
        for (View v : rows) {
            String k = v instanceof Row ? ((Row) v).key() : null;
            keys.add(k != null && AddOnRows.isKey(k) && !AddOnRows.keysAllowed(k) ? null : k);
            kinds.add(kind(v));
        }
        for (int i : ProKeyRule.offered(keys, kinds)) {
            Row r = (Row) rows.get(i);
            out.add(new Item(keys.get(i), r.getTitle(), kinds.get(i), r));
        }
        return out;
    }

    List<Item> items() { return items(menu.proPage()); }

    /**
     * What {@code key} was given: a row of the page, also by the name that the row had before it was a feature of the menu
     * ({@link FeatureId#ofKey}). Such a row may stand on a page behind it now (the gains of the white balance).
     */
    private Item find(String key) {
        List<Item> all = items();
        if (all.isEmpty()) return null;
        for (Item i : all) if (i.key.equals(key)) return i;
        for (FeatureId f : FeatureId.ofKey(key)) {
            for (Item i : all) if (i.key.equals(f.id)) return i;
            Row r = menu.row(f);
            Kind k = r == null ? null : kind(r);
            if (k != null) return new Item(f.id, r.getTitle(), k, r);
        }
        return null;
    }

    /** The key given {@code key}'s row was pressed (its short press). */
    void press(String key) {
        Item it = find(key);
        if (bar != null && bar.isShowing()) {                  // the same key again closes its bar, another one swaps
            boolean same = ProKeyRule.closesOwnBar(bar.key, it == null ? key : it.key);
            menu.host().dismiss(bar);
            bar = null;
            if (same) return;
        }
        if (it == null) {
            Log.w(TAG, key + ": no such professional setting on this model");
            return;
        }
        if (it.kind == Kind.OPEN) {
            final Row row = it.row;
            menu.fresh(() -> { if (!menu.refused()) menu.openOn(row); });
            return;
        }
        final Page page = menu.proPage();
        final int my = ++gen;
        page.whenRead(() -> { if (my == gen) act(it, page); });
        menu.read();
        main.postDelayed(() -> {
            if (my != gen) return;
            gen++;
            Log.w(TAG, key + ": the values were not read, nothing changed");
        }, READ_MS);
    }

    /** The row read again: flip it, or its bar; nothing while stock keeps it closed. */
    private void act(Item it, Page page) {
        gen++;                                                // done: the read timeout has nothing left to drop
        Row r = it.row;
        boolean shown = r.getVisibility() == View.VISIBLE, enabled = r.isRowEnabled();
        // the page's and the row's own refusals say their stock note, as a press in the menu does
        boolean refused = menu.refused(), locked = !refused && shown && enabled && menu.locked(r);
        Act a = ProKeyRule.act(it.kind, shown, enabled, refused, locked);
        if (a == Act.NOTHING) {
            Log.i(TAG, it.key + " is closed now: nothing changed");
            return;
        }
        if (a == Act.FLIP) {
            Log.i(TAG, it.key + ": switched");
            PageAccess.activate(r);                           // the menu's own switch, no window at all
            return;
        }
        ProBar b = new ProBar(it.key, r, menu.host());
        if (!menu.host().show(b)) {
            Log.w(TAG, it.key + ": the bar could not be shown");
            return;
        }
        bar = b;
        follow(page, b);
    }

    /** Each read of the page while the bar shows: the bar follows its row (a refused step back, a row that closed). */
    private void follow(Page page, ProBar b) {
        page.whenRead(() -> {
            if (b != bar || !b.isShowing()) return;
            b.sync();
            follow(page, b);
        });
    }

    /** The bar of {@code key} on screen now (the walk and the tests), else null. */
    ProBar bar() { return bar != null && bar.isShowing() ? bar : null; }

    // ================================================================== Remote buttons (lumen-remote)

    private static MenuController menuOf(Context c) {
        Menus m = menus;
        return m == null ? null : m.get(c);
    }

    private static String keyOf(String value) {
        String p = "do:" + PREFIX;
        return value != null && value.startsWith(p) ? value.substring(p.length()) : null;
    }

    /**
     * The value a key keeps for the page's row {@code key}: do:pro:KEY for a stock row, the Store module's own value
     * do:mod:PACKAGE/ID for a module's row (AddOnRows: one value wherever the row stands, the Store's pin and the
     * uninstall clean it), so the same row is never offered twice.
     */
    static String value(String key) {
        return AddOnRows.isKey(key) ? AddOnRows.keyAction(key) : "do:" + PREFIX + key;
    }

    /** The page's item of row {@code key} in the menu of {@code c}, null when the page does not offer it. */
    private static Item item(Context c, String key) {
        MenuController m = c == null || key == null ? null : menuOf(c);
        if (m == null) return null;
        return m.proKeys().find(key);
    }

    /** A Store module's row on the professional page: its label as a stock row's there, else null (AddOnRows.KEYS). */
    static String label(Context c, String key) {
        Item i = item(c, key);
        return i == null ? null : c.getString(R.string.lumen_remote_keys_do_pro_row, i.title);
    }

    /** True when the professional page offers the module row {@code key} (its icon is the page's, AddOnRows.KEYS). */
    static boolean offers(String key) {
        return item(app, key) != null;
    }

    /** A key given a Store module's row on the professional page: pressed as a stock row there; false when it is not there. */
    static boolean run(Context c, String key) {
        if (item(c, key) == null) return false;
        pressLater(c, key);
        return true;
    }

    /** The key's press on the main thread, through the page's row ({@link #press}). */
    private static void pressLater(Context c, String key) {
        Context app = c.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                MenuController m = menuOf(app);
                if (m != null) m.proKeys().press(key);
            } catch (Throwable t) {
                Log.e(TAG, "key " + key, t);
            }
        });
    }

    /** The app's run-time actions of "Remote buttons": one per row of the professional settings page. */
    static final KeyActions.More MORE = new KeyActions.More() {
        @Override public String prefix() { return PREFIX; }

        @Override public List<KeyApp> list(Context c) {
            List<KeyApp> out = new ArrayList<>();
            MenuController m = menuOf(c);
            if (m == null) return out;
            for (Item i : m.proKeys().items()) out.add(new KeyApp(value(i.key), label(c, i.title)));
            return out;
        }

        @Override public String label(Context c, String value) {
            Item i = item(c, keyOf(value));
            return i == null ? null : label(c, i.title);
        }

        private String label(Context c, CharSequence title) {
            return c.getString(R.string.lumen_remote_keys_do_pro_row, title);
        }

        @Override public String icon(String value) { return "palette"; }   // every picture setting: one icon

        @Override public void run(Context c, String value) {
            String key = keyOf(value);
            if (key != null) pressLater(c, key);
        }
    };
}
