// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.provider;

import android.content.ContentResolver;
import java.util.HashMap;
import java.util.Map;

public class Settings {
    public static class Secure {
        public static final String USER_SETUP_COMPLETE = "user_setup_complete", TV_USER_SETUP_COMPLETE = "tv_user_setup_complete";
        /** The values a test sets (the first-run setup's end); else the fallback. */
        public static final Map<String, String> VALUES = java.util.Collections.synchronizedMap(new HashMap<>());

        public static int getInt(ContentResolver resolver, String key, int fallback) {
            String v = VALUES.get(key);
            try {
                return v == null ? fallback : Integer.parseInt(v);
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
    }

    public static class Global {
        public static final String BOOT_COUNT = "boot_count";
        public static final Map<String, String> VALUES = java.util.Collections.synchronizedMap(new HashMap<>());
        public static volatile boolean unavailable;
        /** Runs before a write is stored (key, value): a test parks a writer there to order two apps' steps. */
        public static volatile java.util.function.BiConsumer<String, String> beforePut;

        public static int getInt(ContentResolver resolver, String key, int fallback) {
            String v = getString(resolver, key);
            try {
                return v == null ? fallback : Integer.parseInt(v);
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        public static String getString(ContentResolver resolver, String key) {
            if (unavailable) throw new IllegalStateException("settings unavailable");
            return VALUES.get(key);
        }

        public static boolean putInt(ContentResolver resolver, String key, int value) {
            return putString(resolver, key, Integer.toString(value));
        }

        public static boolean putString(ContentResolver resolver, String key, String value) {
            if (unavailable) throw new IllegalStateException("settings unavailable");
            java.util.function.BiConsumer<String, String> hook = beforePut;
            if (hook != null) hook.accept(key, value);
            VALUES.put(key, value);
            return true;
        }
    }
}
