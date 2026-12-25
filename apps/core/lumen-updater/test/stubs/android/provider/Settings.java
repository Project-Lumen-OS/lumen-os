// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.provider;

/**
 * Host stand-in of the system settings the shared sources read (org.lumen.privacy.NoContact reads lumen_no_contact):
 * VALUE is what Global.getInt answers, and while it is negative the setting cannot be read (the real stub jar throws),
 * which counts as the switch on. A test sets it to 0 (off) or 1 (on).
 */
public class Settings {
    public static class Global {
        public static volatile int VALUE = -1;

        public static int getInt(android.content.ContentResolver r, String name, int def) {
            if (VALUE < 0) throw new RuntimeException("Stub!");
            return VALUE;
        }

        public static boolean putInt(android.content.ContentResolver r, String name, int value) {
            VALUE = value;
            return true;
        }
    }
}
