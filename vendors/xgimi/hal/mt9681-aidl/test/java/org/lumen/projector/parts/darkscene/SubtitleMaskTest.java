// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** The two masks that keep subtitles out of the dynamic black: how the arrows move and size them, and what each key does in their editor. */
public final class SubtitleMaskTest {
    private static final int TOP = SubtitleMask.TOP, BOTTOM = SubtitleMask.BOTTOM, UP = SubtitleMask.UP, DOWN = SubtitleMask.DOWN, LEFT = SubtitleMask.LEFT, RIGHT = SubtitleMask.RIGHT;

    private static int[] box(int left, int top, int right, int bottom) { return new int[] {left, top, right, bottom}; }

    /** Each mask grows on its own two edges, by ten, inside a border of 40, and never over the middle of the picture. */
    @Test
    void theArrowsSizeTheMask() {
        Object[][] steps = {
                {TOP, box(230, 86, 1690, 389), LEFT, box(220, 86, 1690, 389)}, {TOP, box(230, 86, 1690, 389), DOWN, box(230, 86, 1690, 399)},
                {TOP, box(230, 86, 1690, 535), DOWN, box(230, 86, 1690, 540)}, {TOP, box(45, 86, 1690, 389), LEFT, box(40, 86, 1690, 389)},
                {TOP, box(1605, 86, 1690, 389), RIGHT, box(1610, 86, 1690, 389)}, {TOP, box(230, 86, 1690, 170), UP, box(230, 86, 1690, 166)},
                {BOTTOM, box(230, 691, 1690, 994), UP, box(230, 681, 1690, 994)}, {BOTTOM, box(230, 691, 1690, 994), RIGHT, box(230, 691, 1700, 994)},
                {BOTTOM, box(230, 545, 1690, 994), UP, box(230, 540, 1690, 994)}, {BOTTOM, box(230, 691, 1875, 994), RIGHT, box(230, 691, 1880, 994)}};
        for (Object[] s : steps) {
            assertWithMessage(java.util.Arrays.toString((int[]) s[1]) + " " + s[2]).that(SubtitleMask.scale((int) s[0], (int[]) s[1], (int) s[2])).isEqualTo((int[]) s[3]);
        }
    }

    @Test
    void theArrowsMoveTheWholeMaskInItsHalf() {
        assertThat(SubtitleMask.defaults(TOP)).isEqualTo(box(230, 86, 1690, 389));
        assertThat(SubtitleMask.defaults(BOTTOM)).isEqualTo(box(230, 691, 1690, 994));
        assertThat(SubtitleMask.move(TOP, box(230, 86, 1690, 389), RIGHT)).isEqualTo(box(240, 86, 1700, 389));
        assertThat(SubtitleMask.move(TOP, box(230, 45, 1690, 389), UP)[1]).isEqualTo(40);
        assertThat(SubtitleMask.move(TOP, box(230, 86, 1690, 535), DOWN)[3]).isEqualTo(540);
        assertThat(SubtitleMask.move(BOTTOM, box(230, 545, 1690, 994), UP)[1]).isEqualTo(540);
        assertThat(SubtitleMask.move(BOTTOM, box(230, 691, 1690, 1035), DOWN)[3]).isEqualTo(1040);
        assertThat(SubtitleMask.constrained(TOP, box(0, 0, 100, 100))).isEqualTo(box(40, 40, 140, 140));
    }

    @Test
    void theVendorGetsTwoPointsOnTheScreen() {
        assertThat(SubtitleMask.setWords(BOTTOM, box(1690, 994, 230, 691))).isEqualTo(new int[] {1, 2, 1, 12, 230, 691, 1, 12, 1690, 994});
        int[] outside = SubtitleMask.setWords(TOP, box(-5, 0, 2000, 300));
        assertThat(outside[4]).isEqualTo(0);
        assertThat(outside[8]).isEqualTo(1920);
        assertThrows(IllegalArgumentException.class, () -> SubtitleMask.setWords(2, box(230, 86, 1690, 389)));
    }

    // ------------------------------------------------------------------ the keys
    @Test
    void backLeavesFromEverywhereAndOtherKeysAreNotTheEditors() {
        for (boolean card : new boolean[] {true, false}) {
            for (boolean read : new boolean[] {true, false}) {
                String where = "card " + card + " read " + read;
                assertWithMessage(where).that(SubtitleMask.route(SubtitleMask.BACK, false, 0, card, read)).isEqualTo(SubtitleMaskKey.EXIT);
                for (int repeat : new int[] {0, 3}) assertWithMessage(where).that(SubtitleMask.route(SubtitleMask.BACK, true, repeat, card, read)).isEqualTo(SubtitleMaskKey.NONE);
                for (int volume : new int[] {24, 25, 164, 85, 82}) {
                    for (boolean down : new boolean[] {true, false}) assertWithMessage(where).that(SubtitleMask.route(volume, down, 0, card, read)).isEqualTo(SubtitleMaskKey.PASS);
                }
            }
        }
    }

    @Test
    void okAndTheArrowsWorkOnceTheMaskIsRead() {
        for (int ok : new int[] {SubtitleMask.CENTER, SubtitleMask.ENTER}) {
            assertThat(SubtitleMask.route(ok, true, 0, true, true)).isEqualTo(SubtitleMaskKey.START);
            assertThat(SubtitleMask.route(ok, true, 0, false, true)).isEqualTo(SubtitleMaskKey.TOGGLE);
            assertWithMessage("held").that(SubtitleMask.route(ok, true, 1, false, true)).isEqualTo(SubtitleMaskKey.NONE);
            for (boolean card : new boolean[] {true, false}) assertThat(SubtitleMask.route(ok, true, 0, card, false)).isEqualTo(SubtitleMaskKey.NONE);
        }
        for (int arrow : new int[] {UP, DOWN, LEFT, RIGHT}) {
            for (int repeat : new int[] {0, 5}) assertThat(SubtitleMask.route(arrow, true, repeat, false, true)).isEqualTo(SubtitleMaskKey.STEP);
            assertWithMessage("on the card").that(SubtitleMask.route(arrow, true, 0, true, true)).isEqualTo(SubtitleMaskKey.NONE);
            assertThat(SubtitleMask.route(arrow, true, 0, false, false)).isEqualTo(SubtitleMaskKey.NONE);
            assertThat(SubtitleMask.route(arrow, false, 0, false, true)).isEqualTo(SubtitleMaskKey.NONE);
        }
    }
}
