// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.Bundle;

import java.util.HashMap;
import java.util.Map;

/**
 * The Core's values between the wire (Bundle) and CoreCalls (Map): String, Boolean, Integer, Long, String[], int[] and
 * (level 9: the feed's planes, an overlay card's image) byte[] of at most CoreProtocol.MAX_BYTES travel; anything else
 * is left out, so a caller cannot slip a class of its own into the projector's process. The one
 * exception is the session token (CoreProtocol.KEY_TOKEN): a Binder of the module, which Core only watches for death.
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
                    || v instanceof String[] || v instanceof int[]
                    || (v instanceof byte[] && ((byte[]) v).length <= org.lumen.moduleapi.CoreProtocol.MAX_BYTES)) {
                m.put(k, v);
            } else if (v instanceof android.os.IBinder && org.lumen.moduleapi.CoreProtocol.KEY_TOKEN.equals(k)) {
                m.put(k, v);                                  // the session's death token, never called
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
            else if (v instanceof byte[]) b.putByteArray(k, (byte[]) v);
        }
        return b;
    }
}
