// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.HashMap;
import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's capability "served": the value of a row a module serves, as the
 * family that keeps the row last set it (Dynamic laser: the preset), so a module that runs reads its setting without a
 * menu read (a menu read asks the vendor for every row). "served.value" with {@link CoreProtocol#KEY_ID}. Plain Java.
 */
public final class ServedValues implements CoreCalls.Capability {
    private final Map<String, String> values = new HashMap<>();

    /** The family set the row's value (ModuleSession.changed). */
    public synchronized void put(String feature, String value) {
        if (feature != null && value != null) values.put(feature, value);
    }

    @Override public String[] verbs() { return new String[] {"value"}; }

    @Override public synchronized Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        if (!"value".equals(verb)) return null;
        Map<String, Object> r = new HashMap<>();
        Object id = args == null ? null : args.get(CoreProtocol.KEY_ID);
        String v = id instanceof String ? values.get(id) : null;
        if (v != null) r.put(CoreProtocol.KEY_VALUE, v);
        return r;
    }
}
