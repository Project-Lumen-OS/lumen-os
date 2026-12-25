// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The hints of the brightness slider name the key with an arrow: towards the start of the slider for the light off and for leaving Boost, towards
 * its end for Boost. In a right to left language the slider begins at the right, and the arrows turn with it.
 */
final class HintArrowsTest {
    private static final Map<String, Boolean> TO_THE_START = Map.of("lumen_m_lamp_off_press_again", true, "lumen_m_panel_boost_leave_press_again", true,
            "lumen_m_panel_boost_press_again", false, "lumen_m_panel_lamp_hint", false);

    @Test void theArrowIsTheKeyThatTheSliderWaitsFor() {
        Strings.all().forEach((language, texts) -> TO_THE_START.forEach((hint, start) -> {
            boolean left = start != language.equals("values-ar");
            assertWithMessage(language + " " + hint).that(texts.get(hint)).contains(left ? "\u2190" : "\u2192");
            assertWithMessage(language + " " + hint).that(texts.get(hint)).doesNotContain(left ? "\u2192" : "\u2190");
        }));
    }
}
