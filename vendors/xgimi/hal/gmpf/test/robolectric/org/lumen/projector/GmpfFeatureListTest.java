// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** What the feature list of the unit says: whether the light has a step for the Boost, and whether the stock asks before the ceiling. */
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

    @Test public void theListIsReadFromTheFolderOfTheModelAlone() {
        for (String m : new String[] {"G0082", "G0130", "G0147"}) assertThat(GmpfFeatureList.path(m)).isEqualTo("/mnt/vendor/xgimiconfig/" + m + "/feature/feature.xml");
        for (String bad : new String[] {"", null, "G0130/../G0148", "g0130", "G013", "G01300", "../x"}) assertWithMessage("" + bad).that(GmpfFeatureList.path(bad)).isNull();
    }

    private static boolean asks(String functions) { return GmpfFeatureList.asksForCeiling("<feature key=\"unsupported_inversion_functions\" value=\"" + functions + "\"/>"); }

    @Test public void theCeilingIsAskedForWhereAFunctionDoesNotWorkThere() {
        assertWithMessage("the Z9X and the G0130").that(asks("1_1_1_0_1_1")).isTrue();
        assertThat(asks("0")).isTrue();
        for (String all : new String[] {"1_1_1_1_1_1", "1", "10_1", ""}) assertWithMessage("'%s'", all).that(asks(all)).isFalse();
        assertWithMessage("a list without the key").that(GmpfFeatureList.asksForCeiling("<features/>")).isFalse();
        assertWithMessage("no list to be read").that(GmpfFeatureList.asksForCeiling(null)).isTrue();
    }
}
