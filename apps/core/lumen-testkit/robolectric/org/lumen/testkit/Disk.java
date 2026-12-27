// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

import org.robolectric.shadows.ShadowSystemClock;

/**
 * The disk under the preferences of an app in a Robolectric test: it can be full, answer late, and lose its power. As on Android a write that the
 * disk refused is in the memory of the process all the same, and a later one brings it along. Give it to the app as its context, or under
 * {@link AndroidCalls.App}.
 */
public final class Disk extends ContextWrapper {
    /** One for the context and the ones that come from it. */
    private static final class State {
        final Map<String, Prefs> files = new ConcurrentHashMap<>();
        volatile boolean full, late;
    }

    private final State state;
    private final String area;

    public Disk(Context base) { this(base, new State(), ""); }

    private Disk(Context base, State state, String area) {
        super(base);
        this.state = state;
        this.area = area;
    }

    /** From now on it refuses, or takes, every write. */
    public void full(boolean on) { state.full = on; }

    /** The next commit is on the disk only after whoever waits for it with a limit has given up. */
    public void late() { state.late = true; }

    /** The power is cut: the app finds what was on the disk. Its process has to end too ({@link AppProcess}). */
    public void powerCut() { for (Prefs p : state.files.values()) p.fromDisk(); }

    @Override public Context getApplicationContext() { return this; }

    @Override public Context createDeviceProtectedStorageContext() { return new Disk(super.createDeviceProtectedStorageContext(), state, "device/"); }

    @Override public SharedPreferences getSharedPreferences(String name, int mode) {
        return state.files.computeIfAbsent(area + name, n -> new Prefs(state, super.getSharedPreferences(name, mode)));
    }

    /** Nobody who has a limit waits any more. */
    private static void untilGivenUp() {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5));
        while (somebodyWaits()) LockSupport.parkNanos(5_000_000);
    }

    private static boolean somebodyWaits() {
        for (StackTraceElement[] stack : Thread.getAllStackTraces().values()) {
            for (StackTraceElement e : stack) {
                if (e.getClassName().equals("org.lumen.projector.Marks") && e.getMethodName().equals("within")) return true;
            }
        }
        return false;
    }

    private static final class Prefs implements SharedPreferences {
        private final State state;
        private final SharedPreferences memory;
        private Map<String, ?> disk;

        Prefs(State state, SharedPreferences memory) {
            this.state = state;
            this.memory = memory;
            disk = new HashMap<>(memory.getAll());
        }

        synchronized boolean write(List<Consumer<Editor>> changes) {
            Editor e = memory.edit();
            for (Consumer<Editor> c : changes) c.accept(e);
            e.commit();
            if (state.full) return false;
            disk = new HashMap<>(memory.getAll());
            return true;
        }

        @SuppressWarnings("unchecked")
        synchronized void fromDisk() {
            Editor e = memory.edit().clear();
            for (Map.Entry<String, ?> v : disk.entrySet()) {
                Object o = v.getValue();
                if (o instanceof Boolean) e.putBoolean(v.getKey(), (Boolean) o);
                else if (o instanceof Integer) e.putInt(v.getKey(), (Integer) o);
                else if (o instanceof Long) e.putLong(v.getKey(), (Long) o);
                else if (o instanceof Float) e.putFloat(v.getKey(), (Float) o);
                else if (o instanceof String) e.putString(v.getKey(), (String) o);
                else e.putStringSet(v.getKey(), (Set<String>) o);
            }
            e.commit();
        }

        @Override public Editor edit() { return new Changes(this); }

        @Override public Map<String, ?> getAll() { return memory.getAll(); }

        @Override public String getString(String key, String none) { return memory.getString(key, none); }

        @Override public Set<String> getStringSet(String key, Set<String> none) { return memory.getStringSet(key, none); }

        @Override public int getInt(String key, int none) { return memory.getInt(key, none); }

        @Override public long getLong(String key, long none) { return memory.getLong(key, none); }

        @Override public float getFloat(String key, float none) { return memory.getFloat(key, none); }

        @Override public boolean getBoolean(String key, boolean none) { return memory.getBoolean(key, none); }

        @Override public boolean contains(String key) { return memory.contains(key); }

        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { memory.registerOnSharedPreferenceChangeListener(l); }

        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { memory.unregisterOnSharedPreferenceChangeListener(l); }
    }

    private static final class Changes implements SharedPreferences.Editor {
        private final Prefs file;
        private final List<Consumer<SharedPreferences.Editor>> changes = new ArrayList<>();

        Changes(Prefs file) { this.file = file; }

        private SharedPreferences.Editor and(Consumer<SharedPreferences.Editor> change) {
            changes.add(change);
            return this;
        }

        @Override public SharedPreferences.Editor putString(String key, String v) { return and(e -> e.putString(key, v)); }

        @Override public SharedPreferences.Editor putStringSet(String key, Set<String> v) { return and(e -> e.putStringSet(key, v)); }

        @Override public SharedPreferences.Editor putInt(String key, int v) { return and(e -> e.putInt(key, v)); }

        @Override public SharedPreferences.Editor putLong(String key, long v) { return and(e -> e.putLong(key, v)); }

        @Override public SharedPreferences.Editor putFloat(String key, float v) { return and(e -> e.putFloat(key, v)); }

        @Override public SharedPreferences.Editor putBoolean(String key, boolean v) { return and(e -> e.putBoolean(key, v)); }

        @Override public SharedPreferences.Editor remove(String key) { return and(e -> e.remove(key)); }

        @Override public SharedPreferences.Editor clear() { return and(SharedPreferences.Editor::clear); }

        @Override public boolean commit() {
            if (file.state.late) {
                file.state.late = false;
                untilGivenUp();
            }
            return file.write(changes);
        }

        @Override public void apply() { file.write(changes); }
    }
}
