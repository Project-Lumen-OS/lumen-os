// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

/**
 * GmpfFeatureList.boostStep per stock feature list: the Boost step of the light slider is there only where
 * support_brightness_boost is 1 or 2. Lists as the stock files carry them (xgimiconfig/&lt;model&gt;/feature/feature.xml).
 */
public final class BoostStepTest {
    static int n, bad;

    static void eq(String what, boolean got, boolean want) {
        n++;
        if (got != want) { bad++; System.out.println("FAIL " + what + ": got " + got + ", want " + want); }
    }

    static String key(String v) { return "<!-- level -->\n        <feature key=\"support_brightness_boost\" value=\"" + v + "\"/>"; }

    public static void main(String[] a) {
        eq("value 2 (Boost step without a dialog)", GmpfFeatureList.boostStep(key("2")), true);
        eq("value 1 (Boost step with a confirm dialog)", GmpfFeatureList.boostStep(key("1")), true);
        eq("value 0 (no step)", GmpfFeatureList.boostStep(key("0")), false);
        eq("no step, colour space allowed in Boost", GmpfFeatureList.boostStep(key("0")
                + "\n<feature key=\"support_colorspace_boost\" value=\"true\" />"), false);
        eq("spaced and padded", GmpfFeatureList.boostStep("<feature  key=\"support_brightness_boost\"  value=\" 0 \" />"), false);
        eq("list not readable keeps the step", GmpfFeatureList.boostStep(null), true);
        eq("list without the key keeps the step", GmpfFeatureList.boostStep("<feature key=\"support_3D\" value=\"0\"/>"), true);
        eq("other key with value 0 is no answer", GmpfFeatureList.boostStep("<feature key=\"support_brightness_boost_x\" value=\"0\"/>"), true);
        System.out.println("BoostStepTest: " + (n - bad) + "/" + n + " passed");
        if (bad > 0) System.exit(1);
    }
}
