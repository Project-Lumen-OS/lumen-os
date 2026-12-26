// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Whether the keys of the remote belong to a window of this app now. Every window host and every screen of the app says so here, and whoever
 * draws over all of them (the cards for developers) takes no key and no focus meanwhile: OK on the gear of the quick menu, opened over
 * the signal panel, switched an option of that panel. Main thread.
 */
public final class KeyFocus {
    /** Windows of this app that have the input focus now (weak: a window gone without a word does not stay). */
    private static final Set<Object> FOCUSED = Collections.newSetFromMap(new WeakHashMap<>());
    /** Lumen panels in front now, with or without the focus yet: a menu panel shown, a screen of the app resumed. */
    private static final Set<Object> FRONT = Collections.newSetFromMap(new WeakHashMap<>());
    private static final List<Runnable> WATCHERS = new CopyOnWriteArrayList<>();

    private KeyFocus() {}

    /** A window of this app got or lost the input focus. */
    public static void window(Object window, boolean focused) { put(FOCUSED, window, focused); }

    /**
     * A Lumen panel came in front or went. It counts at once, before its window has the focus: an overlay above it must not keep or take
     * the keys meanwhile.
     */
    public static void front(Object panel, boolean on) { put(FRONT, panel, on); }

    /** A window of this app has the input focus, or a panel is in front. */
    public static boolean ours() {
        synchronized (FOCUSED) {
            return !FOCUSED.isEmpty() || !FRONT.isEmpty();
        }
    }

    /** {@code r} runs whenever {@link #ours} may have changed (once per runnable). */
    public static void watch(Runnable r) {
        if (!WATCHERS.contains(r)) WATCHERS.add(r);
    }

    private static void put(Set<Object> set, Object o, boolean in) {
        boolean changed;
        synchronized (FOCUSED) {
            changed = in ? set.add(o) : set.remove(o);
        }
        if (changed) for (Runnable r : WATCHERS) r.run();
    }
}
