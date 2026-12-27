// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Arrays;

/**
 * The apps the user gave his keys, kept by the projector app (one value per Android key code, so the same key of
 * any remote of any model opens the same app; it survives a restart). On first use it takes over the two app keys
 * of the old settings rows (AppSlots slot 3 and 4, prefs app_slots), each with the key that followed it.
 */
public final class KeyBinds {
    static final String TAG = "LumenKeys";
    static final String PREFS = "lumen_key_binds";
    static final String OLD_PREFS = "app_slots";
    /** old slot -> the key codes it served: slot 3 = TV_SATELLITE + TV_TERRESTRIAL_DIGITAL, 4 = TV_SATELLITE_BS + _CS */
    private static final int[][] OLD_SLOTS = {{3, 237, 236}, {4, 238, 239}};

    private final SharedPreferences prefs;

    KeyBinds(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public static KeyBinds of(Context c) {
        Context app = c.getApplicationContext();
        KeyBinds b = new KeyBinds(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE));
        b.migrate(app.getSharedPreferences(OLD_PREFS, Context.MODE_PRIVATE));
        return b;
    }

    private static String key(int code) {
        return "k" + code;
    }

    /** The app of the key, null = as before. */
    public String app(int code) {
        return prefs.getString(key(code), null);
    }

    /** Gives the key an app; null = as before. A key that may not be given an app is refused. */
    public boolean set(int code, String pkg) {
        if (pkg != null && !KeyRules.bindable(code)) {
            Log.w(TAG, "refused: " + KeyRules.label(code) + " is not a key a user may change");
            return false;
        }
        SharedPreferences.Editor e = prefs.edit();
        if (pkg == null) e.remove(key(code)); else e.putString(key(code), pkg);
        e.apply();
        Log.i(TAG, KeyRules.label(code) + " -> " + (pkg == null ? "as before" : pkg));
        return true;
    }

    /** Every key back as before. */
    public void clearAll() {
        SharedPreferences.Editor e = prefs.edit();
        for (int code : bound()) e.remove(key(code));
        e.apply();
        Log.i(TAG, "every key as before");
    }

    /** Every key given a value that starts with {@code prefix} (the actions of a removed Store module) back as before. */
    public void forget(String prefix) {
        SharedPreferences.Editor e = prefs.edit();
        boolean any = false;
        for (int code : bound()) {
            String v = app(code);
            if (v != null && v.startsWith(prefix)) {
                e.remove(key(code));
                any = true;
                Log.i(TAG, KeyRules.label(code) + " -> as before (" + v + " gone)");
            }
        }
        if (any) e.apply();
    }

    /** The keys that have an app, in table order. */
    public int[] bound() {
        int[] all = KeyRules.codes();
        int[] out = new int[all.length];
        int n = 0;
        for (int code : all) if (app(code) != null) out[n++] = code;
        return Arrays.copyOf(out, n);
    }

    /** A keyboard key has an app (the key filter must run). */
    public boolean anyKeyboard() {
        for (int code : bound()) if (!KeyRules.remote(code)) return true;
        return false;
    }

    /** In the new file with the keys that came: what the old slots say is not asked any more. */
    private static final String TAKEN = "old_slots_taken";

    /** Once: the old slots are removed after the take-over, when it is on the disk. */
    void migrate(SharedPreferences old) {
        if (old.getString("slot3", null) == null && old.getString("slot4", null) == null) return;
        SharedPreferences.Editor e = prefs.edit().putBoolean(TAKEN, true);
        for (int[] slot : prefs.getBoolean(TAKEN, false) ? new int[0][] : OLD_SLOTS) {
            String pkg = old.getString("slot" + slot[0], null);
            if (pkg == null) continue;
            for (int i = 1; i < slot.length; i++) {
                if (app(slot[i]) == null) e.putString(key(slot[i]), pkg);
            }
            Log.i(TAG, "old app key slot " + slot[0] + " -> " + pkg);
        }
        if (!e.commit()) Log.w(TAG, "old app keys: the disk did not take them, the old slots stay");
        else if (!old.edit().remove("slot3").remove("slot4").commit()) Log.w(TAG, "old app keys: the old slots stay, nobody reads them");
    }
}
