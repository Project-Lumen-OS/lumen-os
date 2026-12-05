// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.provider;

import android.content.ContentResolver;

public final class Settings {
    public static final class Secure {
        public static final String ENABLED_ACCESSIBILITY_SERVICES = "enabled_accessibility_services";
        public static final String ACCESSIBILITY_ENABLED = "accessibility_enabled";

        public static String getString(ContentResolver r, String k) { return r.secure.get(k); }

        public static boolean putString(ContentResolver r, String k, String v) { r.secure.put(k, v); return true; }

        public static boolean putInt(ContentResolver r, String k, int v) { r.secure.put(k, String.valueOf(v)); return true; }
    }
}
