// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.jmgo.heat.DlpHeat;
import org.lumen.jmgo.heat.HeatTable;
import org.lumen.jmgo.power.FakeShark;
import org.lumen.menu.Model;
import org.lumen.projector.R;
import org.lumen.projector.diag.JmgoDiagnostics;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorItems;
import org.lumen.sensors.SensorValues;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The sensor card and the diagnostics of the KD11CN over a light engine that answers. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NamedResources.class)
public final class JmgoSensorsTest {
    private final FakeShark hal = new FakeShark();
    private final Deque<Runnable> thread = new ArrayDeque<>();

    /** A table of its app, wherever it lies: in the folder of the model or in that of its line. */
    private static String asset(String name) throws Exception { return Files.readString(Model.of("kd11cn").asset(name)); }

    private DlpHeat heat() throws Exception { return new DlpHeat(hal, HeatTable.parse(asset("lumen_jmgo/heat.tsv"))); }

    private void work() { while (!thread.isEmpty()) thread.poll().run(); }

    @Test public void theCardShowsTheHottestLaser() throws Exception {
        JmgoSensorReader reader = new JmgoSensorReader(heat(), thread::add, Runnable::run);
        assertThat(reader.items()).containsExactlyElementsIn(SensorItems.parse(asset("lumen_sensors/items.tsv")));
        hal.volts.put(2, 512);
        hal.volts.put(4, 250);
        List<SensorValues> got = new ArrayList<>();
        reader.read(List.of(SensorItem.TEMP_LIGHT), got::add);
        assertThat(got).isEmpty();                                                  // never on the thread that asks
        work();
        assertThat(got.get(0).tempLight).isEqualTo(58);
        hal.dead = true;
        reader.read(List.of(SensorItem.TEMP_LIGHT), got::add);
        new JmgoSensorReader(null, thread::add, Runnable::run).read(List.of(SensorItem.TEMP_LIGHT), got::add);
        work();
        assertThat(got.get(1).tempLight).isNull();
        assertThat(got.get(2).tempLight).isNull();
    }

    @Test public void theDiagnosticsOnlyRead() throws Exception {
        NamedResources.use(R.class);
        hal.volts.put(9, 512);
        List<String> got = new ArrayList<>();
        new JmgoDiagnostics(RuntimeEnvironment.getApplication(), hal, heat(), thread::add, Runnable::run).read(got::add);
        assertThat(got).hasSize(1);
        work();
        assertThat(got.get(1)).contains("201 currents of the lasers: R1023G950B920C0");
        assertThat(got.get(1)).contains("212 light engine: 3.0.4");
        assertThat(got.get(1)).contains("233 fans: [1443, 1467]");
        assertThat(got.get(1)).contains("1023 iris open: 1");
        assertThat(got.get(1)).contains("530 temperatures: lens 25.0");
        for (String call : hal.calls) assertThat(call).doesNotContain("put");
        hal.dead = true;
        new JmgoDiagnostics(RuntimeEnvironment.getApplication(), hal, null, thread::add, Runnable::run).read(got::add);
        work();
        assertThat(got.get(3)).contains("205 light on: error");
        assertThat(got.get(3)).contains("530 temperatures: n/a");
    }
}
