// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * KeystoneStep: how far one press moves a corner of the keystone screens. The step of the stock comes from the feature.xml of the unit (6.0 and
 * 3.375 without one, 6.0 and 3.0 on the MIRA), and one pixel is there for two pictures that have to lie on each other.
 */
final class KeystoneStepTest {
    @Test void everyScreenOpensInTheStepOfTheStock() {
        KeystoneStep s = KeystoneStep.stock();
        assertWithMessage("stock defaults 6.0 / 3.375 (KeyStoneManager getFeatureValue defaults)")
                .that(KeystoneStep.STOCK_X == 6.0f && KeystoneStep.STOCK_Y == 3.375f && s.x() == 6.0f && s.y() == 3.375f).isTrue();
        assertWithMessage("a screen opens in standard steps").that(s.pixel()).isFalse();
        assertWithMessage("pixel step = 1 unit of the corner coordinates (the vendor call takes whole pixels)").that(KeystoneStep.PIXEL).isEqualTo(1.0f);
        assertWithMessage("stock feature keys")
                .that("user_manu_keystone_step_x".equals(KeystoneStep.KEY_X) && "user_manu_keystone_step_y".equals(KeystoneStep.KEY_Y)).isTrue();
    }

    @Test void theStepComesFromTheFeatureListOfTheUnit() {
        // the MIRA 4K feature.xml (stock firmware v131, the G0109 and G0110 config folders): x 6.0, y 3.0
        String y3 = "<features>\n        <feature key=\"user_manu_keystone_step_x\" value=\"6.0\" />\n"
                + "        <feature key=\"user_manu_keystone_step_y\" value=\"3.0\" />\n</features>\n";
        KeystoneStep m = KeystoneStep.of(y3);
        assertWithMessage("MIRA: standard y = 3.0 from its feature.xml").that(m.x() == 6.0f && m.y() == 3.0f).isTrue();
        assertWithMessage("no feature.xml: the stock defaults").that(KeystoneStep.of(null).x() == 6.0f && KeystoneStep.of(null).y() == 3.375f).isTrue();
        assertWithMessage("no keys (X50, TITAN, RS30): the stock defaults")
                .that(KeystoneStep.of("<features>\n<feature key=\"support_3D\" value=\"1\" />\n</features>\n").y() == 3.375f).isTrue();
        assertWithMessage("one key only: the other keeps its default")
                .that(KeystoneStep.of("<feature key=\"user_manu_keystone_step_y\" value=\"4.5\" />\n").x() == 6.0f
                        && KeystoneStep.of("<feature key=\"user_manu_keystone_step_y\" value=\"4.5\" />\n").y() == 4.5f).isTrue();
        assertWithMessage("a value that is no number: the default (stock simpleCatch)")
                .that(KeystoneStep.of("<feature key=\"user_manu_keystone_step_x\" value=\"six\" />\n").x() == 6.0f).isTrue();
        assertWithMessage("a commented line is not read")
                .that(KeystoneStep.of("<!-- <feature key=\"user_manu_keystone_step_x\" value=\"9.0\" /> -->\n").x() == 6.0f).isTrue();
        assertWithMessage("the first line naming the key wins")
                .that(KeystoneStep.of("<feature key=\"user_manu_keystone_step_x\" value=\"8.0\" />\n" + "<feature key=\"user_manu_keystone_step_x\" value=\"9.0\" />\n").x() == 8.0f).isTrue();
        assertWithMessage("a zero or negative step would freeze the corner: the default")
                .that(KeystoneStep.of("<feature key=\"user_manu_keystone_step_x\" value=\"0\" />\n").x() == 6.0f
                        && KeystoneStep.of("<feature key=\"user_manu_keystone_step_y\" value=\"-3\" />\n").y() == 3.375f).isTrue();
        assertWithMessage("a key that only starts like ours is not ours")
                .that(KeystoneStep.of("<feature key=\"user_manu_keystone_step_x_old\" value=\"9.0\" />\n").x() == 6.0f).isTrue();
    }

