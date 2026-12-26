// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.projector.picture.PictureModes;

/** Whether the stock of this unit has the film mode that makes the original frame one call: the switch in its own feature file. */
public final class RealCinemaTest {
    private static final String ON = "<features>\n    <feature key=\"real_cinema_mode\" value=\"1\"/>\n</features>\n";

    @AfterEach
    void theFileOfTheUnit() { RealCinema.reader(FeatureFile::of); }

    @Test
    void onlyTheFirstLineOfTheKeyWithAOneCounts() {
        assertThat(RealCinema.value(ON)).isTrue();
        for (String off : new String[] {null, "", ON.replace("value=\"1\"", "value=\"0\""), "<!-- <feature key=\"real_cinema_mode\" value=\"1\"/> -->\n", ON.replace("real_cinema_mode", "real_cinema"),
                "<feature key=\"real_cinema_mode\" value=\"0\"/>\n" + ON}) {
            assertWithMessage(off).that(RealCinema.value(off)).isFalse();
        }
    }

    @Test
    void theFileIsThatOfTheModel() {
        List<String> asked = new ArrayList<>();
        RealCinema.reader(model -> {
            asked.add(model);
            return ON;
        });
        assertThat(RealCinema.on("H0063")).isTrue();
        assertThat(RealCinema.on(null)).isFalse();
        assertThat(asked).containsExactly("H0063");
    }

    /** The step goes out where the original frame is and the unit's file does not name the feature. The settings app of the Dangbei S9 Ultra Max never looks. */
    @Test
    void theTimingStepIsThatOfTheStock() {
        ModelMenu.use(ModelMenu.parse("H0063\ttraits\toriginal_frame\nG0153\ttraits\toriginal_frame original_timing\nG0170\ttraits\tdolby_modes\n", PictureModes.parse("picture.mode\tai\t10\n")));
        try {
            for (boolean on : new boolean[] {true, false}) {
                RealCinema.reader(model -> on ? ON : null);
                assertWithMessage("H0063 " + on).that(RealCinema.timingStep("H0063")).isEqualTo(!on);
                assertWithMessage("G0153 " + on).that(RealCinema.timingStep("G0153")).isTrue();
                assertWithMessage("G0170 " + on).that(RealCinema.timingStep("G0170")).isFalse();
            }
            assertThat(RealCinema.timingStep(null)).isFalse();
        } finally {
            ModelMenu.use(Map.of());
        }
    }
}
