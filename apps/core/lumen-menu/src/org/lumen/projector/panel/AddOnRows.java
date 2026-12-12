// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;
import android.view.View;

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
 * The menu rows Store modules declare (lumen-core ModuleMenu, 2026-12-12) where a row of the model's own menu can
 * go besides its page: the quick menu (the pencil editor lists them under their page's category, a tile works through
 * the row on the page) and the remote's favourite keys ("Remote buttons": a press flips a switch or steps a choice).
 * A row the module did not allow there ({@code pin}) is not offered. Keys are the row keys PACKAGE/ID; a removed
 * module's places go with it ({@link #forget}). Main thread.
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

        public Item(String key, ItemKind kind, String section, boolean quick, boolean keys) {
            this.key = key;
            this.kind = kind;
            this.section = section;
            this.quick = quick;
            this.keys = keys;
        }
    }

    /** What Core answers about the installed modules' rows. */
    public interface Source {
        /** The rows of the installed modules that may go on the quick menu or a key, in menu order. */
        List<Item> items();

        /** The row's title (the module's own text), null when the row is gone. */
        CharSequence title(String key);

        /** The row as its page built it (a tile works through it), null before its page was built. */
        View row(String key);

        /** The row's value as its page shows it, null when unknown. */
        CharSequence value(Context c, String key);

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

    static Source source() { return source; }

    /** True when {@code key} is the key of a module row (PACKAGE/ID), installed or not. */
    public static boolean isKey(String key) {
        return key != null && key.indexOf('/') > 0;
    }

    /** The rows the quick menu editor offers, as items of its catalogue. */
    static List<QuickItem> quickItems() {
        Source s = source;
        if (s == null) return Collections.emptyList();
        List<QuickItem> out = new ArrayList<>();
        for (Item i : s.items()) if (i.quick) out.add(QuickItem.addOn(i.key, i.kind, i.section));
        return out;
    }

    static CharSequence title(String key) {
        Source s = source;
        CharSequence t = s == null ? null : s.title(key);
        return t == null ? "" : t;
    }

    static View row(String key) {
        Source s = source;
        return s == null ? null : s.row(key);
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

    /** The favourite keys' actions of module rows: do:mod:PACKAGE/ID. */
    static final KeyActions.More KEYS = new KeyActions.More() {
        @Override public String prefix() { return KEY_PREFIX; }

        @Override public List<KeyApp> list(Context c) {
            Source s = source;
            List<KeyApp> out = new ArrayList<>();
            if (s == null) return out;
            for (Item i : s.items()) {
                if (!i.keys) continue;
                CharSequence t = s.title(i.key);
                if (t != null) out.add(new KeyApp(KeyActions.PREFIX + KEY_PREFIX + i.key, t.toString()));
            }
            return out;
        }

        @Override public String label(Context c, String value) {
            Source s = source;
            CharSequence t = s == null ? null : s.title(keyOf(value));
            return t == null ? null : t.toString();
        }

        @Override public String icon(String value) { return "tiles"; }   // every module row: one icon

        @Override public void run(Context c, String value) {
            Source s = source;
            if (s == null || !s.press(c, keyOf(value))) throw new IllegalStateException("no such row now: " + value);
        }
    };

    private static String keyOf(String value) {
        String p = KeyActions.PREFIX + KEY_PREFIX;
        return value != null && value.startsWith(p) ? value.substring(p.length()) : null;
    }
}
