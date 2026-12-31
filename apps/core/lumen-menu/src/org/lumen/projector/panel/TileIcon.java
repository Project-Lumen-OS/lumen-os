// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.Log;

import java.util.function.Supplier;

/**
 * The picture of an item of the quick menu: the drawable {@code res} of this app (0: none), or one from {@code source}, which gives a fresh
 * copy each time. A {@code coloured} one (the icon of an app) keeps its colours, any other takes that of the menu.
 */
record TileIcon(int res, Supplier<Drawable> source, boolean coloured) {
    /** An app's icon fills its box, a glyph leaves air in it: so much larger it looks as big. */
    private static final float COLOURED = 1.45f;

    static final TileIcon NONE = of(0);

    static TileIcon of(int res) { return new TileIcon(res, null, false); }

    static TileIcon of(Supplier<Drawable> source) { return new TileIcon(0, source, false); }

    static TileIcon coloured(Supplier<Drawable> source) { return new TileIcon(0, source, true); }

    /** A copy that nobody else draws, null: none, also when it cannot be had. */
    Drawable load(Context c) {
        try {
            Drawable d = source != null ? source.get() : res == 0 ? null : c.getDrawable(res);
            return d == null ? null : d.mutate();
        } catch (RuntimeException e) {
            Log.w(MenuController.TAG, "icon: " + e);
            return null;
        }
    }

    /** How wide it is drawn where a glyph is {@code size} wide. */
    float size(float size) { return coloured ? size * COLOURED : size; }

    /** Gives {@code d}, a copy of it, the colour of the menu. */
    void tint(Drawable d, int colour) { if (!coloured) d.setTint(colour); }
}
