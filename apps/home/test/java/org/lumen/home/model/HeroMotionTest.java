// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.model;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.lumen.ui.theme.Theme;

/**
 * Host tests of the Витрина's page motion: when it turns by itself (8 s, paused on the buttons, after keys, without
 * animations, under a screen reader), which pages stay decoded, and the times of the one plain cross fade.
 */
public final class HeroMotionTest {
    @Test
    void tokens() {
        assertWithMessage("a page stays 8 s").that(Theme.Motion.HERO_PAGE).isEqualTo(8_000);
        assertWithMessage("the cross fade takes about 0.8 s").that(Theme.Motion.HERO_FADE >= 700 && Theme.Motion.HERO_FADE <= 900).isTrue();
        assertWithMessage("the text swap ends within the picture's fade")
                .that(Theme.Motion.HERO_TEXT_OUT + Theme.Motion.HERO_TEXT_IN <= Theme.Motion.HERO_FADE).isTrue();
    }

    static HeroRotation.State free(int pages) {
        HeroRotation.State s = new HeroRotation.State();
        s.started = true;
        s.home = true;
        s.pages = pages;
        return s;
    }

    @Test
    void rotation() {
        HeroRotation r = new HeroRotation(8000);
        HeroRotation.State s = free(3);
        r.shown(0);
        r.input(0);
        assertWithMessage("a fresh page waits the whole dwell").that(r.delay(0, s)).isEqualTo(8000L);
        assertWithMessage("one ms before").that(r.delay(7999, s)).isEqualTo(1L);
        assertWithMessage("due at 8 s").that(r.delay(8000, s)).isEqualTo(0L);
        assertWithMessage("turns when due and the art is ready").that(r.turn(8000, s, true)).isTrue();
        assertWithMessage("waits while the next picture is not decoded").that(r.turn(8000, s, false)).isFalse();
        assertWithMessage("never before the dwell").that(r.turn(7000, s, true)).isFalse();
        r.input(5000);
        assertWithMessage("a key at 5 s pushes the turn to 13 s").that(r.delay(8000, s)).isEqualTo(5000L);
        assertWithMessage("13 s after a key at 5 s").that(r.delay(13000, s)).isEqualTo(0L);
        r.shown(20000 + Theme.Motion.HERO_FADE);
        assertWithMessage("the dwell counts from the end of the change").that(r.delay(20000, s)).isEqualTo((long) (8000 + Theme.Motion.HERO_FADE));
        HeroRotation q = new HeroRotation(Theme.Motion.HERO_PAGE);
        long t = 0;
        int turns = 0;
        q.shown(0);
        for (long now = 0; now <= 60_000; now += 100) {
            if (q.turn(now, s, true)) {
                turns++;
                q.shown(now + Theme.Motion.HERO_FADE);
                t = now;
            }
        }
        assertWithMessage("one minute idle: a page every 8.8 s").that(turns).isEqualTo(60_000 / (Theme.Motion.HERO_PAGE + Theme.Motion.HERO_FADE));
        assertWithMessage("the idle hero did turn").that(t > 0).isTrue();
        // keys every 3 s for a minute: never a turn (the user is busy), then one 8 s after the last key
        HeroRotation k = new HeroRotation(8000);
        k.shown(0);
        int busy = 0;
        for (long now = 0; now <= 60_000; now += 100) {
            if (now % 3000 == 0) k.input(now);
            if (k.turn(now, s, true)) busy++;
        }
        assertWithMessage("keys every 3 s: no turn under the user's hands").that(busy).isEqualTo(0);
        assertWithMessage("after the last key the full dwell").that(k.delay(60_000, s)).isEqualTo(8000L);
    }

