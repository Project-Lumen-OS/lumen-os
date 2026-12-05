// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns KeyFilterService on only while it is needed: a keyboard key has an app, the "Remote buttons" screen waits
 * for a key (keyboard launch keys never reach a screen, Android opens their app first), or a module hook is set
 * (KeyHook: a developer card on screen). Off, no key passes through it.
 */
final class KeyFilter {
    /** What the keyboard binds and the screen want (null = not asked yet), and whether a KeyHook is set. */
    private static Boolean sBinds;
    private static boolean sHook;

    private KeyFilter() {}

    static void sync(Context c) {
        set(c, KeyBinds.of(c).anyKeyboard());
    }

    static void set(Context c, boolean on) {
        sBinds = on;
        apply(c, on || sHook);
    }

    static void hookChanged(Context c, boolean on) {
        sHook = on;
        apply(c, on || (sBinds != null ? sBinds : KeyBinds.of(c).anyKeyboard()));
        try {
            Settings.Secure.putInt(c.getContentResolver(), KeyHook.OK_HOLD, on ? 1 : 0);
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "card hold flag: " + t);
        }
    }

    private static void apply(Context c, boolean on) {
        try {
            String me = new ComponentName(c, KeyFilterService.class).flattenToString();
            String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String next = edit(list, me, on);
            if (next.equals(list == null ? "" : list)) return;
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            if (!next.isEmpty()) Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            Log.i(KeyBinds.TAG, "keyboard key filter " + (on ? "on" : "off"));
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "keyboard key filter: " + t);
        }
    }

    /** The enabled-services list with this service added or removed, every other service kept in its place. */
    static String edit(String list, String me, boolean on) {
        List<String> out = new ArrayList<>();
        if (list != null) {
            for (String s : list.split(":")) if (!s.isEmpty() && !s.equals(me)) out.add(s);
        }
        if (on) out.add(me);
        return String.join(":", out);
    }
}
