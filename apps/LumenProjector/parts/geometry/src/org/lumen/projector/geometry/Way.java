// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.Locale;

/** The way an arrow key moves something: the picture, a corner, the lens. Its number for the vendor is the adapter's. */
public enum Way {
    UP, DOWN, LEFT, RIGHT;

    /** The way of a word of the network API (ProjectorFeatures.LensSteps: up, down, left, right); null for any other. */
    public static Way of(String word) {
        for (Way w : values()) if (w.name().toLowerCase(Locale.ROOT).equals(word)) return w;
        return null;
    }
}
