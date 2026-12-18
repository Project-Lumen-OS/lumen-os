// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

/**
 * The Lumen Store's "To the quick menu" for a module's own row (lumen-menu MenuRequest.PIN_QUICK, 2026-12-12: the
 * user can pin a module's row to the quick menu): the row joins the menu the user sees now exactly as the pencil adds
 * it ({@link QuickEditor#add}: where the card has room, its preferred look first), and the menu to store keeps what the
 * stored one kept ({@link QuickLayoutJson#toStore}). Plain Java; MenuController stores {@link Out#store} and shows the
 * card.
 */
public final class QuickPin {
    private QuickPin() {}

    /** The answer: the editor's step, and the menu to store (null: nothing to store, the menu stays as it is). */
    public static final class Out {
        public final EditResult result;
        public final QuickLayout store;

        Out(EditResult result, QuickLayout store) {
            this.result = result;
            this.store = store;
        }
    }

    /**
     * {@code id} added to the menu shown for {@code stored} (null: the default menu {@code defaults}) with catalogue
     * {@code cat}: DONE with the menu to store, SAME when the row is already there, FULL when no look fits anywhere (the
     * user makes room with the pencil), UNKNOWN when the catalogue has no such row (the module is gone or allows no quick
     * place).
     */
    public static Out add(QuickCatalog cat, QuickLayout defaults, QuickLayout stored, String id) {
        QuickLayout shown = QuickLayoutJson.reconcile(stored, cat, defaults);
        QuickEditor ed = new QuickEditor(cat, defaults, shown);
        EditResult r = ed.add(id);
        return new Out(r, r == EditResult.DONE ? ed.toStore(stored) : null);
    }
}
