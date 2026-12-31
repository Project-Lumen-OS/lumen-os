// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** What the vendor's answer over the apps, the buffer of the decoder, says of the film in it. */
final class FilmSizeTest {
    /** Rows of {width, height of the answer, width, height of the film}. */
    private static void films(int[][] rows) {
        for (int[] r : rows) assertWithMessage("%sx%s", r[0], r[1]).that(FilmSize.of(r[0], r[1])).isEqualTo(new FilmSize(r[2], r[3]));
    }

    @Test
    void aBufferIsNamedAfterItsFilm() {
        films(new int[][] {
                {3840, 2176, 3840, 2160}, {1920, 1088, 1920, 1080}, {1920, 1152, 1920, 1080},          // the logs of an X50
                {3840, 2160, 3840, 2160}, {1920, 1080, 1920, 1080}, {1280, 720, 1280, 720},
                {7680, 4352, 7680, 4320}, {2560, 1472, 2560, 1440}, {2560, 1088, 2560, 1080}, {1440, 1088, 1440, 1080}, {1280, 768, 1280, 720}});
    }

    @Test
    void cinema() {
        films(new int[][] {
                {4096, 2160, 4096, 2160}, {4096, 2176, 4096, 2160}, {4096, 1728, 4096, 1716},
                {3840, 1600, 3840, 1600}, {3840, 1664, 3840, 1600}, {1920, 800, 1920, 800}, {1920, 832, 1920, 800}, {1920, 896, 1920, 800}});
    }

    /** What is cut to a shape of its own stays as it was read: blocks of 16 would have left 800 as 800. */
    @Test
    void aShapeOfItsOwn() {
        films(new int[][] {{1920, 816, 1920, 816}, {1920, 1040, 1920, 1040}, {1024, 768, 1024, 768}, {3840, 2304, 3840, 2304}, {1080, 1080, 1080, 1080}});
    }

    @Test
    void smallAndUpright() {
        films(new int[][] {
                {1024, 640, 1024, 576}, {960, 544, 960, 540}, {864, 480, 854, 480}, {896, 512, 854, 480}, {720, 576, 720, 576}, {768, 512, 720, 480},
                {640, 480, 640, 480}, {640, 368, 640, 360}, {432, 240, 426, 240}, {256, 144, 256, 144}, {160, 120, 160, 120},
                {1088, 1920, 1080, 1920}, {2176, 3840, 2160, 3840}, {368, 640, 360, 640}});
    }

    @Test
    void nonsenseIsNoFilm() {
        films(new int[][] {{8192, 4320, 8192, 4320}, {1280, 320, 1280, 320}});
        for (int[] r : new int[][] {{0, 0}, {-1, -1}, {1920, 0}, {0, 1080}, {-1920, 1080}, {1, 1}, {160, 118}, {8194, 4320}, {4320, 8194}, {1282, 320}, {60000, 24000},
                {Integer.MAX_VALUE, Integer.MAX_VALUE}}) {
            assertWithMessage("%sx%s", r[0], r[1]).that(FilmSize.of(r[0], r[1])).isNull();
        }
    }
}
