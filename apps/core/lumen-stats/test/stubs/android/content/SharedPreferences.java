// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

public interface SharedPreferences {
    boolean getBoolean(String key, boolean def);
    String getString(String key, String def);
    long getLong(String key, long def);
    int getInt(String key, int def);
    Editor edit();

    interface Editor {
        Editor putBoolean(String key, boolean value);
        Editor putString(String key, String value);
        Editor putLong(String key, long value);
        Editor putInt(String key, int value);
        Editor remove(String key);
        void apply();
        boolean commit();
    }
}
