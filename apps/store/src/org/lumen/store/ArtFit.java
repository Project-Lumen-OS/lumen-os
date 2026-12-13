// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

/**
 * How tall a module's art is drawn (ArtView, plain Java so the host tests pin it): the picture's aspect at the width it
 * gets, at most the art's largest height; in a panel with little room left (a long summary, a long language) it takes
 * what is left down to half its height, and below that none (the text above says what it shows, the menu row and its
 * pin places stay whole).
 */
final class ArtFit {
    private ArtFit() {}

    /**
     * The height at width {@code w} of a {@code picW} x {@code picH} picture, at most {@code max}; {@code room} is the
     * height the panel leaves for it (-1 when it does not limit it).
     */
    static int height(int w, int picW, int picH, int max, int room) {
        int h = Math.min(Math.round(w * (float) picH / picW), max);
        if (room < 0) return h;
        if (room * 2 < h) return 0;
        return Math.min(room, h);
    }
}
