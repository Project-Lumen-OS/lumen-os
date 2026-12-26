// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.sensors.SensorItems;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The sensor card of the MT9681 family: a row of its table that the reader does not know would stay empty. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class Mt9681SensorsTest {
    @Test
    public void theReaderKnowsEveryItemOfTheTable() throws Exception {
        String table = Files.readString(Path.of(System.getProperty("lumen.root"), "vendors/xgimi/platforms/mt9681/sensors.tsv"));
        assertThat(new Mt9681SensorReader().items()).containsAtLeastElementsIn(SensorItems.parse(table));
    }
}
