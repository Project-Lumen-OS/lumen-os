// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * The light off from the brightness slider (SliderOff, PressAgain): LEFT at the lowest level only shows the hint, LEFT again while the hint is
 * there turns the light off. Any other key, the end of the hint, a closed menu and a held key never do.
 */
final class SliderOffTest {
    private static final long HINT_MS = 6_000;

    /**
     * The quick menu as MenuController wires it over SliderRow: every key down goes to {@link SliderOff#key} first,
     * then the slider steps one level per press and calls its edge only on a fresh press at the minimum or maximum
     * (nothing while the level is not read yet). Counts the hints shown and the light-off requests sent.
     */
    private static final class Menu {
        final SliderOff off = new SliderOff(HINT_MS);
        final boolean offered;
        final int min, max;
        Integer value;
        long now = 1_000;
        int hints, offs;

        Menu(boolean offered, int min, int max, Integer value) {
            this.offered = offered;
            this.min = min;
            this.max = max;
            this.value = value;
        }

        Menu left(int repeat) { return slide(-1, repeat); }

        Menu right(int repeat) { return slide(1, repeat); }

        /** Any other key of the menu (UP, DOWN, OK, BACK on a row that stays open). */
        Menu other() {
            off.key(false);
            return this;
        }

        Menu waitMs(long ms) {
            now += ms;
            return this;
        }

        Menu close() {
            off.cancel();
            return this;
        }

        private Menu slide(int dir, int repeat) {
            off.key(dir < 0);
            now += 300;
            if (value == null) return this;
            int nv = value + dir;
            if (nv >= min && nv <= max) {
                value = nv;
                return this;
            }
            if (repeat != 0) return this;
            SliderOffStep s = off.edge(offered, value, min, dir, 0, now);
            if (s == SliderOffStep.HINT) hints++;
            if (s == SliderOffStep.OFF) offs++;
            return this;
        }
    }

    private static Menu atMin() { return new Menu(true, 1, 10, 1); }

    @Test void leftAtTheLowestLevelAsksAndLeftAgainTurnsTheLightOff() {
        Menu m = atMin().left(0);
        assertWithMessage("one LEFT at the minimum only shows the hint").that(m.hints == 1 && m.offs == 0 && m.value == 1).isTrue();
        m.left(0);
        assertWithMessage("LEFT again while the hint is up turns the light off").that(m.hints == 1 && m.offs == 1).isTrue();
        m.left(0);
        assertWithMessage("after the light-off the next LEFT asks again").that(m.hints == 2 && m.offs == 1).isTrue();
    }

    @Test void anythingElseDropsTheQuestion() {
        Menu m = atMin().left(0).other().left(0);
        assertWithMessage("another key between the two presses: no light-off, the hint again").that(m.offs == 0 && m.hints == 2).isTrue();
        m = atMin().left(0).right(0).left(0).left(0);
        assertWithMessage("RIGHT between the presses drops the question (one step up and back)").that(m.offs == 0 && m.value == 1).isTrue();
        m = atMin().left(0).close().left(0);
        assertWithMessage("a closed menu drops the question").that(m.offs == 0 && m.hints == 2).isTrue();

        m = atMin().left(0).waitMs(HINT_MS).left(0);
        assertWithMessage("the hint ran out: no light-off, the hint again").that(m.offs == 0 && m.hints == 2).isTrue();
        m = atMin().left(0).waitMs(HINT_MS - 400).left(0);
        assertWithMessage("LEFT again just before the hint goes still turns the light off").that(m.offs == 1).isTrue();
    }

    @Test void aHeldKeyNeverTurnsTheLightOff() {
        Menu m = atMin();
        for (int r = 0; r < 25; r++) m.left(r);
        assertWithMessage("holding LEFT at the minimum shows the hint once and never turns the light off").that(m.offs == 0 && m.hints == 1).isTrue();
        m = new Menu(true, 1, 10, 5);
        for (int r = 0; r < 25; r++) m.left(r);
        assertWithMessage("a held LEFT that reaches the minimum stops there, no hint").that(m.value == 1 && m.offs == 0 && m.hints == 0).isTrue();
        m.left(0);
        assertWithMessage("...the next LEFT asks").that(m.hints == 1 && m.offs == 0).isTrue();
    }

