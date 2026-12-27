// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

/** Host stub of the two interfaces the keys package uses. */
public interface SharedPreferences {
    String getString(String key, String def);

    boolean getBoolean(String key, boolean def);

    Editor edit();

    interface Editor {
        Editor putString(String key, String value);

        Editor putBoolean(String key, boolean value);

        Editor remove(String key);

        void apply();

        boolean commit();
    }
}
