// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;
import android.view.KeyEvent;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A module that must see remote keys before the app in front while something of its own is on screen (the developer
 * cards of lumen-signal and lumen-sensors: holding OK opens the full panel). One hook at a time. While a hook is set
 * KeyFilterService runs and gives it every key first; a key the hook does not take goes on unchanged (to the keyboard
 * binds, then to the app). No hook: the filter runs only for the keyboard binds, as before.
 */
public final class KeyHook {
    /** Called on the main thread for every key event. True = consumed, the app in front never sees it. */
    public interface Hook {
        boolean onKey(KeyEvent e);
    }

    /**
     * Settings.Secure flag, 1 while a hook is set (a developer card is on screen and a held OK opens its full panel):
     * Lumen Home reads it before its own long OK press (the tile menu), so the hold that opens the card does not also
     * open Home's menu (a tester 2026-11-19: \"Customize home\" came up under the sensor card). Home keeps the same name.
     */
    public static final String OK_HOLD = "lumen_card_ok_hold";

    private static volatile Hook sHook;
    /** Windows of this app that have the input focus now (weak: a window gone without a word does not stay). */
    private static final Set<Object> FOCUSED = Collections.newSetFromMap(new WeakHashMap<>());
    /** Lumen panels in front now, with or without the focus yet: a menu panel shown, a screen of the app resumed. */
    private static final Set<Object> FRONT = Collections.newSetFromMap(new WeakHashMap<>());
    /** Told on the main thread whenever {@link #appHasKeys} may have changed (the developer overlays). */
    private static final List<Runnable> WATCHERS = new CopyOnWriteArrayList<>();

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

    /**
     * A window of this app got or lost the input focus (the shared panel host's windows, every activity of the app,
     * lumen-signal CardHold follows those).
     * While one has it, a key is that window's: a module hook's card acts on no key (2026-11-21, OK on the
     * gear of the quick menu opened over the signal panel switched the panel's option instead of opening the menu).
     */
    public static void windowFocus(Object window, boolean focused) {
        if (put(FOCUSED, window, focused)) changed();
    }

    /**
     * A Lumen panel came in front or went ({@code panel}: the shared menu host's panel, an activity of the app). It
     * counts at once, before its window has the focus: an overlay above it must not keep or take the keys meanwhile.
     */
    public static void front(Object panel, boolean on) {
        if (put(FRONT, panel, on)) changed();
    }

    /**
     * True while the keys belong to a Lumen panel: a window of this app has the input focus or a panel is in front.
     * Then no developer overlay takes a key or the focus (lumen-signal OverlayWindow, OkHold.shown).
     */
    public static boolean appHasKeys() {
        synchronized (FOCUSED) {
            return !FOCUSED.isEmpty() || !FRONT.isEmpty();
        }
    }

    /** {@code r} runs whenever {@link #appHasKeys} may have changed (once per runnable). */
    public static void watch(Runnable r) {
        if (!WATCHERS.contains(r)) WATCHERS.add(r);
    }

    private static boolean put(Set<Object> set, Object o, boolean in) {
        synchronized (FOCUSED) {
            return in ? set.add(o) : set.remove(o);
        }
    }

    private static void changed() {
        for (Runnable r : WATCHERS) r.run();
    }

    /** The key for the hook first: true when it took the key. */
    static boolean take(KeyEvent e) {
        Hook h = sHook;
        return h != null && h.onKey(e);
    }
}
