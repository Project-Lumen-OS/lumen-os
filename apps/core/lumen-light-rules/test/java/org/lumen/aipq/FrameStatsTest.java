// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.aipq.Frames.grey;
import static org.lumen.aipq.Frames.paint;
import static org.lumen.aipq.Frames.rgb;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What Lumen Core reads of one captured frame: the light of the scene without bars and subtitles, and what the projector's own dynamic black goes by. */
final class FrameStatsTest {
    private static final int BAR = 24, SUBTITLES = 120;

    private static FrameStats of(ByteBuffer f, int w, int h, int subtitles) { return FrameStats.of(f, w, h, w * 4, BAR, subtitles); }

    /** A film with black bars of this height, a scene of one grey, and white subtitles in its last rows. */
    private static ByteBuffer film(int w, int h, int bar, int luma, int subtitleRows) {
        ByteBuffer f = paint(Frames.of(w, h, grey(0)), w, 0, bar, w, h - 2 * bar, grey(luma));
        return paint(f, w, 0, h - bar - subtitleRows, w, subtitleRows, grey(255));
    }

    // ------------------------------------------------------------------ the scene
    @Test
    void theBarsAreNoPartOfTheScene() {
        FrameStats s = of(film(64, 36, 0, 100, 0), 64, 36, 0);
        assertThat(new int[] {s.mean, s.high, s.top, s.bottom, s.pixels}).asList().containsExactly(100, 100, 0, 35, 64 * 36).inOrder();
        s = of(film(64, 36, 5, 60, 0), 64, 36, 0);
        assertThat(new int[] {s.mean, s.high, s.top, s.bottom, s.pixels}).asList().containsExactly(60, 60, 5, 30, 64 * 26).inOrder();
    }

    /** White subtitles in a dark scene must not raise the light. */
    @Test
    void theSubtitlesAreNoPartOfTheScene() {
        ByteBuffer f = film(64, 36, 4, 40, 3);
        FrameStats s = of(f, 64, 36, SUBTITLES);
        assertThat(s.mean).isEqualTo(40);
        assertThat(s.high).isEqualTo(40);
        FrameStats all = of(f, 64, 36, 0);
        assertThat(all.mean).isEqualTo((25 * 40 + 3 * 255) / 28);
        assertThat(all.high).isEqualTo(255);
    }

    /** A dark picture is no bar, however dark: a bar has at most 30 % of the height. */
    @Test
    void aDarkPictureIsAPicture() {
        FrameStats s = of(film(64, 40, 2, 12, 2), 64, 40, 0);
        assertThat(s.top).isEqualTo(12);
        assertThat(s.bottom).isEqualTo(37);
        ByteBuffer turned = paint(Frames.of(64, 40, grey(12)), 64, 0, 0, 64, 1, grey(255));
        assertThat(of(turned, 64, 40, 0).bottom).isEqualTo(27);
        for (int luma : new int[] {0, 12, BAR}) {
            FrameStats night = of(film(64, 36, 0, luma, 0), 64, 36, SUBTITLES);
            assertThat(new int[] {night.mean, night.high, night.peak, night.top, night.bottom, night.pixels, night.area, night.hist[0]}).asList()
                    .containsExactly(0, 0, 0, 0, 35, 64 * 36, 64 * 36, 64 * 36).inOrder();
        }
        assertThat(of(film(64, 36, 0, BAR + 1, 0), 64, 36, 0).mean).isEqualTo(BAR + 1);
    }

    @Test
    void aSmallLightInTheDarkIsItsBrightEnd() {
        ByteBuffer f = Frames.of(100, 10, grey(30));
        paint(f, 100, 0, 0, 10, 1, grey(255));
        assertThat(of(f, 100, 10, 0).high).isEqualTo(30);                          // one per cent is not more than one per cent
        paint(f, 100, 10, 0, 1, 1, grey(255));
        FrameStats s = of(f, 100, 10, 0);
        assertThat(s.high).isEqualTo(255);
        assertThat(s.mean).isEqualTo((989 * 30 + 11 * 255) / 1000);
        assertThat(s.hist[30 >> 3]).isEqualTo(989);
        assertThat(s.hist[31]).isEqualTo(11);
    }

