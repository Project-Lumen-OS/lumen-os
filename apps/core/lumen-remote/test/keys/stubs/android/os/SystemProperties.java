// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

import java.util.HashMap;
import java.util.Map;

/** Test stub: properties from a map the test fills. */
public final class SystemProperties {
    public static final Map<String, String> VALUES = new HashMap<>();

    public static String get(String key, String def) {
        String v = VALUES.get(key);
        return v == null ? def : v;
    }
}
