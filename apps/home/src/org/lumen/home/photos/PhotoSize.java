// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

/**
 * How big a screensaver photo is kept: just big enough to cover the screen with the slow zoom ({@link KenBurns}), in
 * the photo's own shape, never bigger than the photo and at most {@link #MAX_SIDE} on its long side. A Gallery photo is
 * asked for this size (the baseUrl's =w..-h.. box) and a USB photo is decoded to it. Plain Java (host test PhotosTest).
 */
final class PhotoSize {
    private PhotoSize() {}

    /** The longest side kept (a panorama): 4K wide. */
    static final int MAX_SIDE = 4096;

    /** {w, h} to keep for a {@code imgW} x {@code imgH} photo; an unknown size asks a square box that covers either way. */
    static int[] cover(int imgW, int imgH, int scrW, int scrH, float zoom) {
        int needW = (int) Math.ceil(scrW * zoom), needH = (int) Math.ceil(scrH * zoom);
        if (imgW <= 0 || imgH <= 0) {
            int side = Math.max(needW, needH);
            return new int[] {side, side};
        }
        float a = imgW / (float) imgH, screen = scrW / (float) scrH;
        int w, h;
        if (a <= screen) {
            w = needW;
            h = (int) Math.ceil(w / a);
        } else {
            h = needH;
            w = (int) Math.ceil(h * a);
        }
        if (w > imgW || h > imgH) {
            w = imgW;
            h = imgH;
        }
        int longSide = Math.max(w, h);
        if (longSide > MAX_SIDE) {
            float k = MAX_SIDE / (float) longSide;
            w = Math.max(1, Math.round(w * k));
            h = Math.max(1, Math.round(h * k));
        }
        return new int[] {w, h};
    }
}
