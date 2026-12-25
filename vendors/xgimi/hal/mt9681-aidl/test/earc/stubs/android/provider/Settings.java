// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.provider;

import java.util.HashMap;

public final class Settings {
    public static final class Global {
        public static final HashMap<String, Integer> VALUES = new HashMap<>();
        public static boolean putInt(android.content.ContentResolver r, String key, int v) { VALUES.put(key, v); return true; }
    }
}
