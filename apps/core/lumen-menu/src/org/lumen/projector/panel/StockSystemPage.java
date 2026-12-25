// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.projector.ui.Page;

import java.util.function.Consumer;

/**
 * The way back to the system of the maker, {@link org.lumen.menu.MenuRequest#STOCK_SYSTEM}. What the page says are facts of the maker, so his module has
 * it and names itself here when the app starts. In an app without one the place is not there.
 */
public final class StockSystemPage {
    /** Who has the page. Main thread. */
    public interface Owner {
        /** The title of the page, and the question before it. */
        int title();

        /** What the way back erases, the text of that question. */
        int warning();

        /** The page, made once. It gives itself to {@code refresh} when it has new values. */
        Page make(Context app, Consumer<Page> refresh);
    }

    private static volatile Owner sOwner;

    private StockSystemPage() {}

    public static void install(Owner o) { sOwner = o; }

    static Owner owner() { return sOwner; }
}
