// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What the signal panel reads on each model, from the tables as they are shipped. */
class ModelRowsTest {
    private static final Path TREE = Paths.get(System.getProperty("lumen.root"));
    private static final String MT9681 = "vendors/xgimi/platforms/mt9681/signal.tsv";
    /** What every MT9681 projector has. */
    private static final String PLATFORM = "hdmi_info hdr vrr allm game chip_rate range aspect edid port_hw hgig tone_map temp_light temp_system"
            + " picture_mode memc hdmi_format ";

    private static String read(String file) {
        try {
            return file == null ? null : Files.readString(TREE.resolve(file));
        } catch (IOException e) {
            throw new AssertionError(file, e);
        }
    }

    private static void has(String family, String model, String items, int... ports) {
        String rows = SignalItems.rows(read(family), read(model));
        List<String> tokens = new ArrayList<>();
        for (SignalItem i : SignalItems.parse(rows)) tokens.add(i.token);
        assertWithMessage(model != null ? model : family).that(tokens).containsExactlyElementsIn(items.split(" "));
        int[] all = {-1, -1, -1, -1, -1};
        System.arraycopy(ports, 0, all, 1, ports.length);
        assertWithMessage("the receiver's ports, " + (model != null ? model : family)).that(SignalItems.ports(rows)).isEqualTo(all);
    }

    @Test void mt9681() {
        has(MT9681, "vendors/xgimi/lines/x50/signal.model.tsv", PLATFORM + "freesync imax filmmaker dv_mode color_space", 2, 1, 0);
        has(MT9681, "vendors/xgimi/lines/rs30/signal.model.tsv", PLATFORM + "freesync imax dv_mode color_space", 2, 0, 1);
        has(MT9681, "devices/g0171/signal.model.tsv", PLATFORM + "freesync imax dv_mode color_space video panel", 2, 0, 1);
        has(MT9681, "vendors/xgimi/lines/mira/signal.model.tsv", PLATFORM.trim(), 0, 1, 2);
        has(MT9681, "devices/g0104/signal.model.tsv", PLATFORM + "freesync imax filmmaker dv_mode", 0, 1, 2);
    }

    /** The HB has no chip row: its client refuses the call, and the log filled with it (2026-11-24). */
    @Test void gmpf() {
        has("vendors/xgimi/lines/z9x/signal.tsv", null, "hdmi_info hdr vrr allm game chip range aspect edid freesync tone_map temp_light"
                + " temp_system picture_mode memc hdmi_format", 2, 0);
        has("vendors/xgimi/lines/hb/signal.tsv", null, "hdmi_info hdr vrr allm game range aspect edid freesync port_hw hgig tone_map"
                + " temp_system picture_mode memc hdmi_format", 0, 1);
        has("devices/g0058/signal.tsv", null, "hdmi_info hdr allm range aspect edid temp_system picture_mode memc");
        assertThat(SignalItems.costly(read("vendors/xgimi/lines/hb/signal.tsv"))).isTrue();
        assertThat(SignalItems.costly(read("vendors/xgimi/lines/z9x/signal.tsv"))).isFalse();
    }

    @Test void aModelTakesAwayReplacesAndAdds() {
        String family = "# c\nitem\tcall\tnote\nhdr\t78\tn\nvrr\t146\tn\nhdmi_format\tbridge\tn\n";
        assertThat(SignalItems.rows(family, "-vrr\t-\twhy\nhdmi_format\tbridge ports=1:2\tn\npanel\t57\tn\n"))
                .isEqualTo("hdr\t78\tn\nhdmi_format\tbridge ports=1:2\tn\npanel\t57\tn");
        assertThat(SignalItems.rows(family, null)).isEqualTo("hdr\t78\tn\nvrr\t146\tn\nhdmi_format\tbridge\tn");
        assertThat(SignalItems.rows(null, null)).isEmpty();
    }
}
