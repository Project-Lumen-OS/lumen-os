// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

import java.util.ArrayList;
import java.util.HashMap;

/** Host stub: the system services of the scenario, preferences in memory, receivers kept. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    public static final int RECEIVER_EXPORTED = 2;
    public static final HashMap<String, HashMap<String, String>> PREFS = new HashMap<>();
    public static final ArrayList<BroadcastReceiver> RECEIVERS = new ArrayList<>();
    public final HashMap<Class<?>, Object> services = new HashMap<>();

    public Context getApplicationContext() { return this; }
    public ContentResolver getContentResolver() { return new ContentResolver(); }
    public <T> T getSystemService(Class<T> c) { return c.cast(services.get(c)); }
    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, String permission, android.os.Handler h, int flags) {
        RECEIVERS.add(r);
        return null;
    }
    public SharedPreferences getSharedPreferences(String name, int mode) {
        final HashMap<String, String> m = PREFS.computeIfAbsent(name, k -> new HashMap<>());
        return new SharedPreferences() {
            @Override public String getString(String k, String def) { return m.getOrDefault(k, def); }
            @Override public Editor edit() {
                return new Editor() {
                    @Override public Editor putString(String k, String v) { m.put(k, v); return this; }
                    @Override public Editor remove(String k) { m.remove(k); return this; }
                    @Override public void apply() {}
                };
            }
        };
    }
}
