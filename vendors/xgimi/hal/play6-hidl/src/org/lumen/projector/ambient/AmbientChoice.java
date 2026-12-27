// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ambient;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;
import org.lumen.projector.power.LampLoan;

/** What the user has chosen for the ambient light: its colour and effect, stored as stock does, and its brightness. Any thread. */
public final class AmbientChoice {
    private static final String TAG = AmbientLight.TAG;

    /** Stock Settings.Global key and JSON (SystemUI SystemUtils.setAmbientLight / doubanfm AmbientBean). */
    public static final String GLOBAL_KEY = "ambient_light_data";
    public static final String[] COLORS = {"orange", "blue", "yellow", "green", "pink", "purple", "colorful", "none"};
    public static final String[] MODES = {"standard", "always", "rhythm"};
    /** The places in {@link #MODES} of the light that never moves and of the one that also breathes without music. */
    static final int ALWAYS = 1, RHYTHM = 2;
    static final int COLORFUL = 6;
    /** Stock "none": no light (the picture off, IGmpf 195(false) through power/Lamp, back on at the end). */
    public static final int NONE = 7;

    private static final String PREFS = "p6_ambient";
    /** Projector brightness while the light shows, 1..10; 0 = leave it. */
    private static final String K_LEVEL = "level";

    private AmbientChoice() {}

    /** The stored colour index into COLORS (stock default orange; unknown reads as orange). */
    public static int colorIndex(Context c) { return indexOf(COLORS, read(c, "color"), 0); }

    /** The stored effect index into MODES (stock default standard). */
    public static int modeIndex(Context c) { return indexOf(MODES, read(c, "mode"), 0); }

    public static void setColor(Context c, int i) {
        if (i >= 0 && i < COLORS.length) write(c, COLORS[i], MODES[modeIndex(c)]);
    }

    public static void setMode(Context c, int i) {
        if (i >= 0 && i < MODES.length) write(c, COLORS[colorIndex(c)], MODES[i]);
    }

    /** Brightness while the light shows (1..10), 0 = unchanged. */
    public static int level(Context c) {
        int v = prefs(c).getInt(K_LEVEL, 0);
        return v >= 1 && v <= 10 ? v : 0;
    }

    public static void setLevel(Context c, int v) {
        prefs(c).edit().putInt(K_LEVEL, v >= 1 && v <= 10 ? v : 0).apply();
    }

    private static String read(Context c, String field) {
        try {
            String s = Settings.Global.getString(c.getContentResolver(), GLOBAL_KEY);
            if (s == null || s.isEmpty()) return null;
            return new JSONObject(s).optString(field, null);
        } catch (Throwable t) {
            Log.w(TAG, GLOBAL_KEY + " unreadable: " + t);
            return null;
        }
    }

    private static void write(Context c, String color, String mode) {
        try {
            JSONObject o = new JSONObject();
            o.put("color", color);
            o.put("mode", mode);
            Settings.Global.putString(c.getContentResolver(), GLOBAL_KEY, o.toString());
            Log.i(TAG, GLOBAL_KEY + " = " + o);
        } catch (Throwable t) {
            Log.w(TAG, GLOBAL_KEY + " not written: " + t);
        }
    }

    private static int indexOf(String[] a, String v, int dflt) {
        if (v != null) for (int i = 0; i < a.length; i++) if (a[i].equals(v)) return i;
        return dflt;
    }

    static SharedPreferences prefs(Context c) { return LampLoan.file(c, PREFS); }
}
