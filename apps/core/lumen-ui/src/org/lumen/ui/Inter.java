// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.util.SparseArray;

import org.lumen.ui.theme.Theme;

/**
 * The Inter face of the Lumen look at a weight and optical size: the variable font {@link #ASSET} (SIL OFL) every
 * projector app ships with lumen-menu, else the system sans (an app without the asset still draws, only plainer).
 */
public final class Inter {
    public static final String ASSET = Theme.Type.FAMILY;
    /** The optical sizes the face has (its text size in design px is the optical size, clamped to these). */
    public static final int OPSZ_MIN = Theme.Type.T14, OPSZ_MAX = Theme.Type.T32;
    private static final SparseArray<Typeface> FACES = new SparseArray<>();

    private Inter() {}

    /** {@code weight} 100..900, {@code designSize} the text size in design px (the optical size, 14..32). */
    public static synchronized Typeface of(Context c, int weight, float designSize) {
        int opsz = Math.max(OPSZ_MIN, Math.min(OPSZ_MAX, Math.round(designSize)));
        int key = weight * 100 + opsz;
        Typeface t = FACES.get(key);
        if (t != null) return t;
        try {
            t = new Typeface.Builder(c.getAssets(), ASSET)
                    .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + opsz).build();
        } catch (RuntimeException e) {
            t = null;
        }
        if (t == null) t = fallback(weight);
        FACES.put(key, t);
        return t;
    }

    /** The system sans at a weight's nearest style: what an app without the asset draws. */
    public static Typeface fallback(int weight) {
        return Typeface.create(Typeface.DEFAULT, // theme: the one fallback face
                weight >= Theme.Weight.SEMIBOLD ? Typeface.BOLD : Typeface.NORMAL);
    }
}
