// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.Bundle;

import java.util.HashMap;
import java.util.Map;

/**
 * The Core's values between the wire (Bundle) and CoreCalls (Map): String, Boolean, Integer, Long, String[] and int[]
 * travel; anything else is left out, so a caller cannot slip a class of its own into the projector's process.
 */
final class Bundles {
    private Bundles() {}

    static Map<String, Object> toMap(Bundle b) {
        Map<String, Object> m = new HashMap<>();
        if (b == null) return m;
        for (String k : b.keySet()) {
            Object v;
            try {
                v = b.get(k);
            } catch (RuntimeException e) {
                continue;                                     // a class this process cannot read: dropped
            }
            if (v instanceof String || v instanceof Boolean || v instanceof Integer || v instanceof Long
                    || v instanceof String[] || v instanceof int[]) {
                m.put(k, v);
            }
        }
        return m;
    }

    static Bundle fromMap(Map<String, Object> m) {
        Bundle b = new Bundle();
        for (Map.Entry<String, Object> e : m.entrySet()) {
            Object v = e.getValue();
            String k = e.getKey();
            if (v instanceof String) b.putString(k, (String) v);
            else if (v instanceof Boolean) b.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) b.putInt(k, (Integer) v);
            else if (v instanceof Long) b.putLong(k, (Long) v);
            else if (v instanceof String[]) b.putStringArray(k, (String[]) v);
            else if (v instanceof int[]) b.putIntArray(k, (int[]) v);
        }
        return b;
    }
}
