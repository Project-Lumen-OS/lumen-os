// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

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
    private static final Pattern KEY = Pattern.compile("[a-z0-9_.-]{1," + MAX_KEY + "}");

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
        if (!Arrays.asList(verbs()).contains(verb)) return null;
        String pkg = client instanceof CoreCalls.Caller ? ((CoreCalls.Caller) client).pkg : null;
        if (pkg == null || pkg.isEmpty()) return CoreCalls.error(CoreProtocol.ERR_LIMIT);
        if ("all".equals(verb)) {
            Map<String, String> all = new TreeMap<>(store.all(pkg));
            Map<String, Object> r = new LinkedHashMap<>();
            r.put(CoreProtocol.KEY_KEYS, all.keySet().toArray(new String[0]));
            r.put(CoreProtocol.KEY_VALUES, all.values().toArray(new String[0]));
            return r;
        }
        String key = str(args, CoreProtocol.KEY_KEY);
        if (key == null || !KEY.matcher(key).matches()) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
        if ("get".equals(verb)) {
            String value = store.all(pkg).get(key);
            return value == null ? Collections.emptyMap() : Collections.singletonMap(CoreProtocol.KEY_VALUE, value);
        }
        if ("put".equals(verb)) return put(pkg, key, str(args, CoreProtocol.KEY_VALUE));
        store.remove(pkg, key);                            // the last of the verbs
        return Collections.emptyMap();
    }

    private Map<String, Object> put(String pkg, String key, String value) {
        if (value == null) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
        Map<String, String> all = store.all(pkg);
        if (value.length() > MAX_VALUE || (!all.containsKey(key) && all.size() >= MAX_KEYS)) return CoreCalls.error(CoreProtocol.ERR_LIMIT);
        return store.put(pkg, key, value) ? Collections.emptyMap() : CoreCalls.error(CoreProtocol.ERR_FAILED);
    }

    private static String str(Map<String, Object> args, String key) {
        Object v = args == null ? null : args.get(key);
        return v instanceof String ? (String) v : null;
    }
}
