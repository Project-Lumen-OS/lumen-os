// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's capability "session", the kill switch: a module opens a session
 * with a token of its own process (a Binder); Core watches the token ({@link Deaths}, Android: IBinder.linkToDeath) and
 * the moment the module's process dies every capability undoes what that module held ({@code gone}: CoreCalls.clientGone
 * = the light back, the capture closed, DBLE back). A module removed or stopped by Android is the same path (ModuleMenu,
 * ModuleRun). One session per module; a new open replaces the old token. Plain Java.
 */
public final class CoreSessions implements CoreCalls.Capability {
    /** Watches a token for its process's death. */
    public interface Deaths {
        /** Calls {@code died} once when the token's process dies; false when it is dead already or no token. */
        boolean watch(Object token, Runnable died);

        void unwatch(Object token);
    }

    private final Deaths deaths;
    private final Consumer<Object> gone;
    private final Map<Object, Object> tokens = new HashMap<>();
    private int next;
    private final Map<Object, Integer> ids = new HashMap<>();

    /** @param gone what a dead or closed client leaves is undone here (CoreCalls::clientGone) */
    public CoreSessions(Deaths deaths, Consumer<Object> gone) {
        this.deaths = deaths;
        this.gone = gone;
    }

    @Override public String[] verbs() { return new String[] {"open", "close"}; }

    @Override public Map<String, String> limits() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("token", "binder");
        m.put("per_module", "1");
        return m;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        Map<String, Object> r = new LinkedHashMap<>();
        switch (verb) {
            case "open": {
                Object token = args == null ? null : args.get(CoreProtocol.KEY_TOKEN);
                if (token == null) {
                    r.put(CoreProtocol.KEY_OK, false);
                    r.put(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_LIMIT);
                    return r;
                }
                Object old;
                int id;
                synchronized (this) {
                    old = tokens.put(client, token);
                    id = ++next;
                    ids.put(client, id);
                }
                if (old != null && old != token) deaths.unwatch(old);
                if (!deaths.watch(token, () -> died(client, token))) {
                    died(client, token);
                    r.put(CoreProtocol.KEY_OK, false);
                    r.put(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_FAILED);
                    return r;
                }
                r.put("session", id);
                return r;
            }
            case "close":
                close(client);
                return r;
            default:
                return null;
        }
    }

    /** The token's process died: if it is still the client's session, everything the client held is undone. */
    private void died(Object client, Object token) {
        synchronized (this) {
            if (tokens.get(client) != token) return;     // replaced by a newer session meanwhile
            tokens.remove(client);
            ids.remove(client);
        }
        gone.accept(client);
    }

    /** The module let go (session.close) or Android stopped / removed it: unwatch and undo. */
    public void close(Object client) {
        Object token;
        synchronized (this) {
            token = tokens.remove(client);
            ids.remove(client);
        }
        if (token != null) deaths.unwatch(token);
        gone.accept(client);
    }

    /** True while the client has a session (host tests). */
    synchronized boolean open(Object client) { return tokens.containsKey(client); }

    /** Undo for a client gone without a session too (its removal): the same path. */
    @Override public void clientGone(Object client) {
        Object token;
        synchronized (this) {
            token = tokens.remove(client);
            ids.remove(client);
        }
        if (token != null) deaths.unwatch(token);
    }
}
