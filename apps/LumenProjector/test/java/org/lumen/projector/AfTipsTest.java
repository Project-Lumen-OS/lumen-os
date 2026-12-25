// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The tip of a slow autofocus, from the event of the vendor to what is on screen, as the stock of the X50 shows it. */
public final class AfTipsTest {

    private static String s(int type, String value) {
        return AfTips.step(type, value).toString();
    }

    /** Image 1 is the tip, 0 the layer alone, and no other image is known. */
    @Test void aTipIsShown() {
        assertWithMessage("show with the pill").that(s(336, "{\"imgID\":1,\"cmd\":1,\"dust_percent\":0}")).isEqualTo("SHOW pill alpha 0");
        assertWithMessage("show, the layer alone").that(s(336, "{\"imgID\":0,\"cmd\":1,\"dust_percent\":40}")).isEqualTo("SHOW layer alpha 102");
        assertWithMessage("show of another image: nothing").that(s(336, "{\"imgID\":2,\"cmd\":1,\"dust_percent\":0}")).isEqualTo("NONE");
        assertWithMessage("show without an image: nothing").that(s(336, "{\"cmd\":1,\"dust_percent\":0}")).isEqualTo("NONE");
        assertWithMessage("show without dust: alpha 0").that(s(336, "{\"cmd\": 1, \"imgID\": 1}")).isEqualTo("SHOW pill alpha 0");
    }

    @Test void theLayerDarkensAndGoes() {
        assertWithMessage("alpha 100 % = 255").that(s(336, "{\"imgID\":1,\"cmd\":2,\"dust_percent\":100}")).isEqualTo("ALPHA 255");
        assertWithMessage("alpha clamped above").that(s(336, "{\"cmd\":2,\"dust_percent\":250}")).isEqualTo("ALPHA 255");
        assertWithMessage("alpha clamped below").that(s(336, "{\"cmd\":2,\"dust_percent\":-5}")).isEqualTo("ALPHA 0");
        assertWithMessage("cancel").that(s(336, "{\"imgID\":1,\"cmd\":0,\"dust_percent\":0}")).isEqualTo("CANCEL");
        assertWithMessage("unknown cmd: nothing").that(s(336, "{\"imgID\":1,\"cmd\":3}")).isEqualTo("NONE");
        assertWithMessage("no json: nothing").that(s(336, "x").equals("NONE") && s(336, null).equals("NONE") && s(336, "").equals("NONE")).isTrue();
        assertWithMessage("a number as a string (Gson reads it)").that(s(336, "{\"imgID\":\"1\",\"cmd\":\"1\"}")).isEqualTo("SHOW pill alpha 0");
        assertWithMessage("another event: nothing").that(s(335, "{\"imgID\":1,\"cmd\":1}").equals("NONE") && s(8, "").equals("NONE")).isTrue();
    }

    @Test void theNumbersAreThoseOfTheStock() {
        assertWithMessage("alpha steps")
                .that(AfTips.alpha(0) == 0 && AfTips.alpha(1) == 2 && AfTips.alpha(50) == 127 && AfTips.alpha(99) == 252
                && AfTips.alpha(100) == 255).isTrue();
        assertWithMessage("stock pill colour -12160769").that(AfTips.PILL_COLOR).isEqualTo(-12160769);
        assertWithMessage("stock 30 s auto cancel").that(AfTips.AUTO_CANCEL_MS).isEqualTo(30_000);
    }
}
