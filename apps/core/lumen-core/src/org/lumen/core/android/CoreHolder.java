// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import org.lumen.core.CoreCalls;
import org.lumen.core.CoreEvents;
import org.lumen.core.CoreSessions;
import org.lumen.core.ModuleSettings;
import org.lumen.netapi.Projector;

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
    /** The trusted module certificate digests; null = the projector's knownCerts resource (CoreGuard.moduleCerts). */
    static volatile java.util.Set<String> moduleCerts;
    static final Map<String, CoreCalls.Capability> CAPABILITIES = Collections.synchronizedMap(new LinkedHashMap<>());
    /** Core's events (every model): the projector app posts, modules poll (CoreProtocol.CAP_EVENTS). */
    static final CoreEvents EVENTS = new CoreEvents();
    /** The modules' settings store (LumenCore.start: SharedPreferences per module), null before the start. */
    static volatile ModuleSettings.Store settings;
    private static CoreCalls calls;

    /** A family's capability ("light", "frames"): its verbs become the Core operations NAME.VERB. */
    static void capability(String name, CoreCalls.Capability c) {
        if (name == null || c == null || name.isEmpty() || name.indexOf('.') >= 0) return;
        CAPABILITIES.put(name, c);
    }

    static synchronized CoreCalls calls() {
        if (calls == null) {
            calls = new CoreCalls(() -> {
                Supplier<Projector> p = projector;
                return p == null ? null : p.get();
            }, () -> serialSha256.get(), () -> lumenCode.get(), CAPABILITIES);
            CoreCalls c = calls;
            c.eventSeq(EVENTS::seq);
            // Core's own capabilities, the same on every model
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_EVENTS, EVENTS);
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_SETTINGS, new ModuleSettings(STORE));
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_ROWS, ROWS);
            CAPABILITIES.put(org.lumen.moduleapi.CoreProtocol.CAP_SESSION, new CoreSessions(new CoreDeaths(), c::clientGone));
        }
        return calls;
    }

    /** The modules' settings as Core keeps them (the store LumenCore.start hands over; empty before). */
    static final ModuleSettings.Store STORE = new ModuleSettings.Store() {
        @Override public Map<String, String> all(String pkg) {
            ModuleSettings.Store s = settings;
            return s == null ? Collections.emptyMap() : s.all(pkg);
        }

        @Override public boolean put(String pkg, String key, String value) {
            ModuleSettings.Store s = settings;
            return s != null && s.put(pkg, key, value);
        }

        @Override public boolean remove(String pkg, String key) {
            ModuleSettings.Store s = settings;
            return s != null && s.remove(pkg, key);
        }
    };

    /** The values of the rows Store modules declare (every change an event "PACKAGE/ID=VALUE"). */
    /** The rows the installed module of a package declares (LumenCore.start hands over ModuleMenu's), null before. */
    static volatile java.util.function.Function<String, org.lumen.moduleapi.ModuleRows> rowsOf = pkg -> null;

    static final org.lumen.core.ModuleRowValues ROWS = new org.lumen.core.ModuleRowValues(STORE, pkg -> rowsOf.apply(pkg),
            (key, value) -> EVENTS.post(org.lumen.moduleapi.CoreProtocol.EV_FEATURE, key + "=" + value));
}
