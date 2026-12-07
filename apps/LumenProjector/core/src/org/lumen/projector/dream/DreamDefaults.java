// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import org.lumen.system.ScreensaverShow;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * MODULE "screensaver", Lumen OS 1.0.1: which screensaver the one-shot default (DreamSettings
 * .applyDefaultsOnce, marker dream_defaults_v2) chooses. Plain Java (component names as "pkg/cls"
 * strings, no Android calls): host test test/dream/DreamDefaultsTest (sh test/dream/run.sh). Which dream each choice is
 * and which one is active is the one shared list of every projector, lumen-system ScreensaverShow (also the menu's
 * settings.screensaver_show row); the one-shot default stays here.
 *
 * The default is Lumen Home's Gallery (2026-12-07: random photos by itself, nothing to choose: landscapes from
 * the internet, the saved Photos and a plugged-in USB stick; before it the living sky, Lumen OS 1.0.1). Projectors
 * upgraded over the air keep what an earlier image chose in Settings.Secure screensaver_components (the sky, the 1.0
 * clock, an Android TV default). Only those values, or none at all, are replaced (once, marker dream_defaults_v3);
 * anything else is the user's choice and stays. A pick of the sky or the clock looks the same as an earlier default and
 * is replaced once (later picks are never touched again).
 */
final class DreamDefaults {
    private DreamDefaults() {}

    static final String SKY = ScreensaverShow.dream(ScreensaverShow.SKY);
    static final String CLOCK = ScreensaverShow.dream(ScreensaverShow.CLOCK);
    static final String IDLE = "org.lumen.projector/org.lumen.projector.dream.StandbyIdleDream";
    /** Lumen Home's Gallery screensaver: the default (2026-12-07). */
    static final String GALLERY = ScreensaverShow.dream(ScreensaverShow.GALLERY);
    /** Lumen Home's Photos screensaver (1.1): only ever the user's choice, never a default. */
    static final String PHOTOS = ScreensaverShow.dream(ScreensaverShow.PHOTOS);

    /** Defaults of earlier images: the living sky (1.0.1), the v1 clock, and the dreams Android / Android TV images name. */
    private static final Set<String> PREVIOUS = new HashSet<>(Arrays.asList(
            SKY,
            CLOCK,
            "com.android.dreams.basic/com.android.dreams.basic.Colors",          // TvFrameworkOverlay
            "com.google.android.backdrop/com.google.android.backdrop.Backdrop",  // Android TV (Ambient)
            "com.google.android.deskclock/com.android.deskclock.Screensaver",    // AOSP framework default
            "com.android.deskclock/com.android.deskclock.Screensaver"));

    static DreamActive active(String comps, boolean galleryInstalled) {
        if (isUnset(comps)) return galleryInstalled ? DreamActive.DEFAULT : DreamActive.CLOCK;
        if (GALLERY.equals(first(comps))) return DreamActive.ALREADY;
        if (!onlyPrevious(comps)) return DreamActive.KEEP;
        return galleryInstalled ? DreamActive.DEFAULT : DreamActive.KEEP;
    }

    /**
     * Screensaver off (IdleOwner: the blank standby dream is active): the choice it returns to when it is
     * turned on again (IdleOwner's saved components) becomes the Gallery when it is unset, the standby dream
     * itself or a previous default. Screensaver_components is not written: IdleOwner would read that as a
     * screensaver chosen elsewhere and turn it on.
     */
    static boolean savedToDefault(String saved, boolean galleryInstalled) {
        if (!galleryInstalled) return false;
        return isUnset(saved) || IDLE.equals(first(saved)) || (!GALLERY.equals(first(saved)) && onlyPrevious(saved));
    }

    static DreamShown shown(String comps) {
        String t = ScreensaverShow.token(comps);
        return t == null ? DreamShown.OTHER : DreamShown.valueOf(t.toUpperCase(java.util.Locale.ROOT));
    }

    /**
     * The Show row's choices in the shared order (ScreensaverShow.options): the living sky, Gallery, Photos (each while
     * installed), our clock (always: it is this app's own dream).
     */
    static DreamShown[] showChoices(boolean skyInstalled, boolean galleryInstalled, boolean photosInstalled) {
        List<String> t = ScreensaverShow.options(d -> d.equals(SKY) ? skyInstalled : d.equals(GALLERY) ? galleryInstalled
                : d.equals(PHOTOS) ? photosInstalled : d.equals(CLOCK));
        DreamShown[] all = new DreamShown[t.size()];
        for (int i = 0; i < all.length; i++) all[i] = DreamShown.valueOf(t.get(i).toUpperCase(java.util.Locale.ROOT));
        return all;
    }

    /** Where {@code shown} is among the choices; -1 (the row shows no choice) for another dream. */
    static int indexOf(DreamShown[] choices, DreamShown shown) {
        if (shown == DreamShown.OTHER) return -1;
        for (int i = 0; i < choices.length; i++) if (choices[i] == shown) return i;
        return -1;
    }

    /** The blank standby dream is the active one (IdleOwner: screensaver off). */
    static boolean isIdle(String comps) {
        return IDLE.equals(first(comps));
    }

    private static boolean isUnset(String comps) {
        return comps == null || comps.trim().isEmpty();
    }

    /** Every entry of the comma-separated list is a previous default (or unreadable: no usable dream). */
    private static boolean onlyPrevious(String comps) {
        for (String e : comps.split(",")) {
            String n = normalize(e);
            if (n != null && !PREVIOUS.contains(n)) return false;
        }
        return true;
    }

    private static String first(String comps) {
        return isUnset(comps) ? null : normalize(comps.split(",")[0]);
    }

    /** "pkg/cls" as ComponentName.unflattenFromString reads it (ScreensaverShow.normalize). */
    static String normalize(String flat) {
        return ScreensaverShow.normalize(flat);
    }
}
