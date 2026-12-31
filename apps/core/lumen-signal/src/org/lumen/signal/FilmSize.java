// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

/**
 * The size of a film as its file names it. What the vendor tells over the apps is the buffer of the decoder, which keeps
 * whole blocks of 16, 32, 64 or 128 pixels: logs of an X50 have 3840x2176 for 2160p, 1920x1088 and 1920x1152 for 1080p.
 * Pure, host tested.
 */
public record FilmSize(int width, int height) {
    /** The largest block of a decoder (AV1). */
    private static final int BLOCK = 128;
    /** The shorter side of the smallest video there is, the longer one of the largest, and the longest shape (32:9 is 3.6). */
    private static final int SHORT_MIN = 120, LONG_MAX = 8192, SHAPE_MAX = 4;
    /** The sizes that films have, the larger one first: of two that fit the same buffer it is the nearer one. */
    private static final int[][] KNOWN = {{7680, 4320}, {4096, 2160}, {4096, 1716}, {3840, 2160}, {3840, 1600}, {2560, 1440}, {2560, 1080},
            {1920, 1080}, {1920, 800}, {1440, 1080}, {1280, 720}, {1024, 576}, {960, 540}, {854, 480}, {720, 576}, {720, 480}, {640, 480},
            {640, 360}, {426, 240}};

    /**
     * The film in a buffer of {@code width} x {@code height}: the known size that fills it but for a part of a block, else
     * the buffer as it is (a film cut to a shape of its own, 1920x816). Null for what is no picture of a film.
     */
    public static FilmSize of(int width, int height) {
        if (height > width) {
            FilmSize lying = of(height, width);
            return lying == null ? null : new FilmSize(lying.height, lying.width);
        }
        if (height < SHORT_MIN || width > LONG_MAX || width > height * SHAPE_MAX) return null;
        for (int[] k : KNOWN) if (fills(k[0], width) && fills(k[1], height)) return new FilmSize(k[0], k[1]);
        return new FilmSize(width, height);
    }

    /**
     * {@code film} rounded up to whole blocks can be {@code buffer}. 816 is no multiple of 32, so its blocks have 16 at the
     * most, and with those 800 would have stayed 800.
     */
    private static boolean fills(int film, int buffer) {
        return film <= buffer && buffer - film < Math.min(BLOCK, Integer.lowestOneBit(buffer));
    }
}
