// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.Bundle;
import android.os.IBinder;

import java.util.HashMap;
import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;

/**
 * What a caller hands over (Bundle) as CoreCalls reads it (Map); the answer goes back with CoreClient.toBundle. String, Boolean, Integer, Long, String[], int[] and
 * (level 9: the feed's planes, an overlay card's image) byte[] of at most CoreProtocol.MAX_BYTES travel; anything else
 * is left out, so a caller cannot slip a class of its own into the projector's process. The one
 * exception is the session token (CoreProtocol.KEY_TOKEN): a Binder of the module, which Core only watches for death.
 */
final class Bundles {
    private Bundles() {}

    static Map<String, Object> toMap(Bundle extras) {
        Map<String, Object> m = new HashMap<>();
        if (extras == null) return m;
        for (String k : extras.keySet()) {
            Object v;
            try {
                v = extras.get(k);
            } catch (RuntimeException e) {
                continue;                                     // a class this process cannot read: dropped
            }
            boolean plain = v instanceof String || v instanceof Boolean || v instanceof Integer || v instanceof Long
                    || v instanceof String[] || v instanceof int[] || v instanceof byte[] b && b.length <= CoreProtocol.MAX_BYTES;
            boolean token = v instanceof IBinder && CoreProtocol.KEY_TOKEN.equals(k);       // the session's, never called
            if (plain || token) m.put(k, v);
        }
        return m;
    }
}
