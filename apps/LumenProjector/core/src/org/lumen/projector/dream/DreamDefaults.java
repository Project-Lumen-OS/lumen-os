// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * MODULE "screensaver", Lumen OS 1.0.1: which screensaver the one-shot default (DreamSettings
 * .applyDefaultsOnce, marker dream_defaults_v2) chooses. Plain Java (component names as "pkg/cls"
 * strings, no Android calls): host test test/dream/DreamDefaultsTest (sh test/dream/run.sh).
 *
 * The default is Lumen Home's living sky. Projectors upgraded over the air keep what an
 * earlier image chose in Settings.Secure screensaver_components (1.0 / 1.0.0: our clock, set once
 * by the v1 default; before that an Android TV default). Only those values, or none at all, are
 * replaced; anything else is the user's choice and stays. A pick of the clock before 1.0.1 looks
 * the same as the v1 default and is replaced once (later picks are never touched again).
 */
final class DreamDefaults {
    private DreamDefaults() {}

    static final String SKY = "org.lumen.home/org.lumen.home.sky.SkyDreamService";
    static final String CLOCK = "org.lumen.projector/org.lumen.projector.dream.ClockDream";
    static final String IDLE = "org.lumen.projector/org.lumen.projector.dream.StandbyIdleDream";
    /** Lumen Home's Gallery screensaver (1.1): only ever the user's choice, never a default. */
    static final String GALLERY = "org.lumen.home/org.lumen.home.photos.GalleryDreamService";
    /** Lumen Home's Photos screensaver (1.1): only ever the user's choice, never a default. */
    static final String PHOTOS = "org.lumen.home/org.lumen.home.photos.PhotoDreamService";

    /** Defaults of earlier images: the v1 clock, and the dreams Android / Android TV images name. */
    private static final Set<String> PREVIOUS = new HashSet<>(Arrays.asList(
            CLOCK,
            "com.android.dreams.basic/com.android.dreams.basic.Colors",          // TvFrameworkOverlay
            "com.google.android.backdrop/com.google.android.backdrop.Backdrop",  // Android TV (Ambient)
            "com.google.android.deskclock/com.android.deskclock.Screensaver",    // AOSP framework default
            "com.android.deskclock/com.android.deskclock.Screensaver"));

    static DreamActive active(String comps, boolean skyInstalled) {
        if (isUnset(comps)) return skyInstalled ? DreamActive.SKY : DreamActive.CLOCK;
        if (SKY.equals(first(comps))) return DreamActive.ALREADY;
        if (!onlyPrevious(comps)) return DreamActive.KEEP;
        return skyInstalled ? DreamActive.SKY : DreamActive.KEEP;
    }

    /**
     * Screensaver off (IdleOwner: the blank standby dream is active): the choice it returns to when it is
     * turned on again (IdleOwner's saved components) becomes the sky when it is unset, the standby dream
     * itself or a previous default. Screensaver_components is not written: IdleOwner would read that as a
     * screensaver chosen elsewhere and turn it on.
     */
    static boolean savedToSky(String saved, boolean skyInstalled) {
        if (!skyInstalled) return false;
        return isUnset(saved) || IDLE.equals(first(saved)) || (!SKY.equals(first(saved)) && onlyPrevious(saved));
    }

    static DreamShown shown(String comps) {
        String f = first(comps);
        if (SKY.equals(f)) return DreamShown.SKY;
        if (CLOCK.equals(f)) return DreamShown.CLOCK;
        if (GALLERY.equals(f)) return DreamShown.GALLERY;
        if (PHOTOS.equals(f)) return DreamShown.PHOTOS;
        return DreamShown.OTHER;
    }

    /** The Show row's choices in order: the living sky, Gallery, Photos (each while installed), our clock. */
    static DreamShown[] showChoices(boolean skyInstalled, boolean galleryInstalled, boolean photosInstalled) {
        DreamShown[] all = new DreamShown[(skyInstalled ? 1 : 0) + (galleryInstalled ? 1 : 0) + (photosInstalled ? 1 : 0) + 1];
        int n = 0;
        if (skyInstalled) all[n++] = DreamShown.SKY;
        if (galleryInstalled) all[n++] = DreamShown.GALLERY;
        if (photosInstalled) all[n++] = DreamShown.PHOTOS;
        all[n] = DreamShown.CLOCK;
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

    /** "pkg/cls" as ComponentName.unflattenFromString reads it ("pkg/.Cls" = "pkg/pkg.Cls"); null if none. */
    static String normalize(String flat) {
        if (flat == null) return null;
        String s = flat.trim();
        int i = s.indexOf('/');
        if (i <= 0 || i == s.length() - 1) return null;
        String pkg = s.substring(0, i), cls = s.substring(i + 1);
        if (cls.startsWith(".")) cls = pkg + cls;
        return pkg + "/" + cls;
    }
}
