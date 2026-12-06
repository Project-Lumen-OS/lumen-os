// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.provider;

import android.content.ContentResolver;

import java.util.HashMap;
import java.util.Map;

/** Host stub for test/power SleepRuleTest: Settings.Secure as an in-memory table. */
public final class Settings {
    private Settings() {}

    public static final class Secure {
        public static final Map<String, Integer> VALUES = new HashMap<>();

        private Secure() {}

        public static int getInt(ContentResolver cr, String name, int def) {
            Integer v = VALUES.get(name);
            return v == null ? def : v;
        }
    }
}
