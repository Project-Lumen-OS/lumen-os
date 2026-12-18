// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.provider.Settings;

/** AnimationSpeed against a map-backed Settings.Global: one choice over Android's three animation scales. */
public final class AnimationSpeedTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failed++;
    }

    private static Float v(String key) { return Settings.Global.FLOATS.get(key); }

    private static boolean all(float scale) {
        for (String k : AnimationSpeed.KEYS) if (!Float.valueOf(scale).equals(v(k))) return false;
        return true;
    }

    public static void main(String[] a) {
        Context c = new Context();
        check("normal".equals(AnimationSpeed.get(c)), "nothing stored: normal (Android's default 1x)");
        check(java.util.Arrays.equals(AnimationSpeed.TOKENS, new String[] {"normal", "fast", "off"}),
                "the choices in menu order: normal, fast, off");
        check(java.util.Arrays.equals(AnimationSpeed.KEYS,
                        new String[] {"window_animation_scale", "transition_animation_scale", "animator_duration_scale"}),
                "the three Android settings of the developer options");
        float[] scales = {1f, 0.5f, 0f};
        String[] tokens = {"normal", "fast", "off"};
        for (int i = 0; i < 3; i++) {
            int from = (i + 1) % 3;
            check(AnimationSpeed.set(c, tokens[from]), tokens[from] + ": set first");
            check(AnimationSpeed.set(c, tokens[i]), tokens[i] + ": set");
            check(all(scales[i]), tokens[i] + ": all three scales " + scales[i]);
            check(tokens[i].equals(AnimationSpeed.get(c)), tokens[i] + ": read back");
        }
        check(!AnimationSpeed.set(c, "slow"), "an unknown token is refused");
        check(all(0f), "a refused token writes nothing");
        Settings.Global.FLOATS.put("transition_animation_scale", 1f);
        check(AnimationSpeed.get(c) == null, "scales set apart in the developer options: no choice");
        Settings.Global.FLOATS.put("window_animation_scale", 1.5f);
        Settings.Global.FLOATS.put("transition_animation_scale", 1.5f);
        Settings.Global.FLOATS.put("animator_duration_scale", 1.5f);
        check(AnimationSpeed.get(c) == null, "a scale outside the choices (1.5x): no choice");
        Settings.Global.FLOATS.put("window_animation_scale", 0.5f);
        Settings.Global.FLOATS.put("transition_animation_scale", 0.5f);
        Settings.Global.FLOATS.put("animator_duration_scale", 0f);
        check(AnimationSpeed.get(c) == null, "the last scale decides nothing alone");
        Settings.Global.REFUSE = true;
        check(!AnimationSpeed.set(c, "normal"), "a provider that answers false: set reports failure");
        Settings.Global.REFUSE = false;
        Settings.Global.FAIL = true;
        check(AnimationSpeed.get(c) == null, "a refusing provider reads as no choice");
        check(!AnimationSpeed.set(c, "off"), "a refusing provider: set reports failure");
        Settings.Global.FAIL = false;
        if (failed > 0) System.exit(1);
    }
}
