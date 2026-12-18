// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Where a Store module's row stands in the menu (2026-12-15, a tester on beta25: Full frame to black, Dynamic
 * laser and Lumen HDR were easy to find in the professional settings beside the stock DBLE, dynamic contrast and HDR
 * rows, and hard to find at the end of the picture page). A module names, per row, the stock rows it stands beside
 * (lumen-module-api ModuleRows places, an anchor is a menu row key such as {@code picture.dynamic_black}); the menu
 * (MenuController) puts the row right after the first of them this model shows, on that row's own page, and only when
 * the model shows none of them at the end of the row's section, as before. The rows of several modules beside one
 * anchor stand in the order of their keys. Plain Java (no Android), host tested (test/BesideTest).
 */
public final class Beside {
    /** The owner of a group title on a page: never part of a row. */
    public static final String HEADER = "#header";
    /** The owner of a row with no key of its own (a reset, a one-shot action): a row of its own, never a line of another. */
    public static final String ROW = "#row";

    private Beside() {}

    /**
     * True when the menu row named {@code rowKey} is {@code anchor}: the same key (a row of the menu's profile, keyed by
     * its feature id), or a row of a family's own page keyed by the feature's last word (a professional page a family
     * builds itself: {@code dynamic_black} for {@code picture.dynamic_black}). A module's row (PACKAGE/ID) is never an anchor.
     */
    public static boolean matches(String rowKey, String anchor) {
        if (rowKey == null || anchor == null || rowKey.isEmpty() || rowKey.indexOf('/') >= 0) return false;
        if (rowKey.equals(anchor)) return true;
        int dot = anchor.lastIndexOf('.');
        return dot > 0 && rowKey.indexOf('.') < 0 && rowKey.equals(anchor.substring(dot + 1));
    }

    /** The first of {@code anchors} that {@code shown} answers for, else null (the row stands at its section's end). */
    public static String pick(List<String> anchors, Predicate<String> shown) {
        if (anchors == null) return null;
        for (String a : anchors) if (a != null && shown.test(a)) return a;
        return null;
    }

    /**
     * Where the rows of the module row {@code key} go among {@code owners} (one entry per view of a page, in order: the
     * menu row key the view belongs to, {@link #HEADER} for a group title, {@link #ROW} for a row without a key, null
     * for a line that rides with the row above it: a note, a summary): right after the anchor at {@code anchor}, past
     * the anchor's own lines and past the module rows already beside it ({@code besides}, their keys) whose key sorts
     * before {@code key}, each with its own lines. -1 when {@code anchor} is no index of {@code owners}.
     */
    public static int insertAt(List<String> owners, int anchor, Set<String> besides, String key) {
        if (anchor < 0 || anchor >= owners.size()) return -1;
        String own = owners.get(anchor);
        int i = anchor + 1, n = owners.size();
        while (i < n && (owners.get(i) == null || (own != null && own.equals(owners.get(i))))) i++;   // its own lines
        while (i < n && owners.get(i) != null && besides.contains(owners.get(i)) && owners.get(i).compareTo(key) < 0) {
            String before = owners.get(i);
            i++;
            while (i < n && (owners.get(i) == null || before.equals(owners.get(i)))) i++;           // that row's lines
        }
        return i;
    }
}
