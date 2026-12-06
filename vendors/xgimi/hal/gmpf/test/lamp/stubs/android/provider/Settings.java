// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.provider;

public final class Settings {
    public static final class Secure {
        public static String components = "org.lumen.projector/.dream.ClockDream";
        public static String getString(android.content.ContentResolver r, String key) { return components; }
    }
}
