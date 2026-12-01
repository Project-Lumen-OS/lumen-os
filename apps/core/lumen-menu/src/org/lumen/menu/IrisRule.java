// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import org.lumen.menu.ProjectorFeatures.Note;

/**
 * The light level and the lens iris (stock newsettings DisplayMutexManager.setDlpLumenLevel, the same code on every
 * model with an iris): while the iris reads Dynamic, f5.5, f7 or the single iris' f5.0 the vendor holds the light level
 * (pq database chain aperture_f_num to lumens_level) and stock refuses the slider with a note. The menu does the same
 * before the slider moves, for any model whose profile has both rows; an adapter refuses a light level write with
 * {@link #heldNote} too. The user's option {@link FeatureId#PICTURE_IRIS_LIGHT} (off = stock) frees the light level at
 * f5.5 and f7 for lowering only ({@link #narrowFree}), where the device names the highest level there ({@link #lampTop}),
 * the one whose lasers stay at or below the stock light of that stop; no top named (a picture mode without a known laser
 * table) keeps the stock hold; the dynamic iris keeps holding it.
 */
public final class IrisRule {
    private IrisRule() {}

    /** Iris options that hold the light level (stock: 0, 55, 70, 50 and 51, so the single iris' f/5.0 too). */
    static final String DYNAMIC = "dynamic", F5_5 = "f5_5", F7 = "f7", F5 = "f5";
    /** The notes (string resource names of lumen-menu): the dynamic iris, a small fixed iris. */
    static final String NOTE_DYNAMIC = "lumen_m_iris_lamp_dynamic", NOTE_HELD = "lumen_m_iris_lamp_held";

    /** The note of an iris option that holds the light level, or null when the light level is free. */
    public static String heldNote(String iris) {
        if (DYNAMIC.equals(iris)) return NOTE_DYNAMIC;
        if (F5_5.equals(iris) || F7.equals(iris) || F5.equals(iris)) return NOTE_HELD;
        return null;
    }

    /**
     * True: the user's option "Allow lowering brightness at F5.5 and F7" (a row of the profile, on in {@code now}) frees
     * the light level at {@code iris}, f5.5 or f7, up to the top the device names in {@code now} ({@link #lampTop}).
     * Never the dynamic iris, never the single iris' f5.0, never without a top.
     */
    public static boolean narrowFree(MenuProfile profile, MenuState now, String iris) {
        return (F5_5.equals(iris) || F7.equals(iris)) && profile != null && now != null
                && profile.has(FeatureId.PICTURE_IRIS_LIGHT) && "on".equals(now.get(FeatureId.PICTURE_IRIS_LIGHT))
                && now.top(FeatureId.LAMP) != null;
    }

    /** The refusal of a light level step in {@code now}, or null when the slider may move. */
    public static Note blocked(MenuProfile profile, FeatureId feature, MenuState now) {
        if (FeatureId.LAMP != feature || profile == null || now == null || !profile.has(FeatureId.PICTURE_IRIS)) return null;
        String iris = now.get(FeatureId.PICTURE_IRIS);
        if (narrowFree(profile, now, iris)) return null;
        String note = heldNote(iris);
        return note == null ? null : Note.of(note);
    }

    /**
     * The highest light level the light rows take in {@code now}: the device's {@link MenuState#top} of the light level
     * (at f5.5 and f7 under the user's option: never above the stock light there), else {@code max}; never below
     * {@code min}.
     */
    public static int lampTop(MenuState now, int min, int max) {
        Integer t = now == null ? null : now.top(FeatureId.LAMP);
        return t == null || t >= max ? max : Math.max(t, min);
    }

    /**
     * True: a step past the end of the light rows may ask for Boost in {@code now}, their end is the profile's own
     * {@code max}. False under a device top below it (f5.5 and f7 under the user's option): the end there is the stock
     * light, and Boost would drive the lasers above it.
     */
    public static boolean boostPastEnd(MenuState now, int min, int max) {
        return lampTop(now, min, max) >= max;
    }

    /** True: the iris holds the light level in {@code now}, so the light rows are closed ({@link LockedRow}). */
    public static boolean holdsLight(MenuProfile profile, MenuState now) {
        return blocked(profile, FeatureId.LAMP, now) != null;
    }

    /**
     * The light level a light row shows: none while the iris holds it (stock BrightFactory brightness_adjustment
     * clears the row's value while getIrisRingValue reads 0, 50, 51, 55 or 70: the level read is not what the light
     * does then), else the level read, null when not read.
     */
    public static Integer shownLevel(MenuProfile profile, MenuState now) {
        return now == null || holdsLight(profile, now) ? null : now.number(FeatureId.LAMP);
    }
}
