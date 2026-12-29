// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The rows of the menu that came with a firmware: offered where the vendor has their calls, and nowhere else. */
final class GmpfFirmwareTest {
    private static final List<String> X50 = List.of("G0100", "G0111"), TITAN = List.of("H0061", "H0062", "H0063"), FLAGSHIP = List.of("G0153", "G0155", "G0169", "G0171"),
            BY_107 = List.of("G0114", "G0115", "G0124", "G0125", "G0168", "G0170"), MIRA = List.of("G0104", "G0109", "G0110");
    private static final String[] FIRMWARES = {"v1.2.54", "v1.2.64", "v1.2.99", "v1.3.1", "v1.3.38", "v1.3.44", "", null};

    /** The page of the dynamic black came with 1.3.38, and the TITANs kept it with a table of their own. */
    @Test
    void theDynamicBlackPageCameWithOneFirmware() {
        for (String row : new String[] {"picture.db_page", "picture.db_page.switch", "picture.db_page.level", "picture.db_page.subtitle_top", "picture.db_page.subtitle_bottom", "picture.db_page.reset"}) {
            for (GmpfModel m : GmpfModel.all()) {
                for (String fw : FIRMWARES) assertWithMessage(row + " " + m.model + " " + fw).that(GmpfFirmware.offered(row, m.model, fw)).isEqualTo(sinceDynamicBlack(m.model, fw));
            }
        }
    }

    @Test
    void theLevelOfTheDynamicBlackIsOlderOnTheAura() {
        for (GmpfModel m : GmpfModel.all()) {
            for (String fw : FIRMWARES) {
                assertWithMessage(m.model + " " + fw).that(GmpfFirmware.DYNAMIC_BLACK_LEVEL.offered(m.rule, fw)).isEqualTo(sinceDynamicBlack(m.model, fw) || MIRA.contains(m.model));
            }
        }
    }

    private static boolean sinceDynamicBlack(String model, String fw) {
        return (X50.contains(model) || TITAN.contains(model)) && "v1.3.38".equals(fw) || TITAN.contains(model) && "v1.3.44".equals(fw);
    }

    @Test
    void theOtherRowsOfAFirmware() {
        for (GmpfModel m : GmpfModel.all()) {
            boolean wide = X50.contains(m.model) || TITAN.contains(m.model), flagship = FLAGSHIP.contains(m.model), xgimi = !"G0153".equals(m.model);   // the stock of Dangbei sends neither the lens memory nor the colour space
            for (String fw : FIRMWARES) {
                String what = m.model + " " + fw;
                assertWithMessage(what).that(GmpfFirmware.offered("keystone.color_uniformity", m.model, fw)).isEqualTo(wide && !"v1.2.54".equals(fw));
                assertWithMessage(what).that(GmpfFirmware.offered("zoom.memory", m.model, fw)).isEqualTo(wide || flagship && xgimi);
                assertWithMessage(what).that(GmpfFirmware.SHIFT_PAGE.offered(m.rule, fw)).isEqualTo(wide || flagship);
                assertWithMessage(what).that(GmpfFirmware.SHIFT_PAGE_107.offered(m.rule, fw)).isEqualTo(BY_107.contains(m.model));
                assertWithMessage(what).that(GmpfFirmware.HDMI_COLOR_SPACE.offered(m.rule, fw)).isEqualTo(flagship && xgimi || sinceDynamicBlack(m.model, fw));
                assertWithMessage(what).that(GmpfFirmware.AI_CONTRAST_IN_HDR.offered(m.rule, fw)).isEqualTo(sinceDynamicBlack(m.model, fw));
                assertWithMessage(what).that(GmpfFirmware.FAN_STEPS.offered(m.rule, fw)).isEqualTo(wide && !(TITAN.contains(m.model) && "v1.2.99".equals(fw)));
            }
        }
    }

    @Test
    void whatIsKnownOfNoFirmware() {
        assertWithMessage("a row that every firmware has").that(GmpfFirmware.offered("lamp", "G0111", "")).isTrue();
        assertWithMessage("a line of the table without a row").that(GmpfFirmware.ofRow("")).isNull();
        assertThat(GmpfFirmware.LENS_MEMORY.on(null)).isFalse();
        assertThat(GmpfFirmware.LENS_MEMORY.offered(null, "v1.3.38")).isFalse();
        assertThat(GmpfFirmware.offered("zoom.memory", "G0082", "v1.3.38")).isFalse();
    }
}
