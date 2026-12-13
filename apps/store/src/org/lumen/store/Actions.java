// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.List;

import org.lumen.moduleapi.ModuleRows;

/**
 * The buttons of a module's page, in order, the first one focused (plain Java, host tested): what StoreView offers
 * (install, update, the Lumen Core update a module waits for, remove) plus, for an installed entry, Open (its own
 * screen, its menu page or the app) and the two places its menu row may go (decision: the user can pin a
 * module's row to the quick menu or a favourite remote key, rows.tsv {@code pin ID quick keys}); Back when nothing else
 * applies or an operation runs.
 */
final class Actions {
    enum Action { INSTALL, UPDATE, UPDATE_CORE, OPEN, PIN_QUICK, PIN_KEY, REMOVE, BACK }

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

    /** The buttons of {@code it}'s page; {@code facts} of the installed package (NONE when not installed). */
    static List<Action> of(StoreView.Item it, Facts facts) {
        List<Action> out = new ArrayList<>();
        boolean remove = false;
        for (StoreView.Action a : StoreView.actions(it)) {
            if (a == StoreView.Action.INSTALL) out.add(Action.INSTALL);
            else if (a == StoreView.Action.UPDATE) out.add(Action.UPDATE);
            else if (a == StoreView.Action.UPDATE_CORE) out.add(Action.UPDATE_CORE);
            else if (a == StoreView.Action.REMOVE) remove = true;
        }
        boolean running = it.line == StoreView.Line.DOWNLOADING || it.line == StoreView.Line.INSTALLING
                || it.line == StoreView.Line.REMOVING;
        boolean installed = it.offer.state == Access.State.INSTALLED || it.offer.state == Access.State.UPDATE
                || it.offer.state == Access.State.RESTART;
        if (installed && !running) {
            if (facts.opens) out.add(Action.OPEN);
            if (facts.quick) out.add(Action.PIN_QUICK);
            if (facts.keys) out.add(Action.PIN_KEY);
        }
        if (remove) out.add(Action.REMOVE);
        if (out.isEmpty()) out.add(Action.BACK);
        return out;
    }

    /** lumen-menu MenuRequest's places: a section's page, one row (the remote keys row, FeatureId.SETTINGS_REMOTE_KEYS). */
    static final String PAGE = "page:", ROW = "row:", REMOTE_KEYS = "settings.remote_keys";

    /**
     * The menu place an action of an installed module opens through the projector app's menu request: OPEN the page
     * of its row's section, PIN_KEY the remote keys row (where a favourite key gets the row), PIN_QUICK the quick menu
     * card (null: its pencil adds the row); null for a row without a section.
     */
    static String place(Action a, String section) {
        if (a == Action.PIN_KEY) return ROW + REMOTE_KEYS;
        if (a == Action.PIN_QUICK || section == null) return null;
        return PAGE + section;
    }
}
