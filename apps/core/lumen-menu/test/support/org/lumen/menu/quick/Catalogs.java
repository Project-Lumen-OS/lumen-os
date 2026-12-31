// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.lumen.menu.MenuSpec;

/** What the pencil editor offers on a projector without a Store module. */
public final class Catalogs {
    private Catalogs() {}

    /** {@code usable}: which features and sections can show now. The full menu has every row of the model. */
    public static QuickCatalog of(MenuSpec spec, Predicate<String> usable) { return of(spec, usable, usable); }

    /** The same where the full menu has only the rows that {@code rowUsable} names. */
    static QuickCatalog of(MenuSpec spec, Predicate<String> usable, Predicate<String> rowUsable) { return QuickCatalog.of(spec, menu(spec, usable, rowUsable)); }

    /** The whole menu, and {@code more} that is no part of it: rows of modules, inputs, apps. */
    static QuickCatalog with(MenuSpec spec, List<QuickItem> more) {
        List<QuickItem> all = menu(spec, id -> true, id -> true);
        all.addAll(more);
        return QuickCatalog.of(spec, all);
    }

    private static List<QuickItem> menu(MenuSpec spec, Predicate<String> usable, Predicate<String> rowUsable) {
        List<QuickItem> all = new ArrayList<>(MenuItems.sections(spec, usable));
        all.addAll(MenuItems.settings(spec, usable, rowUsable));
        return all;
    }

    static QuickItem input(int port) { return QuickItem.of(QuickCatalog.INPUT + port, ItemKind.SHORTCUT, MenuSpec.SOURCE, "hdmi " + port); }

    static QuickItem app(String pkg) { return QuickItem.of(QuickCatalog.APP + pkg, ItemKind.SHORTCUT, QuickCatalog.APPS, pkg); }
}
