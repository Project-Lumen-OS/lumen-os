// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.Map;
import java.util.TreeMap;

/** The preferences of the app: they outlive its process, and a full disk refuses a value or forgets it. */
final class Kept implements PictureHold.Store {
    final Map<String, Integer> values = new TreeMap<>();
    /** It refuses the keys that begin so, all with "". */
    String refuses;
    /** It says yes and keeps nothing. */
    boolean forgets;
    boolean broken;
    /** The keys that begin so cannot be read. */
    String unreadable;

    @Override public int get(String key, int none) {
        if (broken || unreadable != null && key.startsWith(unreadable)) throw new IllegalStateException("broken");
        return values.getOrDefault(key, none);
    }

    @Override public boolean put(String key, int value) {
        if (broken) throw new IllegalStateException("broken");
        if (refuses != null && key.startsWith(refuses)) return false;
        if (!forgets) values.put(key, value);
        return true;
    }

    /** The value under this key, null: none. */
    Integer of(String key) {
        Integer v = values.get(key);
        return v == null || v == PictureHold.NONE ? null : v;
    }
}
