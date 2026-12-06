// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

public interface SharedPreferences {
    int getInt(String k, int def);
    long getLong(String k, long def);
    Editor edit();

    interface Editor {
        Editor putInt(String k, int v);
        Editor putLong(String k, long v);
        Editor remove(String k);
        Editor clear();
        boolean commit();
    }
}
