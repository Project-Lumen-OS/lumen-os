// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import org.lumen.ui.theme.Theme;

/**
 * Where a photo of the Photos screensaver sits while it is on screen: it covers the whole screen (cropped, never a
 * bar), drifts in or out by the theme's zoom over its time (even photos in, odd ones out) and pans slowly in one of
 * four directions, always inside the photo, so no edge ever shows. Plain Java (host test PhotosTest).
 */
final class KenBurns {
    private KenBurns() {}

    /** How far a photo drifts in or out over its time on screen (the theme's calm Ken Burns). */
    static final float ZOOM = Theme.Focus.PHOTO_ZOOM;
    /** How long one photo stays, and its cross fade into the next (the hero's plain fade). */
    static final long SLOT_MS = Theme.Motion.PHOTO_SLOT, FADE_MS = Theme.Motion.PHOTO_FADE;

    /** The four pan paths: x and y of the visible window's place in the photo's room, at the start and the end. */
    private static final float[][] PATHS = {
            {0.35f, 0.40f, 0.65f, 0.60f},
            {0.65f, 0.60f, 0.35f, 0.40f},
            {0.60f, 0.35f, 0.40f, 0.65f},
            {0.40f, 0.65f, 0.60f, 0.35f},
    };

    /**
     * The photo's scale and its top left corner on screen at time {@code t} (0..1) of photo number {@code slot}:
     * {scale, x, y}. A photo of unknown size is taken as the screen.
     */
    static float[] at(int imgW, int imgH, int scrW, int scrH, int slot, float t, float zoom) {
        if (imgW <= 0 || imgH <= 0) {
            imgW = scrW;
            imgH = scrH;
        }
        float tt = Math.max(0f, Math.min(1f, t));
        float cover = Math.max(scrW / (float) imgW, scrH / (float) imgH);
        boolean in = (slot & 1) == 0;
        float z = in ? 1f + (zoom - 1f) * tt : zoom - (zoom - 1f) * tt;
        float s = cover * z;
        float roomX = imgW * s - scrW, roomY = imgH * s - scrH;
        float[] p = PATHS[Math.floorMod(slot / 2 + slot, PATHS.length)];
        float fx = p[0] + (p[2] - p[0]) * tt, fy = p[1] + (p[3] - p[1]) * tt;
        return new float[] {s, -roomX * fx, -roomY * fy};
    }

    /** The cross fade of a new photo at {@code ms} into it: 0..1, slow at both ends (ease in and out). */
    static float fade(long ms, long fadeMs) {
        if (fadeMs <= 0 || ms >= fadeMs) return 1f;
        if (ms <= 0) return 0f;
        float t = ms / (float) fadeMs;
        return t * t * (3f - 2f * t);
    }
}
