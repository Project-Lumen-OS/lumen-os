// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.chipvolume;

import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/** The recipes of the projector apps of all models: each brings the table of the levels that its chip keeps. */
final class EveryAppHasATableTest {
    /**
     * Whoever made the projector. An app without the table leaves the level of the chip where the HAL starts: at 0 on XGIMI, silent, and at full on JMGO, where the volume bar moved and the sound
     * stayed as loud as before.
     */
    @Test
    void everyProjectorAppShipsATable() throws Exception {
        Map<String, List<String>> apps = new TreeMap<>();
        for (String line : Files.readAllLines(Path.of(System.getProperty("lumen.models"), "recipes.tsv"))) {
            String[] cells = line.split("\t");   // the model, the app, a line of its recipe
            if (cells[1].equals("LumenProjector")) apps.computeIfAbsent(cells[0], m -> new ArrayList<>()).add(cells[2]);
        }
        int n = 0;
        for (Map.Entry<String, List<String>> app : apps.entrySet()) {
            n++;
            assertWithMessage(app.getKey()).that(app.getValue().stream().filter(l -> l.matches("file +\\S+/audio/chip_volume\\.tsv assets/lumen_audio/chip_volume\\.tsv")).count())
                    .isEqualTo(1);
        }
        assertWithMessage("projector apps found").that(n).isGreaterThan(0);
    }
}
