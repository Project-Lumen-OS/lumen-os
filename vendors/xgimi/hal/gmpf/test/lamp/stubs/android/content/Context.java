// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

import java.util.ArrayList;
import java.util.HashMap;

/** Host stub: preferences in memory (they outlive the lamp classes like the device-protected files do), receivers kept. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    public static final int RECEIVER_EXPORTED = 2;
    public static final HashMap<String, HashMap<String, Long>> PREFS = new HashMap<>();
    public static final ArrayList<BroadcastReceiver> RECEIVERS = new ArrayList<>();
    public static final ArrayList<IntentFilter> FILTERS = new ArrayList<>();
    /** Test: runs once after the next prefs commit. */
    public static Runnable afterCommit;

    public Context getApplicationContext() { return this; }
    public Context createDeviceProtectedStorageContext() { return this; }
    public ContentResolver getContentResolver() { return new ContentResolver(); }
    public <T> T getSystemService(Class<T> c) {
        try { return c.getDeclaredConstructor().newInstance(); } catch (Exception e) { return null; }
    }
    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, int flags) {
        RECEIVERS.add(r);
        FILTERS.add(f);
        return null;
    }
    /** Test: deliver a broadcast to every receiver whose filter names the action. */
    public void send(String action) {
        for (int i = 0; i < RECEIVERS.size(); i++) {
            if (FILTERS.get(i).actions.contains(action)) RECEIVERS.get(i).onReceive(this, new Intent(action));
        }
    }
    public SharedPreferences getSharedPreferences(String name, int mode) {
        final HashMap<String, Long> m = PREFS.computeIfAbsent(name, k -> new HashMap<>());
        return new SharedPreferences() {
            @Override public int getInt(String k, int def) { Long v = m.get(k); return v == null ? def : (int) (long) v; }
            @Override public long getLong(String k, long def) { Long v = m.get(k); return v == null ? def : v; }
            @Override public Editor edit() {
                return new Editor() {
                    private final ArrayList<Runnable> ops = new ArrayList<>();
                    @Override public Editor putInt(String k, int v) { ops.add(() -> m.put(k, (long) v)); return this; }
                    @Override public Editor putLong(String k, long v) { ops.add(() -> m.put(k, v)); return this; }
                    @Override public Editor remove(String k) { ops.add(() -> m.remove(k)); return this; }
                    @Override public Editor clear() { ops.add(m::clear); return this; }
                    @Override public boolean commit() {
                        for (Runnable r : ops) r.run();
                        Runnable h = afterCommit;
                        afterCommit = null;
                        if (h != null) h.run();
                        return true;
                    }
                };
            }
        };
    }
}
