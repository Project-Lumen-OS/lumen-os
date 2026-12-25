// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lumen.hal.GmpfModel;

/** On which projector the app guards, on which it covers the picture for good, and where it has nothing to do. */
final class DeviceTest {
    @Test
    void anImageOfTheFamilyGuardsOnItsOwnProjectorAndCoversThePictureOfEveryOtherOne() {
        for (GmpfModel image : GmpfModel.all()) {
            for (GmpfModel unit : GmpfModel.all()) {
                assertWithMessage(image.codename + " on " + unit.model).that(Device.fit(image.codename, unit.model, "")).isEqualTo(image == unit ? Fit.OWN : Fit.FOREIGN);
            }
            for (String other : new String[] {"G0082", "G0130", "G0058", "", null}) {
                assertWithMessage(image.codename + " on " + other).that(Device.fit(image.codename, other, "")).isEqualTo(Fit.FOREIGN);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"g0111, G0111", "g0100, G0100", "g0155, G0155", "g0168, G0168", "g0169, G0169", "g0170, G0170", "g0171, G0171", "h0061, H0061", "h0062, H0062", "h0063, H0063"})
    void theProjectorSaysItsNameOnceOrTwice(String image, String unit) {
        assertThat(Device.fit(image, unit, null)).isEqualTo(Fit.OWN);
        assertThat(Device.fit(" " + image + "\n", unit + " ", unit)).isEqualTo(Fit.OWN);
        assertThat(Device.fit(image, unit, "G0082")).isEqualTo(Fit.FOREIGN);
    }

    /** The Z9X and the X50 have the same product name, so nothing asks it. */
    @ParameterizedTest
    @CsvSource(value = {"'', G0082, G0082", "NULL, G0111, ''", "'', G0100, G0100", "'', H0062, H0062", "horse_popular, G0155, ''", "goat_elegant, G0130, ''", "play6, G0058, ''",
        "G0111, g0111, ''", "NULL, NULL, NULL"}, nullValues = "NULL")
    void anImageOfAnotherFamilyIsLeftAlone(String image, String unit, String model) {
        assertThat(Device.fit(image, unit, model)).isEqualTo(Fit.NONE);
    }
}
