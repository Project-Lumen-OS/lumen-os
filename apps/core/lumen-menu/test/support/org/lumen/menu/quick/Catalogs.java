// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import java.util.List;
import java.util.function.Predicate;

import org.lumen.menu.MenuSpec;

/** What the pencil editor offers on a projector without a Store module. */
public final class Catalogs {
    private Catalogs() {}

    /** {@code usable}: which features and sections can show now. The full menu has every row of the model. */
    public static QuickCatalog of(MenuSpec spec, Predicate<String> usable) { return of(spec, usable, usable); }

    /** The same where the full menu has only the rows that {@code rowUsable} names. */
    static QuickCatalog of(MenuSpec spec, Predicate<String> usable, Predicate<String> rowUsable) { return QuickCatalog.of(spec, usable, rowUsable, List.of()); }
}
