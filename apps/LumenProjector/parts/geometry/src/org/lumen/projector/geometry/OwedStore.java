// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.Marks;

/**
 * The keys of {@link OwedCalls} on disk: device-protected (readable before the unlock). A key that is owed is there before put returns, or put
 * says no, also when the disk does not answer in time ({@link Marks#keepSoon}): a motor or the vendor waits for it.
 */
public final class OwedStore implements OwedCalls.Store {
    private static final String TAG = "LumenGeometry";
    private static final String FILE = "lumen_geometry";

    private static OwedCalls sCalls;

    private final SharedPreferences prefs;

    private OwedStore(Context c) { prefs = file(c, FILE); }

    /** The one list of this process. */
    public static synchronized OwedCalls calls(Context c) {
        if (sCalls == null) {
            sCalls = new OwedCalls(new OwedStore(c.getApplicationContext()), (key, e) -> Log.w(TAG, key + " stays owed: " + e));
        }
        return sCalls;
    }

    /** A key that an older version kept in a file of its own: owed here from now on, gone there. */
    public static void takeOver(Context c, String oldFile, String oldKey, String... keys) {
        try {
            takeOver(c, file(c, oldFile), oldKey, keys);
        } catch (Throwable t) {
            Log.w(TAG, oldFile + " " + oldKey + ": " + t);
        }
    }

    /** As {@link #takeOver(Context, String, String, String...)}, from a file that is open already. */
    public static void takeOver(Context c, SharedPreferences old, String oldKey, String... keys) {
        if (!old.contains(oldKey)) return;
        if (old.getBoolean(oldKey, false)) for (String k : keys) if (!calls(c).inherit(k)) return;
        Marks.paid(old, e -> e.remove(oldKey));
    }

    private static SharedPreferences file(Context c, String name) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    @Override public boolean get(String key) {
        try {
            return prefs.getBoolean(key, false);
        } catch (Throwable t) {
            Log.w(TAG, key + ": " + t);
            return false;
        }
    }

    @Override public boolean put(String key, boolean on) {
        try {
            if (on) return Marks.keepSoon(prefs, e -> e.putBoolean(key, true), key);
            Marks.paid(prefs, e -> e.putBoolean(key, false));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, key + "=" + on + ": " + t);
        }
        return false;
    }
}
