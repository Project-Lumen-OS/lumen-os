// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.List;

import org.lumen.moduleapi.ModuleRows;

/**
 * The buttons of a module's page, in order, the first one focused (plain Java, host tested): what the Store offers
 * (install, update, the Lumen Core update a module waits for, remove), the restart that a staged Core waits for, plus, for an installed entry, Open (its own
 * screen, its menu page or the app) and the two places its menu row may go (decision: the user can pin a
 * module's row to the quick menu or a favourite remote key, rows.tsv {@code pin ID quick keys}); Back when nothing else
 * applies or an operation runs, and beside it Cancel while a file is still on its way.
 */
final class Actions {
    enum Action { INSTALL, UPDATE, UPDATE_CORE, RESTART, ENABLE, OPEN, PIN_QUICK, PIN_KEY, DISABLE, REMOVE, CANCEL, BACK }

    /** What the installed package offers beyond the catalog: its menu rows and whether Android can launch it. */
    static final class Facts {
        static final Facts NONE = new Facts(false, false, false);

        final boolean opens, quick, keys;

        Facts(boolean opens, boolean quick, boolean keys) {
            this.opens = opens;
            this.quick = quick;
            this.keys = keys;
        }

        /** The facts of an installed package with {@code rows} (its rows.tsv) that Android can launch or not. */
        static Facts of(ModuleRows rows, boolean launchable) {
            boolean quick = false, keys = false;
            for (ModuleRows.Row r : rows.rows()) {
                quick |= r.pinnable(ModuleRows.Pin.QUICK);
                keys |= r.pinnable(ModuleRows.Pin.KEYS);
            }
            return new Facts(launchable || !rows.rows().isEmpty(), quick, keys);
        }
    }

    private Actions() {}

    /** Install and Update say "try again": one of them is what has failed, and not the removal or the switch. */
    static boolean again(Card card) { return card.state == Card.State.FAILED && Steps.failedAt(card.why) != null; }

    /** The buttons of {@code card}'s page, the first one has the focus; {@code facts} of the installed package (NONE when not installed). */
    static List<Action> of(Card card, Facts facts) {
        List<Action> out = new ArrayList<>();
        Access.State offered = card.offer.state;
        if (!card.state.running()) {
            switch (offered) {
                case INSTALL -> out.add(Action.INSTALL);
                case UPDATE -> out.add(Action.UPDATE);
                case NEEDS_CORE -> out.add(Action.UPDATE_CORE);
                case RESTART -> out.add(Action.RESTART);      // the update is there, only the restart is missing
                default -> { }
            }
            if (card.installed() || offered == Access.State.RESTART) {
                if (card.offer.off) out.add(Action.ENABLE);        // switched off: nothing of it can be opened or pinned
                else {
                    if (facts.opens) out.add(Action.OPEN);
                    if (facts.quick) out.add(Action.PIN_QUICK);
                    if (facts.keys) out.add(Action.PIN_KEY);
                    if (card.offer.switchable) out.add(Action.DISABLE);
                }
            }
            if (card.offer.removable && offered != Access.State.REFUSED) out.add(Action.REMOVE);
        }
        if (out.isEmpty()) out.add(Action.BACK);
        if (card.state == Card.State.DOWNLOADING) out.add(Action.CANCEL);      // not the first one: it would come under the thumb that has just pressed Install
        return out;
    }

    /** lumen-menu MenuRequest's places: a section's page, one row (the remote keys row, FeatureId.SETTINGS_REMOTE_KEYS). */
    static final String PAGE = "page:", ROW = "row:", REMOTE_KEYS = "settings.remote_keys";
    /** lumen-menu MenuRequest's pin places of a module's row (PIN_QUICK, PIN_KEYS) + PACKAGE/ID. */
    static final String PIN_QUICK = "pin:quick:", PIN_KEYS = "pin:keys:";

    /**
     * The menu place a pin action of {@code pkg} (installed, with {@code rows}) opens through the projector app's menu
     * request: PIN_QUICK puts its first row that allows the quick menu there (the projector app stores it and shows the
     * card), PIN_KEY waits for the remote key that is to run its first row that allows a key (Remote buttons). Without
     * such a row: the card (null) and the remote keys row, as before. Null for any other action.
     */
    static String pin(Action a, String pkg, ModuleRows rows) {
        if (a != Action.PIN_KEY && a != Action.PIN_QUICK) return null;
        boolean key = a == Action.PIN_KEY;
        ModuleRows.Row r = pinnable(rows, key ? ModuleRows.Pin.KEYS : ModuleRows.Pin.QUICK);
        if (r == null) return key ? ROW + REMOTE_KEYS : null;
        return (key ? PIN_KEYS : PIN_QUICK) + r.key(pkg);
    }

    /** The first of {@code rows} that may go to {@code place}, null when none. */
    private static ModuleRows.Row pinnable(ModuleRows rows, ModuleRows.Pin place) {
        if (rows == null) return null;
        for (ModuleRows.Row r : rows.rows()) if (r.pinnable(place)) return r;
        return null;
    }

    /** The menu place OPEN of an installed module opens: the page of its row's section, null for none. */
    static String page(String section) {
        return section == null ? null : PAGE + section;
    }
}
