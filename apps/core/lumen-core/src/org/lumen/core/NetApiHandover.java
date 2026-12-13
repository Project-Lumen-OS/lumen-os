// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.netapi.Projector;

/**
 * The network API's state from before it became an app of its own (2026-12-12; lumen-netapi Projector.MODULE):
 * the projector app ran the API and kept its switch and paired clients in its preferences Projector.OLD_PREFS. Core
 * hands them over once, at its start and before the first module scan, into the network API app's store in Core: the
 * switch becomes the value of the app's row (only when the user never set that row), the pairing code and the clients
 * go under Projector.HANDOVER_PIN and Projector.HANDOVER_CLIENTS, which the app takes into its own pairing when it
 * starts. A controller paired before the update keeps its token. Plain Java: LumenCore hands over the preferences.
 */
public final class NetApiHandover {
    private NetApiHandover() {}

    /**
     * Moves {@code old} (the old preferences, any value types) into {@code store}. Returns true when the old file held
     * anything: the caller then clears it, so the hand-over runs once.
     */
    public static boolean move(Map<String, ?> old, ModuleSettings.Store store) {
        if (old == null || old.isEmpty()) return false;
        Map<String, String> now = store.all(Projector.MODULE);
        String row = CoreProtocol.rowKey(Projector.ROW);
        if (Boolean.TRUE.equals(old.get(Projector.OLD_ON)) && !now.containsKey(row)) {
            store.put(Projector.MODULE, row, "on");
        }
        copy(old, Projector.OLD_PIN, store, Projector.HANDOVER_PIN);
        copy(old, Projector.OLD_CLIENTS, store, Projector.HANDOVER_CLIENTS);
        return true;
    }

    private static void copy(Map<String, ?> old, String from, ModuleSettings.Store store, String to) {
        Object v = old.get(from);
        if (v instanceof String && !((String) v).isEmpty() && ((String) v).length() <= ModuleSettings.MAX_VALUE) {
            store.put(Projector.MODULE, to, (String) v);
        }
    }
}
