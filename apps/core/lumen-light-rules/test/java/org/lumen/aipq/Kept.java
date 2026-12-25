// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.Map;
import java.util.TreeMap;

/** Where the choice of the user is kept. It may refuse a value, forget it, or not answer. */
final class Kept implements OptionStore {
    final Map<String, Integer> values = new TreeMap<>();
    boolean refuses, forgets, broken;

    @Override public int get(String key, int none) {
        if (broken) throw new IllegalStateException("broken");
        return values.getOrDefault(key, none);
    }

    @Override public boolean put(String key, int value) {
        if (broken) throw new IllegalStateException("broken");
        if (!refuses && !forgets) values.put(key, value);
        return !refuses;
    }
}
