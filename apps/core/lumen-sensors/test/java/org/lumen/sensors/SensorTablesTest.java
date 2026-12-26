// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The sensors.tsv of the models: a name that no item has would be a row that never comes. */
public final class SensorTablesTest {
    private static final Path TREE = Path.of(System.getProperty("lumen.root"));

    private static List<Path> tables() throws IOException {
        List<Path> out = new ArrayList<>();
        for (String where : new String[] {"devices", "vendors/xgimi/lines", "vendors/xgimi/platforms"}) {
            try (DirectoryStream<Path> all = Files.newDirectoryStream(TREE.resolve(where))) {
                for (Path p : all) if (Files.isRegularFile(p.resolve("sensors.tsv"))) out.add(p.resolve("sensors.tsv"));
            }
        }
        return out;
    }

    @Test
    void everyRowIsAnItemOfTheVendor() throws IOException {
        assertThat(tables()).isNotEmpty();
        for (Path t : tables()) {
            String tsv = Files.readString(t);
            long rows = tsv.lines().filter(l -> !l.isBlank() && !l.startsWith("#") && !l.startsWith("item\t")).count();
            Set<SensorItem> items = SensorItems.parse(tsv);
            assertWithMessage(t.toString()).that(items).hasSize((int) rows);
            assertWithMessage(t.toString()).that(items).containsAnyOf(SensorItem.TEMP_SYSTEM, SensorItem.TEMP_LIGHT);
        }
    }
}
