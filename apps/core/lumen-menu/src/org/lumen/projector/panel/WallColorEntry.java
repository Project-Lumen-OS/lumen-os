// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import java.util.function.BiPredicate;

/**
 * The way from the menu to the card of the wall colour adaptation. That is a module of its own (apps/core/lumen-wallcolor), only in the
 * app of a projector whose stock has it, and its adapter enters the card here when it runs.
 */
public final class WallColorEntry {
    private static volatile BiPredicate<Context, Runnable> sCard;

    private WallColorEntry() {}

    /** {@code card} opens the card and says whether it did. It gets the way back to the row, which it runs when it closes without a start. */
    public static void enter(BiPredicate<Context, Runnable> card) { sCard = card; }

    static boolean available() { return sCard != null; }

    static boolean open(Context c, Runnable back) {
        BiPredicate<Context, Runnable> card = sCard;
        return card != null && card.test(c, back);
    }
}
