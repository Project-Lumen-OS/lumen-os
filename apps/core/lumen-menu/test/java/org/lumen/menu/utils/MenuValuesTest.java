// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.utils;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;

/** MenuValues: words to values and back, and a read of the vendor that fails half way. */
final class MenuValuesTest {
    @Test void aSwitchKnowsTwoWords() {
        assertWithMessage("on is true").that(MenuValues.onOff("on")).isTrue();
        assertWithMessage("off is false").that(MenuValues.onOff("off")).isFalse();
        for (String other : new String[] {"On", "", null}) assertThrows(IllegalArgumentException.class, () -> MenuValues.onOff(other));
    }

    @Test void theIndexOfAWord() {
        String[] t = {"auto", "full", "limited"};
        assertWithMessage("index of a token").that(MenuValues.indexOf(t, "full") == 1 && MenuValues.indexOf(t, "auto") == 0).isTrue();
        assertWithMessage("unknown token is -1").that(MenuValues.indexOf(t, "x") == -1 && MenuValues.indexOf(t, null) == -1).isTrue();
    }

    @Test void aFailedReadLeavesWhatWasRead() {
        MenuState.Builder b = MenuState.builder();
        MenuValues.read(b, x -> x.put(FeatureId.EYE, "1"));
        MenuValues.read(b, x -> { throw new Exception("vendor"); });
        MenuValues.read(b, x -> { x.put(FeatureId.LAMP, "2"); throw new IllegalStateException("late"); });
        MenuState s = b.build();
        assertWithMessage("a read puts its value").that(s.get(FeatureId.EYE)).isEqualTo("1");
        assertWithMessage("a failed read stops there, earlier puts stay").that("2".equals(s.get(FeatureId.LAMP)) && s.asMap().size() == 2).isTrue();
        MenuState.Builder c = MenuState.builder().put(FeatureId.ZOOM, "9");
        MenuValues.copyValues(s, c);
        MenuState cs = c.build();
        assertWithMessage("copy keeps both sides").that(cs.asMap().size() == 3 && "9".equals(cs.get(FeatureId.ZOOM)) && "1".equals(cs.get(FeatureId.EYE))).isTrue();
    }
}
