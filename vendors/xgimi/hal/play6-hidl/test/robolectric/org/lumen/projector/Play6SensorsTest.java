// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;
import org.lumen.projector.panel.GmpfSensorReader;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorItems;
import org.lumen.sensors.SensorValues;

/** The sensors of the Play 6: the temperature inside, and no call that its vendor would not know. */
public final class Play6SensorsTest extends Play6Session {
    private SensorValues read(Set<SensorItem> items) {
        SensorValues[] out = new SensorValues[1];
        new GmpfSensorReader().read(new ArrayList<>(items), v -> out[0] = v);
        settle();
        return out[0];
    }

    @Test public void theTableOfTheModelIsRead() throws Exception {
        Vendor.ANSWERS.put("438", 41);
        String table = Files.readString(Path.of(System.getProperty("lumen.root"), "devices/g0058/sensors.tsv"));
        Set<SensorItem> items = SensorItems.read(SensorItems.parse(table), new GmpfSensorReader().items());
        assertThat(read(items).tempSystem).isEqualTo(41);
        assertThat(order()).containsExactly("438()");
    }

    @Test public void whatItDoesNotHaveIsNeverSent() {
        List<SensorItem> others = new ArrayList<>(EnumSet.complementOf(EnumSet.of(SensorItem.TEMP_SYSTEM)));
        SensorValues v = read(EnumSet.copyOf(others));
        assertThat(order()).isEmpty();
        assertThat(v.tempLight).isNull();
        assertThat(v.tofMm).isNull();
    }
}
