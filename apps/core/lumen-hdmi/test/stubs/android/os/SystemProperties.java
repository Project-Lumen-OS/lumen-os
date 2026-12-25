// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

import java.util.HashMap;
import java.util.Map;

/** Stand-in: the system properties as a map that the test reads and writes. */
public final class SystemProperties {
    public static final Map<String, String> P = new HashMap<>();

    private SystemProperties() {}

    public static String get(String key, String def) {
        String v = P.get(key);
        return v == null ? def : v;
    }

    public static void set(String key, String value) { P.put(key, value); }
}