    @Test void nothingElseOfTheSliderAsks() {
        Menu m = new Menu(true, 1, 10, 3).left(0).left(0);
        assertWithMessage("LEFT above the minimum only steps down").that(m.value == 1 && m.hints == 0 && m.offs == 0).isTrue();
        m = atMin().right(0);
        assertWithMessage("RIGHT at the minimum steps up").that(m.value == 2 && m.hints == 0 && m.offs == 0).isTrue();
        m = new Menu(true, 1, 10, 10).right(0).right(0);
        assertWithMessage("RIGHT at the maximum never asks and never turns the light off").that(m.value == 10 && m.hints == 0 && m.offs == 0).isTrue();
        m = new Menu(false, 1, 10, 1).left(0).left(0);
        assertWithMessage("without lamp.off LEFT at the minimum does nothing").that(m.hints == 0 && m.offs == 0).isTrue();
        m = new Menu(true, 1, 10, null).left(0).left(0);
        assertWithMessage("an unread level never asks").that(m.hints == 0 && m.offs == 0).isTrue();
    }

    @Test void theRuleAlone() {
        SliderOff o = new SliderOff(HINT_MS);
        assertWithMessage("the rule: a fresh LEFT at the minimum asks").that(o.edge(true, 1, 1, -1, 0, 0)).isEqualTo(SliderOffStep.HINT);
        assertWithMessage("the rule: a repeat of a held LEFT is never the answer").that(o.edge(true, 1, 1, -1, 3, 100)).isEqualTo(SliderOffStep.NONE);
        assertWithMessage("the rule: RIGHT is never the answer").that(o.edge(true, 1, 1, 1, 0, 200)).isEqualTo(SliderOffStep.NONE);
        assertWithMessage("the rule: the next fresh LEFT turns the light off").that(o.edge(true, 1, 1, -1, 0, 300)).isEqualTo(SliderOffStep.OFF);
        assertWithMessage("the rule: never above the minimum").that(o.edge(true, 2, 1, -1, 0, 400)).isEqualTo(SliderOffStep.NONE);
    }

    /** Boost and the slider ask the same way: the same step twice within the window, nothing else. */
    @Test void theSameStepTwiceWithinTheTimeIsTheAnswer() {
        PressAgain p = new PressAgain(3_000);
        assertWithMessage("first press arms").that(p.press(1, 0)).isFalse();
        assertWithMessage("the same press within the window answers").that(p.press(1, 2_999)).isTrue();
        assertWithMessage("after the answer the next press arms again").that(p.press(1, 3_000)).isFalse();
        assertWithMessage("another step arms that step instead").that(p.press(-1, 3_100)).isFalse();
        assertWithMessage("...and answers it").that(p.press(-1, 3_200)).isTrue();
        p.press(1, 10_000);
        assertWithMessage("the same press after the window only arms again").that(p.press(1, 13_000)).isFalse();
        p.press(1, 20_000);
        p.cancel();
        assertWithMessage("a cancelled question is not answered").that(p.press(1, 20_100)).isFalse();
        p.press(1, 30_000);
        p.key(1);
        assertWithMessage("the question's own key keeps it").that(p.press(1, 30_100)).isTrue();
        p.press(1, 40_000);
        p.key(0);
        assertWithMessage("any other key drops the question").that(p.press(1, 40_100)).isFalse();
        p.press(1, 50_000);
        p.key(-1);
        assertWithMessage("the other direction's key drops the question").that(p.press(1, 50_100)).isFalse();
        p.press(-1, 60_000);
        p.key(-1);
        assertWithMessage("leaving Boost: its own key keeps the question").that(p.press(-1, 60_100)).isTrue();
    }

    /** Every model with a light level asks, unless a layer of its menu switches the row "Turn off screen" off and says why. */
    @Test void everyModelWithALightLevelAsks() {
        for (Model x : Model.all()) {
            MenuProfile p = x.menu;
            if (!p.has(FeatureId.LAMP)) continue;
            boolean offered = p.has(FeatureId.LAMP_OFF), w = x.off().getOrDefault(FeatureId.LAMP_OFF.id, "").isEmpty();
            assertWithMessage(x + ": the row, or the reason why it is off").that(offered == w).isTrue();
            int min = p.number(FeatureId.LAMP, "min", 1), max = p.number(FeatureId.LAMP, "max", 10);
            Menu m = new Menu(offered, min, max, min).left(0);
            assertWithMessage(x + ": one LEFT at the minimum " + (w ? "shows the hint only" : "does nothing"))
                    .that(m.offs == 0 && m.hints == (w ? 1 : 0) && m.value == min).isTrue();
            m.left(0);
            assertWithMessage(x + ": LEFT again " + (w ? "turns the light off" : "does nothing")).that(m.offs == (w ? 1 : 0)).isTrue();
        }
    }
}
