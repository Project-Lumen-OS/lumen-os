// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import org.lumen.core.CoreCalls;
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
        }
        return calls;
    }
}
