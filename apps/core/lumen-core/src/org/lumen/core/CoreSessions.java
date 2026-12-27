// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's capability "session", the kill switch: a module opens a session
 * with a token of its own process (a Binder); Core watches the token ({@link Deaths}, Android: IBinder.linkToDeath) and
 * the moment the module's process dies every capability undoes what that module held ({@code gone}: CoreCalls.clientGone
 * = the light back, the capture closed, DBLE back). A module removed or stopped by Android is the same path (ModuleMenu,
 * ModuleRuns). One session per module: a new open ends the one before it, whose process may be dead without a word yet. That undo runs
 * later, on the family's HAL thread, and says nothing of the session of now: the module may be back with a new process before it. So a
 * session ends by its token alone, closed, dead or replaced.
 *
 * <p>A client without a session has no token that tells its end: an older module that runs on after a restart of Core, or a call that
 * came when its session had just ended. What it takes without a lease would stay for ever, so its silence is its end
 * ({@link #heard}). Plain Java.
 */
public final class CoreSessions implements CoreCalls.Capability {
    /** Watches a token for its process's death. */
    public interface Deaths {
        /** Calls {@code died} once when the token's process dies; false when it is dead already or no token. */
        boolean watch(Object token, Runnable died);

        void unwatch(Object token);
    }

    /** Does {@code look} once, {@code ms} from now. */
    public interface Later {
        void after(long ms, Runnable look);
    }

    /** A client without a session counts as gone when it has not called for this long: far above the pace of every module that holds something. */
    static final long SILENT_MS = 60_000L;

    /** A client without a session and when it called last. */
    private record Heard(Object client, long at) { }

    private final Deaths deaths;
    private final Consumer<Object> gone;
    private final LongSupplier clock;
    private final Later later;
    /** The token of each app with a session. */
    private final Map<Object, Object> tokens = new HashMap<>();
    /** The apps that call without one. {@link #look} is on its way as long as there is one. */
    private final Map<Object, Heard> heard = new HashMap<>();
    private int next;

    /** Without a clock nobody is looked after: for a test of one module that has its session. */
    public CoreSessions(Deaths deaths, Consumer<Object> gone) { this(deaths, gone, () -> 0L, (ms, look) -> { }); }

    /** @param gone what a dead or closed client leaves is undone here (CoreCalls::clientGone) */
    public CoreSessions(Deaths deaths, Consumer<Object> gone, LongSupplier clock, Later later) {
        this.deaths = deaths;
        this.gone = gone;
        this.clock = clock;
        this.later = later;
    }

    /** {@code client} has called a capability. */
    public void heard(Object client) {
        synchronized (this) {
            Object app = CoreCalls.app(client);
            if (tokens.containsKey(app)) return;
            boolean waits = !heard.isEmpty();
            heard.put(app, new Heard(client, clock.getAsLong()));
            if (waits) return;
        }
        later.after(SILENT_MS, this::look);
    }

    /** Ends the clients that have fallen silent, and comes again while there are others. */
    private void look() {
        List<Object> silent = new ArrayList<>();
        long wait = Long.MAX_VALUE;
        synchronized (this) {
            long now = clock.getAsLong();
            for (Iterator<Map.Entry<Object, Heard>> i = heard.entrySet().iterator(); i.hasNext(); ) {
                Map.Entry<Object, Heard> e = i.next();
                long left = SILENT_MS - (now - e.getValue().at());
                if (left > 0 && !tokens.containsKey(e.getKey())) {
                    wait = Math.min(wait, left);
                    continue;
                }
                i.remove();
                if (!tokens.containsKey(e.getKey())) silent.add(e.getValue().client());      // else it has a session now, which tells
            }
        }
        for (Object client : silent) gone.accept(client);
        if (wait != Long.MAX_VALUE) later.after(wait, this::look);
    }

    @Override public String[] verbs() { return new String[] {"open", "close"}; }

    @Override public Map<String, String> limits() {
        return Map.of("token", "binder", "per_module", "1");
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        return switch (verb) {
            case "open" -> open(args == null ? null : args.get(CoreProtocol.KEY_TOKEN), client);
            case "close" -> {
                close(client);
                yield Map.of();
            }
            default -> null;
        };
    }

    private Map<String, Object> open(Object token, Object client) {
        if (token == null) return CoreCalls.error(CoreProtocol.ERR_LIMIT);
        Object old;
        int id;
        synchronized (this) {
            old = tokens.put(CoreCalls.app(client), token);
            id = ++next;
        }
        if (old != null && old != token) {
            deaths.unwatch(old);
            gone.accept(client);
        }
        if (deaths.watch(token, () -> died(client, token))) return Map.of("session", id);
        died(client, token);
        return CoreCalls.error(CoreProtocol.ERR_FAILED);
    }

    /** The token's process died: if it is still the client's session, everything the client held is undone. */
    private void died(Object client, Object token) {
        synchronized (this) {
            if (!tokens.remove(CoreCalls.app(client), token)) return;     // replaced by a newer session meanwhile
        }
        gone.accept(client);
    }

    /**
     * Android says that the process behind the client's service has ended. It says so on the main thread, perhaps when the next process is
     * already at work. A session of now has a token that tells its own end, so this is news only of a client without a session.
     */
    public void serviceDied(Object client) {
        synchronized (this) {
            if (tokens.containsKey(CoreCalls.app(client))) return;
        }
        gone.accept(client);
    }

    /** The module let go: unwatch and undo. */
    private void close(Object client) {
        Object token;
        synchronized (this) {
            token = tokens.remove(CoreCalls.app(client));
        }
        if (token != null) deaths.unwatch(token);
        gone.accept(client);
    }
}
