// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Whether the light of a model has a step for the Boost, as the feature list of the unit says it. */
@RunWith(RobolectricTestRunner.class)
public final class GmpfFeatureListTest {
    private static String list(String value) { return "<!-- level -->\n        <feature key=\"support_brightness_boost\" value=\"" + value + "\"/>"; }

    /** 1 asks before it, 2 does not, 0 has none. */
    @Test public void theListNamesTheStep() {
        assertThat(GmpfFeatureList.boostStep(list("1"))).isTrue();
        assertThat(GmpfFeatureList.boostStep(list("2"))).isTrue();
        assertThat(GmpfFeatureList.boostStep(list("0"))).isFalse();
        assertThat(GmpfFeatureList.boostStep(list("0") + "\n<feature key=\"support_colorspace_boost\" value=\"true\" />")).isFalse();
        assertThat(GmpfFeatureList.boostStep("<feature  key=\"support_brightness_boost\"  value=\" 0 \" />")).isFalse();
    }

    /** With the step the stock refuses more: that is the safe side. */
    @Test public void withoutAnAnswerTheStepIsThere() {
        for (String no : new String[] {null, "<feature key=\"support_3D\" value=\"0\"/>", "<feature key=\"support_brightness_boost_x\" value=\"0\"/>"}) {
            assertWithMessage("" + no).that(GmpfFeatureList.boostStep(no)).isTrue();
        }
    }
}
