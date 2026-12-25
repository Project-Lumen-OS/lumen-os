// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.Test;
import org.lumen.home.img.HeroArt;
import org.lumen.home.ui.UiScale;

/**
 * Hero art layout by real pixels (1.0.1 follow-up, a small Kinopoisk thumbnail stretched
 * full-bleed and centre-cropped). Screen 1920x1080; card boxes as Stage: 16:9 640 wide, square 420,
 * poster 510 high. Then the same rules in real pixels of the 2K (the default) and 4K UI modes: boxes
 * 853 / 560 / 680 and 1280 / 840 / 1020, art masters at most 2560x1440, cards enlarged at most 1.25x.
 */
public final class HeroArtTest {
    private static final int SW = 1920, SH = 1080, WIDE = 640, SQ = 420, POSTER = 510;

    /** Home geometry hero card at 1080p: art box 968 x 512, frames 640 x 360, poster 240 wide, square 360. */
    private static void hero() {
        HeroArt.Plan p = HeroArt.hero(1280, 720, 968, 512, 640, 360, 240, 360, 1f);
        assertWithMessage("TMDB w1280 fills the hero art box (0.76x)").that(p.mode).isEqualTo(HeroArt.FILL);
        p = HeroArt.hero(640, 360, 968, 512, 640, 360, 240, 360, 1f);
        assertWithMessage("Lumen Play's 640x360 frame grab is never stretched").that(p.mode).isEqualTo(HeroArt.CARD);
        assertWithMessage("it is the frame at its own size").that(p.w + "x" + p.h).isEqualTo("640x360");
        p = HeroArt.hero(480, 270, 968, 512, 640, 360, 240, 360, 1f);
        assertWithMessage("a smaller still stays at its own pixels").that(p.w + "x" + p.h).isEqualTo("480x270");
        p = HeroArt.hero(300, 450, 968, 512, 640, 360, 240, 360, 1f);
        assertWithMessage("a poster becomes a poster frame").that(p.shape).isEqualTo(HeroArt.POSTER);
        assertWithMessage("poster frame size").that(p.w + "x" + p.h).isEqualTo("240x360");
        assertWithMessage("800 px is 1.21x: a frame").that(HeroArt.hero(800, 450, 968, 512, 640, 360, 240, 360, 1f).mode).isEqualTo(HeroArt.CARD);
        assertWithMessage("1.0x fills").that(HeroArt.hero(1100, 620, 968, 512, 640, 360, 240, 360, 1f).mode).isEqualTo(HeroArt.FILL);
        assertWithMessage("no art: the card colour only").that(HeroArt.hero(0, 0, 968, 512, 640, 360, 240, 360, 1f).mode).isEqualTo(HeroArt.NONE);
        // 2K: box 1291 x 683; w1280 is 1.008x and still fills; 4K: box 1936 x 1024 asks for the original
        assertWithMessage("2K: w1280 fills").that(HeroArt.hero(1280, 720, 1291, 683, 853, 480, 320, 480, 1.25f).mode).isEqualTo(HeroArt.FILL);
        assertWithMessage("4K: w1280 would be 1.5x")
                .that(HeroArt.hero(1280, 720, 1936, 1024, 1280, 720, 480, 720, 1.25f).mode).isEqualTo(HeroArt.CARD);
        assertWithMessage("4K: the original fills")
                .that(HeroArt.hero(3840, 2160, 1936, 1024, 1280, 720, 480, 720, 1.25f).mode).isEqualTo(HeroArt.FILL);
        p = HeroArt.hero(640, 360, 1291, 683, 853, 480, 320, 480, 1.25f);
        assertWithMessage("2K: a frame grab at most 1.25x").that(p.w + "x" + p.h).isEqualTo("800x450");
    }

    private static HeroArt.Plan plan(int... sizes) {
        return HeroArt.choose(sizes, SW, SH, WIDE, SQ, POSTER);
    }

