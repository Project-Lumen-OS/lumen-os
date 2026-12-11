// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's capability "settings": a small key/value store per module that Core
 * keeps (the module's choices survive its own update or a clear of its data; Core's backup carries them), keyed by the
 * calling package. Limits keep one module from filling the projector app's storage: {@link #MAX_KEYS} keys, keys of
 * {@link #MAX_KEY} characters ([a-z0-9_.-]), values of {@link #MAX_VALUE} characters. Only a module's own keys are
 * visible to it. Plain Java: the projector app hands over the store ({@link Store}, SharedPreferences per module).
 */
public final class ModuleSettings implements CoreCalls.Capability {
    static final int MAX_KEYS = 64, MAX_KEY = 64, MAX_VALUE = 4096;

    /** The store of one module's settings (Android: a SharedPreferences file per package). */
    public interface Store {
        Map<String, String> all(String pkg);

        boolean put(String pkg, String key, String value);

        boolean remove(String pkg, String key);
    }

    private final Store store;

    public ModuleSettings(Store store) { this.store = store; }

    @Override public String[] verbs() { return new String[] {"get", "put", "remove", "all"}; }

    @Override public Map<String, String> limits() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("max_keys", String.valueOf(MAX_KEYS));
        m.put("max_key", String.valueOf(MAX_KEY));
        m.put("max_value", String.valueOf(MAX_VALUE));
        return m;
    }

    @Override public synchronized Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        String pkg = client instanceof CoreCalls.Caller ? ((CoreCalls.Caller) client).pkg : null;
        Map<String, Object> r = new LinkedHashMap<>();
        if (pkg == null || pkg.isEmpty()) {
            r.put(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_LIMIT);
            return verbs(verb) ? fail(r) : null;
        }
        String key = str(args, CoreProtocol.KEY_KEY);
        switch (verb) {
            case "get": {
                if (!key(key)) return fail(bad(r));
                String v = store.all(pkg).get(key);
                if (v != null) r.put(CoreProtocol.KEY_VALUE, v);
                return r;
            }
            case "put": {
                String value = str(args, CoreProtocol.KEY_VALUE);
                if (!key(key) || value == null) return fail(bad(r));
                Map<String, String> all = store.all(pkg);
                if (value.length() > MAX_VALUE || (!all.containsKey(key) && all.size() >= MAX_KEYS)) {
                    r.put(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_LIMIT);
                    return fail(r);
                }
                if (!store.put(pkg, key, value)) return fail(r);
                return r;
            }
            case "remove":
                if (!key(key)) return fail(bad(r));
                store.remove(pkg, key);
                return r;
            case "all": {
                Map<String, String> all = new TreeMap<>(store.all(pkg));
                r.put(CoreProtocol.KEY_KEYS, all.keySet().toArray(new String[0]));
                r.put(CoreProtocol.KEY_VALUES, all.values().toArray(new String[0]));
                return r;
            }
            default:
                return null;
        }
    }

    private boolean verbs(String verb) {
        for (String v : verbs()) if (v.equals(verb)) return true;
        return false;
    }

    /** A refused write: CoreCalls answers ok=false with the reason this map carries. */
    private static Map<String, Object> fail(Map<String, Object> r) {
        r.put(CoreProtocol.KEY_OK, false);
        r.putIfAbsent(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_FAILED);
        return r;
    }

    private static Map<String, Object> bad(Map<String, Object> r) {
        r.put(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_BAD_ARGS);
        return r;
    }

    static boolean key(String k) {
        return k != null && !k.isEmpty() && k.length() <= MAX_KEY && k.matches("[a-z0-9_.-]+");
    }

    private static String str(Map<String, Object> args, String key) {
        Object v = args == null ? null : args.get(key);
        return v instanceof String ? (String) v : null;
    }
}
