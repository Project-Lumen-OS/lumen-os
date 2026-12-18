// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * KeystoneStep: the step of one arrow press on the four-corner keystone screens of every family. Standard = the stock
 * step of the unit's feature.xml (newsettings KeyStoneManager TRAPEZOIDADJUST_X_2 / _Y_2, default 6.0 / 3.375, MIRA
 * 6.0 / 3.0), pixel = 1 unit of the vendor's corner coordinates (AVS 2026-12-11: two stacked TITANs need finer steps
 * than stock to line the pictures up). Every screen opens in standard steps.
 */
public final class KeystoneStepTest {
    private static int passed, failed;

    private static void ok(String what, boolean cond) {
        if (cond) passed++;
        else { failed++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        defaults();
        featureXml();
        stockFeature();
        toggle();
        moves();
        System.out.println("KeystoneStepTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static void defaults() {
        KeystoneStep s = KeystoneStep.stock();
        ok("stock defaults 6.0 / 3.375 (KeyStoneManager getFeatureValue defaults)",
                KeystoneStep.STOCK_X == 6.0f && KeystoneStep.STOCK_Y == 3.375f && s.x() == 6.0f && s.y() == 3.375f);
        ok("a screen opens in standard steps", !s.pixel());
        ok("pixel step = 1 unit of the corner coordinates (the vendor call takes whole pixels)", KeystoneStep.PIXEL == 1.0f);
        ok("stock feature keys", "user_manu_keystone_step_x".equals(KeystoneStep.KEY_X)
                && "user_manu_keystone_step_y".equals(KeystoneStep.KEY_Y));
    }

    static void featureXml() {
        // the MIRA 4K feature.xml (stock firmware v131, the G0109 and G0110 config folders): x 6.0, y 3.0
        String y3 = "<features>\n        <feature key=\"user_manu_keystone_step_x\" value=\"6.0\" />\n"
                + "        <feature key=\"user_manu_keystone_step_y\" value=\"3.0\" />\n</features>\n";
        KeystoneStep m = KeystoneStep.of(y3);
        ok("MIRA: standard y = 3.0 from its feature.xml", m.x() == 6.0f && m.y() == 3.0f);
        ok("no feature.xml: the stock defaults", KeystoneStep.of(null).x() == 6.0f && KeystoneStep.of(null).y() == 3.375f);
        ok("no keys (X50, TITAN, RS30): the stock defaults", KeystoneStep.of("<features>\n<feature key=\"support_3D\" value=\"1\" />\n</features>\n").y() == 3.375f);
        ok("one key only: the other keeps its default",
                KeystoneStep.of("<feature key=\"user_manu_keystone_step_y\" value=\"4.5\" />\n").x() == 6.0f
                        && KeystoneStep.of("<feature key=\"user_manu_keystone_step_y\" value=\"4.5\" />\n").y() == 4.5f);
        ok("a value that is no number: the default (stock simpleCatch)",
                KeystoneStep.of("<feature key=\"user_manu_keystone_step_x\" value=\"six\" />\n").x() == 6.0f);
        ok("a commented line is not read",
                KeystoneStep.of("<!-- <feature key=\"user_manu_keystone_step_x\" value=\"9.0\" /> -->\n").x() == 6.0f);
        ok("the first line naming the key wins",
                KeystoneStep.of("<feature key=\"user_manu_keystone_step_x\" value=\"8.0\" />\n"
                        + "<feature key=\"user_manu_keystone_step_x\" value=\"9.0\" />\n").x() == 8.0f);
        ok("a zero or negative step would freeze the corner: the default",
                KeystoneStep.of("<feature key=\"user_manu_keystone_step_x\" value=\"0\" />\n").x() == 6.0f
                        && KeystoneStep.of("<feature key=\"user_manu_keystone_step_y\" value=\"-3\" />\n").y() == 3.375f);
        ok("a key that only starts like ours is not ours",
                KeystoneStep.of("<feature key=\"user_manu_keystone_step_x_old\" value=\"9.0\" />\n").x() == 6.0f);
    }

    /** StockFeature: one value of the unit's feature list, read as stock GmFeatureSupportUtils.getFeatureValue. */
    static void stockFeature() {
        // the RS 20 Plus feature.xml (G0063, stock v1.6.52): adaptive AK 5 and no AK4 image type
        String adaptive5 = "<features>\n    <feature key=\"support_Adaptived_AK\" value=\"5\"/>\n</features>\n";
        ok("a key's value as written", "5".equals(StockFeature.value(adaptive5, "support_Adaptived_AK", "3")));
        ok("an absent key: the default", "0".equals(StockFeature.value(adaptive5, "obstacle_ak_image_type", "0")));
        ok("an absent key with a null default: null", StockFeature.value(adaptive5, "obstacle_ak_image_type", null) == null);
        ok("no list: the default", "3".equals(StockFeature.value(null, "support_Adaptived_AK", "3")));
        ok("a line naming the key without a value does not end the search",
                "2".equals(StockFeature.value("<feature key=\"obstacle_ak_image_type\"/>\n"
                        + "<feature key=\"obstacle_ak_image_type\" value=\"2\"/>\n", "obstacle_ak_image_type", "0")));
        ok("a commented line is not read", "0".equals(StockFeature.value(
                "<!-- <feature key=\"obstacle_ak_image_type\" value=\"1\"/> -->\n", "obstacle_ak_image_type", "0")));
        ok("the value is not trimmed (the callers parse it)",
                " 5 ".equals(StockFeature.value("<feature key=\"support_Adaptived_AK\" value=\" 5 \"/>\n", "support_Adaptived_AK", "3")));
        ok("a key that only starts like ours is not ours", "0".equals(StockFeature.value(
                "<feature key=\"obstacle_ak_image_type_old\" value=\"1\"/>\n", "obstacle_ak_image_type", "0")));
    }

    static void toggle() {
        KeystoneStep s = KeystoneStep.of("<feature key=\"user_manu_keystone_step_y\" value=\"3.0\" />\n");
        ok("toggle on: pixel steps on both axes", s.toggle() && s.pixel() && s.x() == 1.0f && s.y() == 1.0f);
        ok("the standard step is kept while pixel steps are on", s.stockX() == 6.0f && s.stockY() == 3.0f);
        ok("toggle off: the standard step again", !s.toggle() && !s.pixel() && s.x() == 6.0f && s.y() == 3.0f);
    }

    /** The screens add the step to the corner and round (MT9681: Math.round, Kotlin roundToInt). */
    static void moves() {
        KeystoneStep s = KeystoneStep.stock();
        ok("standard: x 6 px per press", Math.round(100 + s.x()) == 106 && Math.round(100 - s.x()) == 94);
        ok("standard: y 3 or 4 px per press (3.375 rounded)", Math.round(100 - s.y()) == 97 && Math.round(97 + s.y()) == 100);
        s.toggle();
        ok("pixel: exactly 1 px per press on both axes", Math.round(100 + s.x()) == 101 && Math.round(100 - s.y()) == 99);
        float y = 3.375f;                                  // a float target (core panels keep them) after a standard press
        ok("pixel on a float target still moves one whole pixel", Math.round(y + s.y()) - Math.round(y) == 1);
    }
}