    @Test
    public void theShapeOfAPicture() {
        hero();
        // full-size 16:9 art fills the backdrop
        HeroArt.Plan p = plan(1920, 1080);
        assertWithMessage("1920x1080 fills").that(p.mode).isEqualTo(HeroArt.FILL);
        assertWithMessage("fill decodes at the screen").that(p.w + "x" + p.h).isEqualTo("1920x1080");
        assertWithMessage("1600x900 fills (1.2x)").that(plan(1600, 900).mode).isEqualTo(HeroArt.FILL);
        assertWithMessage("16:10 at 1920 fills (cropped from the top)").that(plan(1920, 1200).mode).isEqualTo(HeroArt.FILL);
        assertWithMessage("1.25x is the most").that(plan(1536, 864).mode).isEqualTo(HeroArt.FILL);
        // smaller than ~1600 px: never stretched full-bleed
        p = plan(1280, 720);
        assertWithMessage("1280x720 is a card").that(p.mode).isEqualTo(HeroArt.CARD);
        assertWithMessage("landscape: a 16:9 card").that(p.shape).isEqualTo(HeroArt.WIDE);
        assertWithMessage("card box, downscaled").that(p.w + "x" + p.h).isEqualTo("640x360");
        p = plan(480, 270);
        assertWithMessage("a small thumbnail is a card at its own size, never enlarged").that(p.w + "x" + p.h).isEqualTo("480x270");
        assertWithMessage("1.28x enlargement is too much").that(plan(1500, 844).mode).isEqualTo(HeroArt.CARD);
        // other shapes never fill, even when large
        p = plan(2000, 1500);
        assertWithMessage("4:3 does not fill").that(p.mode).isEqualTo(HeroArt.CARD);
        assertWithMessage("4:3 is landscape: 16:9 card (top crop)").that(p.shape).isEqualTo(HeroArt.WIDE);
        assertWithMessage("16:9 card within the art").that(p.w <= 2000 && p.h <= 1500 && p.w * 9 == p.h * 16).isTrue();
        assertWithMessage("scope 2.39:1 does not fill").that(plan(1920, 803).mode).isEqualTo(HeroArt.CARD);
        p = plan(640, 960);
        assertWithMessage("portrait: card").that(p.mode).isEqualTo(HeroArt.CARD);
        assertWithMessage("portrait: poster card").that(p.shape).isEqualTo(HeroArt.POSTER);
        assertWithMessage("poster box").that(p.w + "x" + p.h).isEqualTo("340x510");
        p = plan(200, 300);
        assertWithMessage("small poster at its own size").that(p.w + "x" + p.h).isEqualTo("200x300");
        p = plan(600, 600);
        assertWithMessage("square art: square card").that(p.shape).isEqualTo(HeroArt.SQUARE);
        assertWithMessage("square box").that(p.w + "x" + p.h).isEqualTo("420x420");
        // the larger of poster art and thumbnail
        p = plan(640, 960, 1920, 1080);
        assertWithMessage("a fill-size thumbnail beats the poster").that(p.mode).isEqualTo(HeroArt.FILL);
        assertWithMessage("the thumbnail").that(p.index).isEqualTo(1);
        p = plan(600, 900, 480, 270);
        assertWithMessage("a poster card beats a smaller 16:9 card").that(p.index).isEqualTo(0);
        p = plan(300, 450, 960, 540);
        assertWithMessage("a bigger 16:9 card beats a small poster").that(p.index).isEqualTo(1);
        assertWithMessage("16:9 card").that(p.w + "x" + p.h).isEqualTo("640x360");
        p = plan(1920, 1080, 2560, 1440);
        assertWithMessage("two that fill: the larger source").that(p.index).isEqualTo(1);
        p = plan(1280, 720, 1280, 720);
        assertWithMessage("a tie keeps the row's own art").that(p.index).isEqualTo(0);
        // failures
        assertWithMessage("nothing fetched: no art (the sky)").that(plan(0, 0).mode).isEqualTo(HeroArt.NONE);
        p = plan(0, 0, 1280, 720);
        assertWithMessage("a failed candidate is skipped").that(p.index).isEqualTo(1);
        // never more than the art's own pixels for a card
        for (int w = 100; w <= 2000; w += 37) {
            for (int h = 100; h <= 2000; h += 41) {
                HeroArt.Plan q = plan(w, h);
                if (q.mode != HeroArt.CARD) continue;
                if (q.w > w || q.h > h) {
                    throw new AssertionError("card " + q + " larger than its art " + w + "x" + h);
                }
            }
        }
        assertWithMessage("cards never enlarge their art").that(true).isTrue();
        modes();
    }

    /** Stage's boxes for a mode, real px (no row pushing the band up). */
    private static HeroArt.Plan planAt(int sw, int sh, int... sizes) {
        float s = UiScale.scale(sw, sh);
        return HeroArt.choose(sizes, sw, sh, UiScale.px(640, s), UiScale.px(420, s), UiScale.px(510, s), UiScale.cardEnlarge(s));
    }

