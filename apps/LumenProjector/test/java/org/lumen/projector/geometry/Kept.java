// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.HashMap;
import java.util.Map;

/** What Lumen keeps of the stored lens positions, for as long as a test runs. */
final class Kept implements LensMemory.Store {
    private final Map<String, String> values = new HashMap<>();

    @Override public String get(String key) { return values.get(key); }

    @Override public void put(String key, String value) {
        if (value == null) values.remove(key);
        else values.put(key, value);
    }
}
