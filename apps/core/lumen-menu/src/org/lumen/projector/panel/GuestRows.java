// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;
import android.view.View;

import org.lumen.menu.Beside;
import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.MenuController.Extension;
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.TextRow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The rows that Store modules put on the pages of the menu, each beside the row of the model that it names ({@link Beside}). */
final class GuestRows {
    private static final String TAG = MenuController.TAG;

    private final Context app;
    private final RowBinder rows;
    private final MenuPages pages;

    GuestRows(MenuController menu, MenuPages pages) {
        this.app = menu.app;
        this.rows = menu.rows;
        this.pages = pages;
    }

    /** Rows another module adds and the menu rows they stand beside (a Store module's places, empty: none). */
    static final class Placed {
        final Extension x;
        final List<String> beside;

        Placed(Extension x, List<String> beside) {
            this.x = x;
            this.beside = beside;
        }
    }

    /** The rows each extension placed on a page (each page shown tells them: values read, a removed module's rows hide). */
    private final Map<Page, List<Extension>> placedOn = new IdentityHashMap<>();
    /** Per anchor row: the keys of the module rows standing beside it (their order, Beside.insertAt). */
    private final Map<View, Set<String>> besides = new IdentityHashMap<>();
    private final Map<String, Row> byKey = new HashMap<>();

    /** The row of a Store module by its key (PACKAGE/ID), null when it is on no page of this menu. */
    Row row(String key) { return byKey.get(key); }

    /** The menu goes: the modules let the rows go that they made for it. */
    void gone() { for (List<Extension> l : placedOn.values()) for (Extension x : l) MenuController.safe("extension gone", x::onMenuGone); }

    /** An anchor this menu shows: its row, its page and its feature. */
    private static final class Anchor {
        final FeatureId feature;
        final View row;
        final Page page;

        Anchor(FeatureId feature, View row, Page page) {
            this.feature = feature;
            this.row = row;
            this.page = page;
        }
    }

    /**
     * Adds {@code px}'s rows where they stand: right after the first of its anchors this menu shows (Beside), else at
     * the end of {@code sec}. The page they went on, null for none.
     */
    Page place(String sec, Placed px) {
        Anchor a = anchor(px.beside);
        Page on = a != null ? a.page : pages.page(sec);
        if (on == null) {
            Log.w(TAG, "extension for " + sec + " not shown: this profile has no such section");
            return null;
        }
        Page scratch = new Page("");
        MenuController.safe("extension rows " + sec, () -> px.x.addRows(app, scratch));
        List<View> views = new ArrayList<>(scratch.rows());
        for (View v : views) if (v instanceof Row && ((Row) v).key() != null) byKey.put(((Row) v).key(), (Row) v);
        placedOn.computeIfAbsent(on, k -> new ArrayList<>()).add(px.x);
        if (a == null) {
            for (View v : views) on.add(v);
            return on;
        }
        if (views.isEmpty()) return on;
        String key = firstKey(views);
        Set<String> beside = besides.computeIfAbsent(a.row, k -> new HashSet<>());
        String home = pages.fullPageOf(on);
        FullPageRows rec = home == null ? null : pages.order.rows(home);
        List<View> list = rec != null ? rec.viewsOf(a.feature) : null;
        if (list != null) {                               // a section page: they ride with the anchor (the user's order)
            int at = Beside.insertAt(owners(list), list.indexOf(a.row), beside, key);
            rec.ride(a.feature, at < 0 ? list.size() : at, views);
        } else {
            int at = Beside.insertAt(owners(on.rows()), on.rows().indexOf(a.row), beside, key);
            on.rows().addAll(at < 0 ? on.rows().size() : at, views);
        }
        for (View v : views) if (v instanceof Row && ((Row) v).key() != null) beside.add(((Row) v).key());
        Log.i(TAG, key + " beside " + ((Row) a.row).key());
        return on;
    }

    /** The first of {@code beside} this menu shows a row for (Beside.pick), null for none. */
    private Anchor anchor(List<String> beside) {
        if (beside.isEmpty()) return null;
        String k = Beside.pick(beside, b -> findAnchor(b) != null);
        return k == null ? null : findAnchor(k);
    }

    /** The row of {@code key} on the page it was built on, null when this menu has none. */
    private Anchor findAnchor(String key) {
        for (FeatureId f : FeatureId.ofKey(key)) if (rows.row(f) != null) return new Anchor(f, rows.row(f), rows.pageOf(f));
        return null;
    }

    /** What each view of a page belongs to (Beside.insertAt): its feature or row key, a header, a row of its own, or the row above. */
    private List<String> owners(List<View> views) {
        List<String> out = new ArrayList<>();
        for (View v : views) {
            FeatureId f = rows.of(v);
            if (f != null) out.add(f.id);
            else if (v instanceof HeaderRow) out.add(Beside.HEADER);
            else if (v instanceof Row) out.add(((Row) v).key() != null ? ((Row) v).key() : Beside.ROW);
            else out.add(v instanceof TextRow ? null : Beside.ROW);
        }
        return out;
    }

    private static String firstKey(List<View> views) {
        for (View v : views) if (v instanceof Row && ((Row) v).key() != null) return ((Row) v).key();
        return "";
    }

    /** {@code p} shows: the rows other modules placed on it read their values (and hide when their module went). */
    void shown(Page p, String what) {
        List<Extension> l = p == null ? null : placedOn.get(p);
        if (l != null) for (Extension x : new ArrayList<>(l)) MenuController.safe("extension shown " + what, x::onPageShown);
    }
}
