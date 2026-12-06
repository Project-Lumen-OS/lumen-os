// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

public interface SharedPreferences {
    String getString(String k, String def);
    Editor edit();

    interface Editor {
        Editor putString(String k, String v);
        Editor remove(String k);
        void apply();
    }
}
