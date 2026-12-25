// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Whether the stock of this unit has the film mode that makes the original frame one call: the switch in its own feature file. */
public final class RealCinemaTest {
    private static final String ON = "<features>\n    <feature key=\"real_cinema_mode\" value=\"1\"/>\n</features>\n";

    @AfterEach
    void theFileOfTheUnit() { RealCinema.reader(RealCinema::featureXml); }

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
}
