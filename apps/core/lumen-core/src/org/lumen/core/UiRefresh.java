// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The stock rule for the UI refresh rate, as plain Java (host-tested, UiRateFamilyTest). Android side:
 * {@link org.lumen.core.android.UiRefreshDriver}; the family that has the rule names the vendor's two properties
 * (its vendor layer, org.lumen.projector.refresh.UiRateFamily).
 *
 * What a stock with a 120 Hz UI does (read in the stock trees and on a live stock unit, 2026-12-17):
 * <ul>
 * <li>its graphics HAL offers 1920x1080 at 120, 100, 60 and 50 Hz and the model's properties carry the flag "the UI
 *     supports 120 fps"; the models whose stock has no such flag offer 60 Hz only;</li>
 * <li>its system server takes the foreground package's rate from a list of packages (launcher, settings, file manager,
 *     app store, boot wizard, wireless screen ...) and, for a listed package, picks the display mode of exactly 120 Hz,
 *     but only while the vendor says the real panel timing runs at 120 Hz (a property the graphics HAL sets; the stock
 *     polls it once a second); with another timing the package gets 60 Hz. A listed package with no 120 Hz mode on the
 *     display is skipped. Every other package keeps the Android default (60 Hz).</li>
 * </ul>
 * Lumen runs the stock vendor under a LineageOS framework that has no such list, so its default stays 60 Hz everywhere
 * (live beta, 2026-12-16: modes 120/100/60/50, default mode 120, active mode 60). Lumen's equivalent of the list is
 * {@link #screens}: the screens of its own launcher, store, files, setup and the TV settings.
 */
public final class UiRefresh {
    private UiRefresh() {}

    /** The one rate of the stock list. */
    public static final int RATE = 120;
    /** The stock's own float tolerance: 119.88 and 120.00001 are both the 120 Hz mode. */
    static final float TOLERANCE = 0.5f;

    /** One display mode as Display.Mode reports it. */
    public static final class Mode {
        public final int id, width, height;
        public final float hz;

        public Mode(int id, int width, int height, float hz) {
            this.id = id;
            this.width = width;
            this.height = height;
            this.hz = hz;
        }

        @Override public String toString() { return id + ":" + width + "x" + height + "@" + hz; }
    }

    /**
     * The screens that count as Lumen's counterpart of the stock list: a whole package ({@code "pkg/"}) or one activity
     * ({@code "pkg/class"}): launcher, store, files (its list, not the player), setup and the Android TV settings. Never
     * the video players, casting, the HDMI input or the installer: a mode switch under a film is a blink.
     */
    public static Set<String> screens() {
        Set<String> s = new LinkedHashSet<>();
        s.add("org.lumen.home/");
        s.add("org.lumen.store/");
        s.add("org.lumen.files/org.lumen.files.ui.FilesActivity");
        s.add("org.lumen.setup/");
        s.add("com.android.tv.settings/");
        return Collections.unmodifiableSet(s);
    }

    /**
     * What to give back after a raise, if {@code now} is found and nobody has noted a raise: the value itself, or the
     * Android default (0) if it is {@link #RATE}. Nothing else in Lumen writes that, so a Core that the watchdog has
     * taken away with its notes left it there.
     */
    public static float before(float now) {
        return now == RATE ? 0f : now;
    }

    /** The stock's model flag: the property reads "1" and nothing else. */
    public static boolean offered(String flag) {
        return "1".equals(flag);
    }

    /**
     * The activity that decides: the first of {@code tops} (task top activities as {@code "pkg/class"}, front first)
     * whose package is not one of {@code transparent}. The panels and tools of the projector app and the eye cover are
     * translucent screens over what the user is doing (the menu over a film must not switch the display, the settings
     * over the launcher must not leave 120 Hz), so the screen under them decides. Null when there is none.
     */
    public static String front(List<String> tops, Set<String> transparent) {
        if (tops == null) return null;
        for (String t : tops) {
            if (t == null) continue;
            int i = t.indexOf('/');
            String pkg = i < 0 ? t : t.substring(0, i);
            if (pkg.isEmpty()) continue;
            if (transparent != null && transparent.contains(pkg)) continue;
            return t;
        }
        return null;
    }

    /** Whether the activity {@code pkg/class} is one of {@code screens}. */
    public static boolean listed(String top, Set<String> screens) {
        if (top == null || screens == null) return false;
        int i = top.indexOf('/');
        if (i <= 0) return false;
        return screens.contains(top.substring(0, i + 1)) || screens.contains(top);
    }

    /**
     * The mode of {@link #RATE} Hz at the size of {@code current} (the stock's findModeByRefreshRate over the display's
     * modes), null when the display has none: the stock then skips the request.
     */
    public static Mode target(List<Mode> modes, Mode current) {
        if (modes == null || current == null) return null;
        Mode best = null;
        for (Mode m : modes) {
            if (m.width != current.width || m.height != current.height) continue;
            if (Math.abs(m.hz - RATE) > TOLERANCE) continue;
            if (best == null || m.id < best.id) best = m;
        }
        return best;
    }

    /**
     * The refresh rate to ask the display for now: {@link #RATE} for a Lumen screen while the model's stock UI is a
     * 120 Hz one, the real panel timing is 120 Hz and the display has a 120 Hz mode of the current size; 0 for everything
     * else (no request, the Android default).
     *
     * @param flag     the value of the model's stock flag property
     * @param timingHz the value of the vendor's panel timing property (0 when unset)
     * @param tops     the task top activities, front first
     */
    public static int request(String flag, int timingHz, List<String> tops, Set<String> transparent, Set<String> screens,
                              List<Mode> modes, Mode current) {
        if (!offered(flag)) return 0;
        if (timingHz != RATE) return 0;
        if (!listed(front(tops, transparent), screens)) return 0;
        return target(modes, current) == null ? 0 : RATE;
    }
}
