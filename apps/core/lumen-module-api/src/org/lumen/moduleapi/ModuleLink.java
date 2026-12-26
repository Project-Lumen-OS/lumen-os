// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A module's line to Lumen Core: every call through one {@link CorePort}, the
 * session with the module's death token ({@link #open}: Core gives back what the module holds the moment its process
 * dies), and the events: each answer carries Core's newest event number, so {@link #events} asks Core only when
 * something happened. After {@link #close} nothing goes to Core any more: a thread of the module that is still at work
 * would take something again that nobody gives back. Plain Java, any thread.
 */
public final class ModuleLink implements CorePort {
    private final CorePort port;
    private volatile long latest, seen = -1;
    private volatile boolean closed;

    public ModuleLink(CorePort port) { this.port = port; }

    @Override public Map<String, Object> call(String op, Map<String, Object> args) {
        Map<String, Object> r = closed ? null : port.call(op, args == null ? new HashMap<>() : args);
        if (r == null) {
            r = new HashMap<>();
            r.put(CoreProtocol.KEY_OK, false);
            r.put(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_FAILED);
        }
        Object s = r.get(CoreProtocol.KEY_EVENT_SEQ);
        if (s instanceof Long) latest = Math.max(latest, (Long) s);
        if (seen < 0) seen = latest;                         // events from before this link are not ours
        return r;
    }

    /**
     * Opens the session with {@code token} (Android: a Binder of this process); true when Core watches it. A module that Core does not
     * bind opens it again before it takes something: Core may have started anew since and knows nothing of the old session.
     */
    public boolean open(Object token) { return CorePort.ok(call(CoreProtocol.CAP_SESSION + ".open", CoreProtocol.KEY_TOKEN, token)); }

    /** Lets go: Core gives back what this module holds now, and this link is at its end. */
    public void close() {
        if (closed) return;
        closed = true;                                       // before Core hears of it: what another thread asks from now on stays here
        port.call(CoreProtocol.CAP_SESSION + ".close", new HashMap<>());
    }

    /** The events since the last look, oldest first, each {name, value}; empty without a call to Core when none came. */
    public List<String[]> events() {
        if (seen >= 0 && latest <= seen) return Collections.emptyList();
        Map<String, Object> r = call(CoreProtocol.CAP_EVENTS + ".poll", CoreProtocol.KEY_SINCE, Math.max(0, seen));
        if (!CorePort.ok(r)) return Collections.emptyList();
        List<String[]> out = new ArrayList<>();
        Object n = r.get(CoreProtocol.KEY_NAMES), v = r.get(CoreProtocol.KEY_VALUES), q = r.get(CoreProtocol.KEY_SEQ);
        if (n instanceof String[] && v instanceof String[]) {
            String[] names = (String[]) n, values = (String[]) v;
            for (int k = 0; k < names.length && k < values.length; k++) out.add(new String[] {names[k], values[k]});
        }
        if (q instanceof Long) seen = (Long) q;
        return out;
    }
}
