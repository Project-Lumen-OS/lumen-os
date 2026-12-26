// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;

import org.junit.Test;
import org.lumen.projector.panel.GmpfSensorReader;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorItems;
import org.lumen.sensors.SensorValues;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/** The sensors of the Z9X and the RS 20 line, each asked once and none of them holding up the others. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class})
public final class HidlSensorsTest extends GmpfSession {
    @Override protected void boot() {
        ShadowProcess.setPid(4321);
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    @Test public void theTableOfTheModelIsRead() throws Exception {
        String table = Files.readString(Path.of(System.getProperty("lumen.root"), "vendors/xgimi/lines/z9x/sensors.tsv"));
        Set<SensorItem> model = SensorItems.parse(table), items = SensorItems.read(model, new GmpfSensorReader().items());
        assertThat(items).isEqualTo(model);
        boot();
        run(120_000);                                            // the distance has a budget of its own in the client
        Vendor.calls();
        Vendor.ANSWERS.put("438", 41);
        Vendor.ANSWERS.put("439", 47);
        Vendor.ANSWERS.put("279", 2350);
        Vendor.lose("439(2)", 1);
        SensorValues[] v = new SensorValues[1];
        new GmpfSensorReader().read(new ArrayList<>(items), r -> v[0] = r);
        settle();
        assertThat(order()).containsExactly("438()", "439(5)", "439(2) lost", "279()", "584()").inOrder();
        assertThat(v[0].tempSystem).isEqualTo(41);
        assertThat(v[0].tempLight).isEqualTo(47);
        assertThat(v[0].tempDmd).isNull();
        assertThat(v[0].tofMm).isEqualTo(2350);
    }
}