    /** StockFeature: one value of the unit's feature list, read as stock GmFeatureSupportUtils.getFeatureValue. */
    @Test void aValueOfTheFeatureListIsReadAsTheStockReadsIt() {
        // the RS 20 Plus feature.xml (G0063, stock v1.6.52): adaptive AK 5 and no AK4 image type
        String adaptive5 = "<features>\n    <feature key=\"support_Adaptived_AK\" value=\"5\"/>\n</features>\n";
        assertWithMessage("a key's value as written").that(StockFeature.value(adaptive5, "support_Adaptived_AK", "3")).isEqualTo("5");
        assertWithMessage("an absent key: the default").that(StockFeature.value(adaptive5, "obstacle_ak_image_type", "0")).isEqualTo("0");
        assertWithMessage("an absent key with a null default: null").that(StockFeature.value(adaptive5, "obstacle_ak_image_type", null)).isNull();
        assertWithMessage("no list: the default").that(StockFeature.value(null, "support_Adaptived_AK", "3")).isEqualTo("3");
        assertWithMessage("a line naming the key without a value does not end the search")
                .that(StockFeature.value("<feature key=\"obstacle_ak_image_type\"/>\n" + "<feature key=\"obstacle_ak_image_type\" value=\"2\"/>\n", "obstacle_ak_image_type", "0")).isEqualTo("2");
        assertWithMessage("a commented line is not read")
                .that(StockFeature.value("<!-- <feature key=\"obstacle_ak_image_type\" value=\"1\"/> -->\n", "obstacle_ak_image_type", "0")).isEqualTo("0");
        assertWithMessage("the value is not trimmed (the callers parse it)")
                .that(StockFeature.value("<feature key=\"support_Adaptived_AK\" value=\" 5 \"/>\n", "support_Adaptived_AK", "3")).isEqualTo(" 5 ");
        assertWithMessage("a key that only starts like ours is not ours")
                .that(StockFeature.value("<feature key=\"obstacle_ak_image_type_old\" value=\"1\"/>\n", "obstacle_ak_image_type", "0")).isEqualTo("0");
    }

    @Test void onePixelStepsAreSwitchedOnAndOff() {
        KeystoneStep s = KeystoneStep.of("<feature key=\"user_manu_keystone_step_y\" value=\"3.0\" />\n");
        assertWithMessage("toggle on: pixel steps on both axes").that(s.toggle() && s.pixel() && s.x() == 1.0f && s.y() == 1.0f).isTrue();
        assertWithMessage("the standard step is kept while pixel steps are on").that(s.stockX() == 6.0f && s.stockY() == 3.0f).isTrue();
        assertWithMessage("toggle off: the standard step again").that(!s.toggle() && !s.pixel() && s.x() == 6.0f && s.y() == 3.0f).isTrue();
    }

    /** The screens add the step to the corner and round (MT9681: Math.round, Kotlin roundToInt). */
    @Test void whatOnePressMovesACorner() {
        KeystoneStep s = KeystoneStep.stock();
        assertWithMessage("standard: x 6 px per press").that(Math.round(100 + s.x()) == 106 && Math.round(100 - s.x()) == 94).isTrue();
        assertWithMessage("standard: y 3 or 4 px per press (3.375 rounded)").that(Math.round(100 - s.y()) == 97 && Math.round(97 + s.y()) == 100).isTrue();
        s.toggle();
        assertWithMessage("pixel: exactly 1 px per press on both axes").that(Math.round(100 + s.x()) == 101 && Math.round(100 - s.y()) == 99).isTrue();
        float y = 3.375f;                                  // a float target (core panels keep them) after a standard press
        assertWithMessage("pixel on a float target still moves one whole pixel").that(Math.round(y + s.y()) - Math.round(y) == 1).isTrue();
    }
}