    private static void modes() {
        // 2K: the default
        assertWithMessage("1080p cards never enlarge (as 1.0.1)").that(UiScale.cardEnlarge(1f)).isEqualTo(1f);
        assertWithMessage("2K cards: at most 1.25x").that(UiScale.cardEnlarge(UiScale.scale(2560, 1440))).isEqualTo(1.25f);
        HeroArt.Plan p = planAt(2560, 1440, 1920, 1080);
        assertWithMessage("2K: 1920x1080 art would be enlarged 1.33x full-bleed: a card").that(p.mode).isEqualTo(HeroArt.CARD);
        assertWithMessage("2K: 16:9 card box in real px (640x360 design)").that(p.w + "x" + p.h).isEqualTo("853x480");
        p = planAt(2560, 1440, 2560, 1440);
        assertWithMessage("2K: 2560x1440 art fills").that(p.mode).isEqualTo(HeroArt.FILL);
        assertWithMessage("2K: fill at the real screen").that(p.w + "x" + p.h).isEqualTo("2560x1440");
        assertWithMessage("2K: 2048 px fills (1.25x)").that(planAt(2560, 1440, 2048, 1152).mode).isEqualTo(HeroArt.FILL);
        assertWithMessage("2K: 2000 px is a card (1.28x)").that(planAt(2560, 1440, 2000, 1125).mode).isEqualTo(HeroArt.CARD);
        p = planAt(2560, 1440, 640, 360);
        assertWithMessage("2K: a 640x360 thumbnail at 1.25x (94 % of its 1080p size)").that(p.w + "x" + p.h).isEqualTo("800x450");
        p = planAt(2560, 1440, 640, 960);
        assertWithMessage("2K: portrait master: poster").that(p.shape).isEqualTo(HeroArt.POSTER);
        assertWithMessage("2K: poster box (340x510 design)").that(p.w + "x" + p.h).isEqualTo("453x680");
        // 4K: masters stop at 2560x1440, so nothing fills; cards up to 1280x720
        int mw = UiScale.masterW(3840, 2160), mh = UiScale.masterH(3840, 2160);
        assertWithMessage("4K: masters at most 2560x1440").that(mw + "x" + mh).isEqualTo("2560x1440");
        p = planAt(3840, 2160, mw, mh);
        assertWithMessage("4K: a 2560x1440 master would be 1.5x full-bleed: a card").that(p.mode).isEqualTo(HeroArt.CARD);
        assertWithMessage("4K: 16:9 card 1280x720 real px, decoded 1:1").that(p.w + "x" + p.h).isEqualTo("1280x720");
        assertWithMessage("4K: the rule itself: 3072 px would fill (1.25x)").that(planAt(3840, 2160, 3072, 1728).mode).isEqualTo(HeroArt.FILL);
        p = planAt(3840, 2160, 640, 360);
        assertWithMessage("4K: a 640x360 thumbnail at 1.25x, no more").that(p.w + "x" + p.h).isEqualTo("800x450");
        p = planAt(3840, 2160, 600, 600);
        assertWithMessage("4K: square art at 1.25x (box 840)").that(p.w + "x" + p.h).isEqualTo("750x750");
        p = planAt(3840, 2160, 640, 960);
        assertWithMessage("4K: poster box (1.06x of a 640x960 master)").that(p.w + "x" + p.h).isEqualTo("680x1020");
        // 1080p: the masters and boxes of 1.0.1
        assertWithMessage("1080p masters as 1.0.1").that(UiScale.masterW(1920, 1080) + "x" + UiScale.masterH(1920, 1080)).isEqualTo("1920x1080");
        assertWithMessage("1080p: own pixels, as 1.0.1")
                .that(planAt(1920, 1080, 640, 360).w + "x" + planAt(1920, 1080, 640, 360).h).isEqualTo("640x360");
        // every mode: a card at most 1.25x its art and within its box; fill only within 1.25x of the screen
        for (int[] m : UiScale.MODES) {
            float s = UiScale.scale(m[0], m[1]);
            float e = UiScale.cardEnlarge(s);
            int wide = UiScale.px(640, s), sq = UiScale.px(420, s), poster = UiScale.px(510, s);
            for (int w = 100; w <= 2560; w += 53) {
                for (int h = 100; h <= 2560; h += 47) {
                    HeroArt.Plan q = planAt(m[0], m[1], w, h);
                    boolean bad = q.mode == HeroArt.CARD && (q.w > w * e + 0.5f || q.h > h * e + 0.5f
                            || q.w > Math.max(wide, sq) || q.h > Math.max(poster, Math.max(sq, wide * 9 / 16)));
                    bad |= q.mode == HeroArt.FILL && Math.max(m[0] / (float) w, m[1] / (float) h) > HeroArt.MAX_UPSCALE + 1e-4f;
                    bad |= q.mode == HeroArt.CARD && e == 1f && (q.w > w || q.h > h);
                    if (bad) {
                        throw new AssertionError(m[0] + "x" + m[1] + ": " + q + " for art " + w + "x" + h);
                    }
                }
            }
            assertWithMessage(m[0] + "x" + m[1] + ": nothing on the stage enlarged over 1.25x (real px), cards within their boxes")
                    .that(true).isTrue();
        }
    }
}
