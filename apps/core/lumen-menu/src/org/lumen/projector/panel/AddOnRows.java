// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.QuickItem;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.menu.quick.QuickLayoutJson;
import org.lumen.remote.keys.KeyActions;
import org.lumen.remote.keys.KeyApp;
import org.lumen.remote.keys.KeyBinds;

/**
 * The menu rows Store modules declare (lumen-core ModuleMenu) where a row of the model's own menu can
 * go besides its page: the quick menu (the pencil editor lists them under their page's category) and the remote's
 * favourite keys ("Remote buttons"). A press flips a switch, steps a choice or opens a screen, and Core does it. A row the
 * module did not allow there ({@code pin}) is not offered. Keys are the row keys PACKAGE/ID; a removed module's places go
 * with it ({@link #forget}). Main thread.
 */
public final class AddOnRows {
    private static final String TAG = "LumenModules";
    /** The favourite key value prefix after "do:" (KeyActions.More). */
    static final String KEY_PREFIX = "mod:";

    /** One row a module allows on the quick menu or a key. */
    public static final class Item {
        public final String key, section;
        public final ItemKind kind;
        public final boolean quick, keys;
        /** The menu rows it stands beside (ModuleRows places), empty: its section's end. */
        public final List<String> beside;

        public Item(String key, ItemKind kind, String section, boolean quick, boolean keys) {
            this(key, kind, section, quick, keys, Collections.emptyList());
        }

        public Item(String key, ItemKind kind, String section, boolean quick, boolean keys, List<String> beside) {
            this.key = key;
            this.kind = kind;
            this.section = section;
            this.quick = quick;
            this.keys = keys;
            this.beside = beside == null ? Collections.emptyList() : beside;
        }
    }

    /** What a row shows now: the state of a switch, or the words of a choice and a slider; a row that opens a screen has neither. */
    public static final class Value {
        public final Boolean on;
        public final CharSequence words;

        public Value(Boolean on, CharSequence words) {
            this.on = on;
            this.words = words;
        }
    }

    /** What Core answers about the installed modules' rows. */
    public interface Source {
        /** The rows of the installed modules that may go on the quick menu or a key, in menu order. */
        List<Item> items();

        /** The row's title (the module's own text), null when the row is gone. */
        CharSequence title(String key);

        /** The module's own icon of the row, a fresh copy, null when it has none: the row's section lends its icon. */
        default Drawable icon(String key) { return null; }

        /** What its page shows for the row now, null when the row is gone. */
        Value value(Context c, String key);

        /** One press: a switch flips, a choice or a slider steps round, a screen opens. False when the row is gone. */
        boolean press(Context c, String key);
    }

    private static volatile Source source;

    private AddOnRows() {}

    /** Core's answers (lumen-core ModuleMenu at app start); also gives the remote's keys the rows. */
    public static void install(Source s) {
        source = s;
        KeyActions.addMore(KEYS);
    }

    /** True when {@code key} is the key of a module row (PACKAGE/ID), installed or not. */
    public static boolean isKey(String key) {
        return key != null && key.indexOf('/') > 0;
    }

    /** The rows the quick menu editor offers, as items of its catalogue (beside their anchors where the menu has them). */
    static List<QuickItem> quickItems() {
        Source s = source;
        if (s == null) return Collections.emptyList();
        List<QuickItem> out = new ArrayList<>();
        for (Item i : s.items()) if (i.quick) out.add(QuickItem.addOn(i.key, i.kind, i.section, i.beside));
        return out;
    }

    /**
     * True when the module row {@code key} may go on a favourite key of the remote (its module allows it: {@code pin
     * keys}): the professional page offers its module rows only then (ProKeys), as this source does.
     */
    static boolean keysAllowed(String key) {
        Source s = source;
        if (s == null || key == null) return false;
        for (Item i : s.items()) if (i.keys && key.equals(i.key)) return true;
        return false;
    }

    static CharSequence title(String key) {
        Source s = source;
        CharSequence t = s == null ? null : s.title(key);
        return t == null ? "" : t;
    }

    static Drawable icon(String key) {
        Source s = source;
        return s == null ? null : s.icon(key);
    }

    static Value value(Context c, String key) {
        Source s = source;
        return s == null ? null : s.value(c, key);
    }

    /** One press on its tile. False when the row is gone. */
    static boolean press(Context c, String key) {
        Source s = source;
        return s != null && s.press(c, key);
    }

    /**
     * A module is removed: its rows leave the quick menu of every user it was put on (the stored menu loses those items;
     * an unedited menu is left alone) and every favourite key that pressed one of its rows is back as before.
     */
    public static void forget(Context c, String pkg) {
        String prefix = pkg + "/";
        try {
            SecureQuickStore store = new SecureQuickStore(c);
            String json = store.load();
            QuickLayout l = json == null ? null : QuickLayoutJson.parse(json);
            QuickLayout kept = l == null ? null : l.without(prefix);
            if (kept != null && kept != l) store.save(QuickLayoutJson.write(kept));
        } catch (Throwable t) {
            Log.w(TAG, "quick menu of " + pkg + ": " + t);
        }
        try {
            KeyBinds.of(c).forget(KeyActions.PREFIX + KEY_PREFIX + prefix);
        } catch (Throwable t) {
            Log.w(TAG, "keys of " + pkg + ": " + t);
        }
    }

    /** The favourite key value of a module row PACKAGE/ID (Remote buttons runs it through {@link #KEYS}). */
    static String keyAction(String key) {
        return KeyActions.PREFIX + KEY_PREFIX + key;
    }

    /**
     * The favourite keys' actions of module rows: do:mod:PACKAGE/ID, one value wherever the row stands (the Store's "To
     * a remote key", uninstall's {@link #forget}). A row on the professional page is listed there among the stock rows
     * and a press acts as theirs (ProKeys: a switch flips, a choice or a slider gets the small bar); a row elsewhere is
     * listed after them and a press flips or steps it round. Listed after the professional page's rows (rank 1).
     */
    static final KeyActions.More KEYS = new KeyActions.More() {
        @Override public String prefix() { return KEY_PREFIX; }

        @Override public int rank() { return 1; }

        @Override public List<KeyApp> list(Context c) {
            Source s = source;
            List<KeyApp> out = new ArrayList<>();
            if (s == null) return out;
            for (Item i : s.items()) {
                if (!i.keys) continue;
                String t = label(c, keyAction(i.key));
                if (t != null) out.add(new KeyApp(keyAction(i.key), t));
            }
            return out;
        }

        @Override public String label(Context c, String value) {
            Source s = source;
            String key = keyOf(value);
            String pro = key == null ? null : ProKeys.label(c, key);
            if (pro != null) return pro;                      // the professional page's form, as a stock row's
            CharSequence t = s == null ? null : s.title(key);
            return t == null ? null : t.toString();
        }

        @Override public String icon(String value) {
            return ProKeys.offers(keyOf(value)) ? "palette" : "tiles";   // on the professional page: its icon
        }

        @Override public boolean off(Context c, String value) {
            Source s = source;
            String key = keyOf(value);
            return s != null && key != null && s.title(key) == null;
        }

        @Override public void run(Context c, String value) {
            Source s = source;
            String key = keyOf(value);
            if (ProKeys.run(c, key)) return;                  // on the professional page: the stock rows' way
            if (s == null || !s.press(c, key)) throw new IllegalStateException("no such row now: " + value);
        }
    };

    private static String keyOf(String value) {
        String p = KeyActions.PREFIX + KEY_PREFIX;
        return value != null && value.startsWith(p) ? value.substring(p.length()) : null;
    }
}
