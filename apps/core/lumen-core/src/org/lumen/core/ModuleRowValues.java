// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleRows;

/**
 * The values of the menu rows Store modules declare (ModuleRows), kept by Core in each module's own settings store
 * (ModuleSettings, key {@code row.ID}): the menu, the quick menu and the favourite keys read and write them here, the
 * module reads its own with the capability "rows" ({@code rows.value} with {@link CoreProtocol#KEY_ID}; level 4) or with
 * {@code settings.get row.ID}, and hears every change as the event {@link CoreProtocol#EV_FEATURE}
 * "PACKAGE/ID=VALUE"; level 6: it writes one of its own rows with {@code rows.set} (the menu and the runs follow, as
 * for the user's write). A value nobody set is the row's default; a stored value the row no longer has (an update changed
 * its options) reads as the default too. {@link #forget} drops everything a removed module kept. Plain Java.
 */
public final class ModuleRowValues implements CoreCalls.Capability {
    private final ModuleSettings.Store store;
    private final Function<String, ModuleRows> rowsOf;
    private final BiConsumer<String, String> changed;

    /**
     * @param rowsOf  the rows the installed module of a package declares, null when it is none
     * @param changed a row's value changed: (row key PACKAGE/ID, value)
     */
    public ModuleRowValues(ModuleSettings.Store store, Function<String, ModuleRows> rowsOf, BiConsumer<String, String> changed) {
        this.store = store;
        this.rowsOf = rowsOf;
        this.changed = changed;
    }

    /** The row's value now: stored, else its default. */
    public String get(String pkg, ModuleRows.Row row) {
        return row.value(store.all(pkg).get(CoreProtocol.rowKey(row.id)));
    }

    /**
     * The running module's live line under the row (level 5: the settings key CoreProtocol.noteKey the module writes,
     * the network API app's pairing code and address) while the row is on; null otherwise, and the row's own summary
     * shows.
     */
    public String note(String pkg, ModuleRows.Row row) {
        if (!row.on(get(pkg, row))) return null;
        String n = store.all(pkg).get(CoreProtocol.noteKey(row.id));
        return n == null || n.isEmpty() ? null : n;
    }

    /** Writes the row's value; false when it is none of the row's or the store refused it. */
    public boolean set(String pkg, ModuleRows.Row row, String value) {
        if (!row.accepts(value)) return false;
        if (!store.put(pkg, CoreProtocol.rowKey(row.id), value)) return false;
        changed.accept(row.key(pkg), value);
        return true;
    }

    /** One press of a favourite key or a quick tile: a toggle flips, a choice or slider steps round. The new value or null. */
    public String step(String pkg, ModuleRows.Row row) {
        String next = row.next(get(pkg, row));
        return next != null && set(pkg, row, next) ? next : null;
    }

    /** The module is removed: every setting it kept in Core goes (its row values among them). */
    public void forget(String pkg) {
        for (String k : new ArrayList<>(store.all(pkg).keySet())) store.remove(pkg, k);
    }

    @Override public String[] verbs() { return new String[] {CoreProtocol.ROWS_VALUE, CoreProtocol.ROWS_SET}; }

    /** The menu reads a row a module wrote itself again and the runs follow it (lumen-core ModuleMenu.changed). */
    private volatile java.util.function.Consumer<String> moduleWrote = key -> { };

    public void onModuleWrite(java.util.function.Consumer<String> c) {
        if (c != null) moduleWrote = c;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        boolean write = CoreProtocol.ROWS_SET.equals(verb);
        if (!CoreProtocol.ROWS_VALUE.equals(verb) && !write) return null;
        Map<String, Object> r = new LinkedHashMap<>();
        String pkg = client instanceof CoreCalls.Caller ? ((CoreCalls.Caller) client).pkg : null;
        ModuleRows rows = pkg == null ? null : rowsOf.apply(pkg);
        Object id = args == null ? null : args.get(CoreProtocol.KEY_ID);
        ModuleRows.Row row = rows == null || !(id instanceof String) ? null : rows.row((String) id);
        if (row == null || row.kind == ModuleRows.Kind.SCREEN) {
            r.put(CoreProtocol.KEY_OK, false);
            r.put(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_BAD_ARGS);
            return r;
        }
        if (write) {
            Object v = args.get(CoreProtocol.KEY_VALUE);
            if (!(v instanceof String) || !set(pkg, row, (String) v)) {
                r.put(CoreProtocol.KEY_OK, false);
                r.put(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_BAD_ARGS);
                return r;
            }
            moduleWrote.accept(row.key(pkg));
        }
        r.put(CoreProtocol.KEY_VALUE, get(pkg, row));
        return r;
    }
}
