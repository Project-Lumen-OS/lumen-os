// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;
import org.lumen.hal.AidlTransport;
import org.lumen.projector.panel.GmpfSensorReader;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorItems;
import org.lumen.sensors.SensorValues;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The sensors of the Z9X HB line: its table has the temperature inside, and nothing else is asked. */
@Config(shadows = FakeServices.class)
public final class AidlSensorsTest extends GmpfSession {
    @Override protected void boot() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        startProcess();
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeServices.event(type, value); }

    private SensorValues read(Set<SensorItem> items) {
        SensorValues[] out = new SensorValues[1];
        new GmpfSensorReader().read(new ArrayList<>(items), v -> out[0] = v);
        settle();
        return out[0];
    }

    @Test public void theTableOfTheLineIsRead() throws Exception {
        boot();
        Vendor.ANSWERS.put("Temperature 6", 41);
        String table = Files.readString(Path.of(System.getProperty("lumen.root"), "vendors/xgimi/lines/hb/sensors.tsv"));
        Set<SensorItem> items = SensorItems.read(SensorItems.parse(table), new GmpfSensorReader().items());
        assertThat(read(items).tempSystem).isEqualTo(41);
        assertThat(order()).containsExactly("Temperature 6()");
    }

    /** The distance and the motion wait for a check on the projector, whoever asks. */
    @Test public void theOtherSensorsAreNotAsked() {
        boot();
        read(new GmpfSensorReader().items());
        List<String> asked = order();
        assertThat(asked).containsExactly("Temperature 6()");
    }
}
