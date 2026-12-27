// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.graphics.drawable.Drawable;
import android.view.View;

import java.util.HashMap;
import java.util.Map;

/** The icons that the game menu has drawn so far, one per place even where two places have the same picture: each moves by itself when the focus comes. */
final class GmIcons {
    private final View owner;
    private final Map<GmSpot, MenuStyle.Icon> icons = new HashMap<>();

    GmIcons(View owner) { this.owner = owner; }

    /** The picture of {@code at} as it is now. */
    Drawable get(GmSpot at) { return icon(at).drawable(); }

    /** The focus came to {@code at}, null: to nothing. */
    void start(GmSpot at) { if (at != null) icon(at).start(); }

    void rest(GmSpot at) {
        MenuStyle.Icon i = icons.get(at);
        if (i != null) i.rest();
    }

    boolean has(Drawable who) {
        for (MenuStyle.Icon i : icons.values()) if (i.is(who)) return true;
        return false;
    }

    void release() {
        for (MenuStyle.Icon i : icons.values()) i.release();
        icons.clear();
    }

    private MenuStyle.Icon icon(GmSpot at) {
        MenuStyle.Icon i = icons.get(at);
        if (i == null) icons.put(at, i = new MenuStyle.Icon(owner, at.icon()));
        return i;
    }
}
