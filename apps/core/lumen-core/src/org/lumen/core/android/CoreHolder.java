// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.Handler;
import android.os.Looper;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import org.lumen.core.CoreCalls;
import org.lumen.core.CoreEvents;
import org.lumen.core.CoreSessions;
import org.lumen.core.MenuThread;
import org.lumen.core.ModuleSettings;
import org.lumen.control.Projector;

/**
 * What the Core's provider answers with: the menu engine and the unit's serial hash LumenCore.start hands over, and the
 * capabilities families add. A call before the projector app started its engines still answers info and refuses the
 * menu operations with not_ready.
 */
final class CoreHolder {
    private CoreHolder() {}

    static volatile Supplier<Projector> projector;
    static volatile Supplier<String> serialSha256 = () -> "";
    static volatile Supplier<Long> lumenCode = () -> 0L;
    /** OP_INFO's unit and stock (LumenCore.start), "" before. */
    static volatile Supplier<String> unit = () -> "", stock = () -> "";
    /** The trusted module certificate digests; null = the projector's knownCerts resource (CoreGuard.moduleCerts). */
    static volatile java.util.Set<String> moduleCerts;
    static final Map<String, CoreCalls.Capability> CAPABILITIES = Collections.synchronizedMap(new LinkedHashMap<>());
    /** Core's events (every model): the projector app posts, modules poll (CoreProtocol.CAP_EVENTS). */
    static final CoreEvents EVENTS = new CoreEvents();
    /** The modules' settings store (LumenCore.start: SharedPreferences per module), null before the start. */
    static volatile ModuleSettings.Store settings;
    private static CoreCalls calls;
    private static CoreSessions sessions;
    /**
     * Where a gone module's undo runs (CoreCalls.clientGone) until a family hands over its HAL thread
     * (LumenCore.lightThread): one worker of Core's own, never the main thread the unbind and removal notices come on.
     */
    private static final java.util.concurrent.ScheduledExecutorService GONE = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "lumen-core-gone");
        t.setDaemon(true);
        return t;
    });

    /** A family's capability ("light", "frames"): its verbs become the Core operations NAME.VERB. */
    static void capability(String name, CoreCalls.Capability c) {
        if (name == null || c == null || name.isEmpty() || name.indexOf('.') >= 0) return;
        CAPABILITIES.put(name, c);
    }

    /** The menu's thread (Android's main thread): the binder threads of the door reach the menu engine there. */
    static final MenuThread MENU = new MenuThread(new Handler(Looper.getMainLooper())::post,
            () -> Looper.myLooper() == Looper.getMainLooper(), MenuThread.WAIT_MS);

    /**
     * The menu engine LumenCore.start hands over, null before: got on the menu's thread, since the first ask makes the store of the
     * menu's values and that is the main thread's alone (MenuThread, a user report).
     */
    static Projector engine() {
        Supplier<Projector> p = projector;
        return p == null ? null : MENU.get(p);
    }

    static synchronized CoreCalls calls() {
        if (calls == null) {
            calls = new CoreCalls(CoreHolder::engine, () -> serialSha256.get(), () -> lumenCode.get(), CAPABILITIES);
            CoreCalls c = calls;
            c.eventSeq(EVENTS::seq);
            c.unitFacts(() -> unit.get(), () -> stock.get());
            c.goneThread(GONE);
            // Core's own capabilities, the same on every model
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_EVENTS, EVENTS);
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_SETTINGS, new ModuleSettings(STORE));
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_ROWS, ROWS);
            sessions = new CoreSessions(new CoreDeaths(), c::clientGone, android.os.SystemClock::uptimeMillis,
                    (ms, look) -> GONE.schedule(look, ms, java.util.concurrent.TimeUnit.MILLISECONDS));
            c.heard(sessions::heard);
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_SESSION, sessions);
            // level 5: the remote's requests for the image's own apps (the network API app), the menu engine's
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_CONTROL, new org.lumen.core.ControlCap(CoreHolder::engine));
        }
        return calls;
    }

    static synchronized CoreSessions sessions() {
        calls();
        return sessions;
    }

    /** The modules' settings as Core keeps them (the store LumenCore.start hands over; empty before). */
    static final ModuleSettings.Store STORE = new ModuleSettings.Store() {
        @Override public Map<String, String> all(String pkg) {
            ModuleSettings.Store s = settings;
            return s == null ? Collections.emptyMap() : s.all(pkg);
        }

        @Override public boolean put(String pkg, String key, String value) {
            ModuleSettings.Store s = settings;
            boolean done = s != null && s.put(pkg, key, value);
            if (done) noted(pkg, key);
            return done;
        }

        @Override public boolean remove(String pkg, String key) {
            ModuleSettings.Store s = settings;
            boolean done = s != null && s.remove(pkg, key);
            if (done) noted(pkg, key);
            return done;
        }
    };

    /** A running module's live line under a row changed (CoreProtocol.noteKey): the menu reads it again. */
    static volatile java.util.function.BiConsumer<String, String> noteChanged = (pkg, key) -> { };

    private static void noted(String pkg, String key) {
        if (key != null && key.startsWith(org.lumen.moduleapi.CoreProtocol.NOTE_KEY_PREFIX)) noteChanged.accept(pkg, key);
    }

    /** The rows the installed module of a package declares (LumenCore.start hands over ModuleMenu's), null before. */
    static volatile java.util.function.Function<String, org.lumen.moduleapi.ModuleRows> rowsOf = pkg -> null;

    /** The values of the rows Store modules declare (every change an event "PACKAGE/ID=VALUE"). */
    static final org.lumen.core.ModuleRowValues ROWS = new org.lumen.core.ModuleRowValues(STORE, pkg -> rowsOf.apply(pkg),
            (key, value) -> EVENTS.post(org.lumen.moduleapi.CoreProtocol.EV_FEATURE, key + "=" + value));
}
