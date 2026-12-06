// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.provider;

import java.util.HashMap;

public final class Settings {
    public static final class Global {
        public static final HashMap<String, Integer> VALUES = new HashMap<>();
        public static boolean putInt(android.content.ContentResolver r, String key, int v) { VALUES.put(key, v); return true; }
    }
    /** core power/SleepRule (the adapter's Family names its stock facts): compiled, never asked here */
    public static final class Secure {
        public static int getInt(android.content.ContentResolver r, String key, int def) { return def; }
    }
}