    @Test
    void pauses() {
        HeroRotation r = new HeroRotation(8000);
        r.shown(0);
        HeroRotation.State s = free(3);
        assertWithMessage("idle on the dock: turns").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.NONE);
        s.heroFocus = true;
        assertWithMessage("focus on the hero buttons: paused").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.HERO_FOCUS);
        assertWithMessage("paused on the buttons however long").that(r.delay(60_000, s)).isEqualTo(-1L);
        s.heroFocus = false;
        r.input(60_000);
        assertWithMessage("leaving the buttons starts the whole dwell again").that(r.delay(60_000, s)).isEqualTo(8000L);
        s = free(3);
        s.animations = false;
        assertWithMessage("Remove animations: never turns").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.NO_MOTION);
        s = free(3);
        s.touchExploration = true;
        assertWithMessage("screen reader: never turns").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.ACCESSIBILITY);
        s = free(1);
        assertWithMessage("one page: nothing to turn").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.ONE_PAGE);
        s = free(3);
        s.started = false;
        assertWithMessage("Home hidden (another app, standby)").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.HIDDEN);
        s = free(3);
        s.home = false;
        assertWithMessage("Apps page").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.NOT_HOME);
        s = free(3);
        s.panel = true;
        assertWithMessage("a panel is open").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.PANEL);
        s = free(3);
        s.followsRow = true;
        assertWithMessage("the hero follows the Continue row").that(HeroRotation.blocked(s)).isEqualTo(HeroRotation.FOLLOWS_ROW);
        for (int i = 0; i < 9; i++) {
            HeroRotation.State x = free(3);
            if (i == 1) x.started = false;
            if (i == 2) x.pages = 0;
            if (i == 3) x.home = false;
            if (i == 4) x.panel = true;
            if (i == 5) x.followsRow = true;
            if (i == 6) x.heroFocus = true;
            if (i == 7) x.animations = false;
            if (i == 8) x.touchExploration = true;
            assertWithMessage("only the free state turns, case " + i).that(new HeroRotation(8000).delay(100_000, x) < 0).isEqualTo(i != 0);
        }
    }

    @Test
    void window() {
        assertWithMessage("5 pages on 0: shown, next, previous").that(Arrays.toString(HeroWindow.decoded(0, 5, 3))).isEqualTo("[0, 1, 4]");
        assertWithMessage("wraps at the end").that(Arrays.toString(HeroWindow.decoded(4, 5, 3))).isEqualTo("[4, 0, 3]");
        assertWithMessage("3 pages: all decoded, rotation order").that(Arrays.toString(HeroWindow.decoded(1, 3, 3))).isEqualTo("[1, 2, 0]");
        assertWithMessage("2 pages: both").that(Arrays.toString(HeroWindow.decoded(1, 2, 3))).isEqualTo("[1, 0]");
        assertWithMessage("one page").that(Arrays.toString(HeroWindow.decoded(0, 1, 3))).isEqualTo("[0]");
        assertWithMessage("no page").that(Arrays.toString(HeroWindow.decoded(0, 0, 3))).isEqualTo("[]");
        assertWithMessage("an index past the end wraps").that(Arrays.toString(HeroWindow.decoded(7, 5, 3))).isEqualTo("[2, 3, 1]");
        assertWithMessage("fetch: next first, shown last").that(Arrays.toString(HeroWindow.fetchOrder(1, 5))).isEqualTo("[2, 3, 4, 0, 1]");
        assertWithMessage("fetch one page").that(Arrays.toString(HeroWindow.fetchOrder(0, 1))).isEqualTo("[0]");
        for (int pages = 1; pages <= 7; pages++) {
            for (int cur = 0; cur < pages; cur++) {
                int[] w = HeroWindow.decoded(cur, pages, HeroWindow.SLOTS);
                assertWithMessage("window size " + pages + "/" + cur).that(w.length == Math.min(pages, HeroWindow.SLOTS)).isTrue();
                assertWithMessage("the shown page is decoded first " + pages + "/" + cur).that(w[0] == cur).isTrue();
                if (pages > 1) assertWithMessage("the next page (the rotation's turn) is always decoded " + pages + "/" + cur)
                        .that(HeroWindow.keep((cur + 1) % pages, cur, pages, HeroWindow.SLOTS)).isTrue();
                if (pages > 2) assertWithMessage("the previous page (LEFT) is decoded " + pages + "/" + cur)
                        .that(HeroWindow.keep((cur + pages - 1) % pages, cur, pages, HeroWindow.SLOTS)).isTrue();
                assertWithMessage("no page twice " + pages + "/" + cur).that(Arrays.stream(w).distinct().count() == w.length).isTrue();
                int[] f = HeroWindow.fetchOrder(cur, pages);
                assertWithMessage("every page is fetched " + pages + "/" + cur).that(Arrays.stream(f).sorted().distinct().count() == pages).isTrue();
            }
        }
    }
}