    @Test
    void greenIsBrighterThanBlue() {
        assertThat(of(Frames.of(8, 8, rgb(255, 255, 255)), 8, 8, 0).mean).isEqualTo(255);
        assertThat(of(Frames.of(8, 8, rgb(0, 255, 0)), 8, 8, 0).mean).isEqualTo(182);
        assertThat(of(Frames.of(8, 8, rgb(255, 0, 0)), 8, 8, 0).mean).isEqualTo(53);
        assertThat(FrameStats.scan(Frames.of(8, 8, rgb(0, 0, 255)), 8, 8, 32, 0, 0, -1, 0, 0).mean).isEqualTo(18);
    }

    /** The rows of a capture may be longer than the picture, and its map may stand anywhere. */
    @Test
    void theBufferIsReadAsItLies() {
        int w = 10, h = 6;
        for (int pitch : new int[] {w * 4, w * 4 + 16}) {
            ByteBuffer f = ByteBuffer.allocate(pitch * h).order(ByteOrder.BIG_ENDIAN);
            for (int i = 0; i < f.capacity(); i++) f.put(i, (byte) 255);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) f.put(y * pitch + x * 4, (byte) 80).put(y * pitch + x * 4 + 1, (byte) 80).put(y * pitch + x * 4 + 2, (byte) 80);
            f.position(12).limit(40);
            FrameStats s = FrameStats.of(f, w, h, pitch, BAR, 0);
            assertThat(s.mean).isEqualTo(80);
            assertThat(s.high).isEqualTo(80);
            assertThat(f.position()).isEqualTo(12);
        }
    }

    // ------------------------------------------------------------------ what the dynamic black of the projector sees
    private static FrameStats spot(int pixels, int colour) {
        ByteBuffer f = paint(Frames.of(200, 100, grey(20)), 200, 0, 50, pixels, 1, colour);
        return FrameStats.scan(f, 200, 100, 800, 10, 0, -1, 0, 0);
    }

    /** It goes by the brightest 0.05 % of the picture, here 10 pixels, whatever their colour. */
    @Test
    void theBrightestPointIsThatOfAnyColour() {
        assertThat(spot(10, rgb(0, 0, 255)).peak).isEqualTo(255);
        assertThat(spot(10, rgb(201, 0, 0)).peak).isEqualTo(201);
        assertThat(spot(9, rgb(0, 0, 255)).peak).isEqualTo(20);
        assertThat(spot(10, rgb(0, 0, 255)).area).isEqualTo(200 * 100);
        assertThat(FrameStats.peakOf(new int[256], 0)).isEqualTo(0);
        assertThat(FrameStats.peakOf(new int[256], 100)).isEqualTo(0);
    }

    /** And by small white lights, but not by warm ones. */
    @ParameterizedTest
    @CsvSource({"255, 255, 255, 3", "250, 250, 250, 3", "200, 220, 255, 3", "255, 255, 230, 3", "0, 255, 0, 3", "249, 249, 249, 0", "255, 160, 0, 0", "255, 0, 0, 0", "255, 250, 225, 0",
        "250, 250, 225, 3", "250, 250, 224, 0"})
    void aSmallWhiteLightCounts(int r, int g, int b, int counted) { assertThat(spot(3, rgb(r, g, b)).white).isEqualTo(counted); }

    /** The projector sees the subtitles, so they count here. */
    @Test
    void aSubtitleIsALightToo() {
        ByteBuffer f = paint(Frames.of(100, 100, grey(0)), 100, 0, 12, 100, 76, grey(40));
        paint(f, 100, 40, 84, 20, 4, grey(255));
        FrameStats s = of(f, 100, 100, SUBTITLES);
        assertThat(new int[] {s.top, s.bottom, s.area, s.white, s.peak, s.high}).asList().containsExactly(12, 87, 7600, 80, 255, 40).inOrder();
    }

    /** What a module asks for: the level of the brightest part, in steps of eight. */
    @Test
    void theLevelOfTheBrightestPart() {
        int[] h = new int[FrameStats.BINS];
        h[2] = 99_960;
        h[31] = 40;
        assertThat(new FrameStats(20, 20, 0, 99, h, 100_000).bright(5)).isEqualTo(20);
        h[2] = 99_950;
        h[31] = 50;
        assertThat(new FrameStats(20, 20, 0, 99, h, 100_000).bright(5)).isEqualTo(252);
        assertThat(FrameStats.flat(130, 10).bright(5)).isEqualTo(132);
        assertThat(FrameStats.flat(0, 10).bright(-1)).isEqualTo(4);
        assertThat(new FrameStats(0, 0, 0, 0, new int[FrameStats.BINS], 0).bright(5)).isEqualTo(0);
    }

    /** The frame that the tests of the modules use. */
    @Test
    void aFlatFrame() {
        FrameStats white = FrameStats.flat(FrameStats.WHITE_MIN, 10), grey = FrameStats.flat(FrameStats.WHITE_MIN - 1, 10);
        assertThat(new int[] {white.mean, white.high, white.peak, white.top, white.bottom, white.white, white.area}).asList().containsExactly(250, 250, 250, 0, 9, 1000, 1000).inOrder();
        assertThat(grey.white).isEqualTo(0);
    }

    // ------------------------------------------------------------------ the count for black frames
    @Test
    void thePointsThatAreNotBlack() {
        ByteBuffer f = Frames.of(20, 10, grey(0));
        assertThat(FrameStats.of(f, 20, 10, 80, BAR, 0).lit).isEqualTo(FrameStats.NO_LIT);
        paint(f, 20, 0, 2, 4, 1, grey(30));
        assertThat(FrameStats.lit(f, 20, 10, 80, 5, 50, 4)).isEqualTo(4);
        assertThat(FrameStats.lit(f, 20, 10, 80, 5, 50, 3)).isEqualTo(4);
        assertThat(FrameStats.lit(f, 20, 10, 80, 5, 50, 2)).isEqualTo(3);
        assertThat(FrameStats.lit(f, 20, 10, 80, 30, 50, 0)).isEqualTo(0);
        assertThat(FrameStats.lit(f, 20, 10, 80, 5, 30, 9)).isEqualTo(4);          // 30 may still be noise
        assertThat(FrameStats.lit(f, 20, 10, 80, 5, 29, 9)).isEqualTo(BlackFrame.PICTURE);
        FrameStats only = FrameStats.scan(f, 20, 10, 80, -1, 0, 5, 50, 4);
        assertThat(new int[] {only.lit, only.top, only.bottom, only.pixels}).asList().containsExactly(4, 0, 9, 0).inOrder();
        paint(f, 20, 4, 2, 1, 1, grey(200));
        assertThat(FrameStats.lit(f, 20, 10, 80, 5, 50, 3)).isEqualTo(4);          // too many before the picture is seen
        assertThat(FrameStats.lit(f, 20, 10, 80, 5, 50, 4)).isEqualTo(BlackFrame.PICTURE);
        // in the bars too, where the scene has none
        FrameStats s = FrameStats.scan(paint(film(64, 36, 5, 60, 0), 64, 3, 1, 2, 1, grey(20)), 64, 36, 256, BAR, 0, 0, 59, 5000);
        assertThat(s.lit).isEqualTo(BlackFrame.PICTURE);
        assertThat(FrameStats.scan(paint(film(64, 36, 5, 0, 0), 64, 3, 1, 2, 1, grey(20)), 64, 36, 256, BAR, 0, 0, 59, 5000).lit).isEqualTo(2);
    }

    // ------------------------------------------------------------------ two frames
    @Test
    void aCutIsFarAndAFadeIsNear() {
        FrameStats grey = FrameStats.flat(100, 10), black = FrameStats.flat(0, 10);
        assertThat(grey.distance(FrameStats.flat(100, 20))).isEqualTo(0);
        assertThat(grey.distance(black)).isEqualTo(1000);
        assertThat(grey.distance(null)).isEqualTo(1000);
        FrameStats nothing = new FrameStats(0, 0, 0, 0, new int[FrameStats.BINS], 0);
        assertThat(grey.distance(nothing)).isEqualTo(1000);
        assertThat(nothing.distance(grey)).isEqualTo(1000);
        int[] h = new int[FrameStats.BINS];
        h[100 >> 3] = 30;
        h[0] = 10;
        assertThat(grey.distance(FrameStats.values(75, 100, 0, 9, h, 40))).isEqualTo(250);
    }

    /** A module gets the numbers from Lumen Core and builds the same scene out of them. */
    @Test
    void aSceneTravelsToAModule() {
        FrameStats s = of(film(64, 36, 5, 60, 0), 64, 36, 0), there = FrameStats.values(s.mean, s.high, s.top, s.bottom, s.hist, s.pixels);
        assertThat(new int[] {there.mean, there.high, there.top, there.bottom, there.pixels}).isEqualTo(new int[] {60, 60, 5, 30, 64 * 26});
        assertThat(there.distance(s)).isEqualTo(0);
        assertThat(FrameStats.values(1, 2, 3, 4, null, 5).hist).hasLength(FrameStats.BINS);
        assertThat(FrameStats.values(1, 2, 3, 4, new int[40], 5).hist).hasLength(FrameStats.BINS);
    }

    // ------------------------------------------------------------------ any frame
    /** The scene by its definition, row by row and pixel by pixel, against the one pass over random frames. */
    @Test
    void theOnePassIsTheDefinition() {
        Random r = new Random(1213);
        for (int i = 0; i < 200; i++) {
            int w = 8 + r.nextInt(60), h = 8 + r.nextInt(40), bar = r.nextInt(40), subtitles = r.nextInt(200), bars = r.nextInt(4) == 0 ? r.nextInt(h / 3) : 0, kind = r.nextInt(4);
            int[][] luma = new int[h][w];
            ByteBuffer f = ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int most = y < bars || y >= h - bars ? kind == 0 ? 3 : 1 : kind == 1 ? 6 : kind == 2 && r.nextInt(500) != 0 ? 1 : 256;
                    int red = r.nextInt(most), green = r.nextInt(most), blue = r.nextInt(most);
                    f.putInt((y * w + x) * 4, rgb(red, green, blue));
                    luma[y][x] = (54 * red + 183 * green + 19 * blue) / 256;
                }
            }
            FrameStats s = FrameStats.scan(f, w, h, w * 4, bar, subtitles, r.nextInt(30), 40, r.nextInt(50));
            assertWithMessage("frame " + i).that(new int[] {s.mean, s.high, s.top, s.bottom, s.pixels}).isEqualTo(scene(luma, bar, subtitles));
        }
    }

    private static boolean dark(int[] row, int bar) {
        for (int l : row) if (l > bar) return false;
        return true;
    }

    private static int[] scene(int[][] luma, int bar, int subtitles) {
        int h = luma.length, top = 0, bottom = h - 1, most = h * 3 / 10;
        while (top < h && dark(luma[top], bar)) top++;
        if (top == h) return new int[] {0, 0, 0, h - 1, h * luma[0].length};
        top = Math.min(top, most);
        while (h - 1 - bottom < most && dark(luma[bottom], bar)) bottom--;
        int last = bottom - (bottom - top + 1) * subtitles / 1000;
        int[] all = java.util.Arrays.stream(luma, top, last + 1).flatMapToInt(java.util.Arrays::stream).sorted().toArray();
        return new int[] {(int) (java.util.Arrays.stream(all).asLongStream().sum() / all.length), all[all.length - 1 - all.length / 100], top, bottom, all.length};
    }
}
