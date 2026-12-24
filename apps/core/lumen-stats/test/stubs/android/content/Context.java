// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

import android.content.pm.PackageManager;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Each app has private preferences and its own files; Settings.Global is shared by the separate resolvers. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    /** The packages the device has (every app asks the one package manager). */
    public static final Set<String> INSTALLED = new HashSet<>();
    public final Map<String, Boolean> preferences = new HashMap<>();
    public final Map<String, String> delivery = new HashMap<>();
    public final Map<String, Long> numbers = new HashMap<>();
    public String packageName = "org.lumen.projector";
    private File dir;
    public ContentResolver getContentResolver() { return null; }
    public String getPackageName() { return packageName; }
    public PackageManager getPackageManager() { return new PackageManager(packageName); }
    public Context createDeviceProtectedStorageContext() { return this; }
    public Context getApplicationContext() { return this; }

    /** The app's own files: a fresh folder under java.io.tmpdir, made at the first ask (deleteOnExit). */
    public synchronized File getFilesDir() {
        if (dir == null) {
            try {
                dir = java.nio.file.Files.createTempDirectory("lumen_app.").toFile();
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return dir;
    }

    public File getCacheDir() { return getFilesDir(); }

    public SharedPreferences getSharedPreferences(String file, int mode) {
        return new SharedPreferences() {
            public boolean getBoolean(String key, boolean def) { return preferences.getOrDefault(file + "/" + key, def); }
            public String getString(String key, String def) { return delivery.getOrDefault(file + "/" + key, def); }
            public long getLong(String key, long def) { return numbers.getOrDefault(file + "/" + key, def); }
            public int getInt(String key, int def) { return (int) (long) numbers.getOrDefault(file + "/" + key, (long) def); }
            public Editor edit() {
                return new Editor() {
                    public Editor putBoolean(String key, boolean value) { preferences.put(file + "/" + key, value); return this; }
                    public Editor putString(String key, String value) { delivery.put(file + "/" + key, value); return this; }
                    public Editor putLong(String key, long value) { numbers.put(file + "/" + key, value); return this; }
                    public Editor putInt(String key, int value) { numbers.put(file + "/" + key, (long) value); return this; }
                    public Editor remove(String key) {
                        preferences.remove(file + "/" + key);
                        delivery.remove(file + "/" + key);
                        numbers.remove(file + "/" + key);
                        return this;
                    }
                    public void apply() {}
                    public boolean commit() { return true; }
                };
            }
        };
    }
}
