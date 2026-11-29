// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.util.SparseArray;

import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeWeight;

/**
 * The Inter face of the Lumen look at a weight and optical size: the variable font {@link #ASSET} (SIL OFL) every
 * projector app ships with lumen-menu, else the system sans (an app without the asset still draws, only plainer).
 */
public final class Inter {
    public static final String ASSET = Theme.Type.FAMILY;
    /** The optical sizes the face has (its text size in design px is the optical size, clamped to these). */
    public static final int OPSZ_MIN = 14, OPSZ_MAX = 32; // theme: the font file's optical size axis, data
    private static final SparseArray<Typeface> FACES = new SparseArray<>();

    private Inter() {}

    /**
     * {@code weight} 100..900, {@code designSize} the text size in design px (the optical size, 14..32). The face
     * also reports the weight ({@code setWeight}): Android picks the fallback font of a glyph Inter lacks (Arabic,
     * Chinese, Hebrew) by that weight, so a bold role stays bold in every script.
     */
    public static synchronized Typeface of(Context c, int weight, float designSize) {
        int opsz = Math.max(OPSZ_MIN, Math.min(OPSZ_MAX, Math.round(designSize)));
        int key = weight * 100 + opsz;
        Typeface t = FACES.get(key);
        if (t != null) return t;
        try {
            t = new Typeface.Builder(c.getAssets(), ASSET)
                    .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + opsz).setWeight(weight).build();
        } catch (RuntimeException e) {
            t = null;
        }
        if (t == null) t = fallback(weight);
        FACES.put(key, t);
        return t;
    }

    /** The system sans at a weight's nearest style (regular or bold): what an app without the asset draws. */
    public static Typeface fallback(int weight) {
        return face(Theme.Type.SYSTEM, weight >= Theme.Weight.SEMIBOLD ? Theme.Weight.BOLD : Theme.Weight.REGULAR); // theme: font machinery
    }

    /**
     * A system face of the theme ({@link Theme.Type#SYSTEM}, {@link Theme.Type#MONO}) at an exact weight: the screens
     * whose APK carries no Inter file (the 1.x installers, the updater, {@link TvFocus}) and logs. The system font
     * maps the weight to its nearest file, so {@code face(SYSTEM, MEDIUM)} is the system's sans-serif-medium.
     */
    public static Typeface face(String family, @ThemeWeight int weight) {
        return Typeface.create(Typeface.create(family, Typeface.NORMAL), weight, false); // theme: the one system face maker
    }
}
