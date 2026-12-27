// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;
import android.view.KeyEvent;

/**
 * A module that must see remote keys before the app in front while something of its own is on screen (the developer
 * cards of lumen-signal and lumen-sensors: holding OK opens the full panel). One hook at a time. While a hook is set
 * KeyFilterService runs and gives it every key first; a key the hook does not take goes on unchanged (to the keyboard
 * binds, then to the app). No hook: the filter runs only for the keyboard binds, as before. Whether the keys belong to a window of the
 * app itself is {@link org.lumen.projector.ui.KeyFocus}.
 */
public final class KeyHook {
    /** Called on the main thread for every key event. True = consumed, the app in front never sees it. */
    public interface Hook {
        boolean onKey(KeyEvent e);
    }

    /**
     * Settings.Secure flag, 1 while a hook is set (a developer card is on screen and a held OK opens its full panel):
     * Lumen Home reads it before its own long OK press (the tile menu), so the hold that opens the card does not also
     * open Home's menu under it. Home keeps the same name.
     */
    public static final String OK_HOLD = "lumen_card_ok_hold";

    private static volatile Hook sHook;

    private KeyHook() {}

    /** Sets ({@code h} non null) or clears the hook and turns the filter on or off to match. */
    public static void set(Context c, Hook h) {
        if (sHook == h) return;
        sHook = h;
        KeyFilter.hookChanged(c.getApplicationContext(), h != null);
    }

    /** No hook, and the filter set to what the keyboard binds want (app start: a filter left on by a dead process). */
    public static void clear(Context c) {
        sHook = null;
        KeyFilter.hookChanged(c.getApplicationContext(), false);
    }

    /** The key for the hook first: true when it took the key. */
    static boolean take(KeyEvent e) {
        Hook h = sHook;
        return h != null && h.onKey(e);
    }
}
