// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

/**
 * Android's animation speed as one General row (TITAN Noir Max user, approved 2026-12-15): the three scales Android's
 * developer options set one by one (Settings.Global window_animation_scale, transition_animation_scale,
 * animator_duration_scale; the window manager follows each setting at once), here as one choice: normal (1x, Android's
 * default), fast (0.5x) or off (0). Scales that match none of them (set apart in the developer options) read as no
 * choice. Writing needs WRITE_SECURE_SETTINGS (the projector apps run as system).
 */
public final class AnimationSpeed {
    private static final String TAG = "LumenSystem";
    static final String WINDOW = "window_animation_scale", TRANSITION = "transition_animation_scale",
            ANIMATOR = "animator_duration_scale";
    static final String[] KEYS = {WINDOW, TRANSITION, ANIMATOR};
    public static final String NORMAL = "normal", FAST = "fast", OFF = "off";
    /** The choices in menu order (Android's default first) and their scale. */
    public static final String[] TOKENS = {NORMAL, FAST, OFF};
    static final float[] SCALES = {1f, 0.5f, 0f};

    private AnimationSpeed() { }

    /** The current choice, null when the three scales match no choice (or the read fails). */
    public static String get(Context c) {
        try {
            String token = null;
            for (String k : KEYS) {
                String t = token(Settings.Global.getFloat(c.getContentResolver(), k, 1f));
                if (t == null || (token != null && !token.equals(t))) return null;
                token = t;
            }
            return token;
        } catch (Throwable t) {
            Log.w(TAG, "animation speed read: " + t);
            return null;
        }
    }

    /** Writes the choice's scale into all three settings; false for an unknown token or a refused write. */
    public static boolean set(Context c, String token) {
        int i = index(token);
        if (i < 0) return false;
        try {
            boolean ok = true;
            for (String k : KEYS) ok &= Settings.Global.putFloat(c.getContentResolver(), k, SCALES[i]);
            return ok;
        } catch (Throwable t) {
            Log.w(TAG, "animation speed " + token + ": " + t);
            return false;
        }
    }

    static String token(float scale) {
        for (int i = 0; i < SCALES.length; i++) if (SCALES[i] == scale) return TOKENS[i];
        return null;
    }

    static int index(String token) {
        for (int i = 0; i < TOKENS.length; i++) if (TOKENS[i].equals(token)) return i;
        return -1;
    }
}
