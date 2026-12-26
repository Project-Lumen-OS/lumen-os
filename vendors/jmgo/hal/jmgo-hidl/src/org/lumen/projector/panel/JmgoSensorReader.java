// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.jmgo.heat.DlpHeat;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorReader;
import org.lumen.sensors.SensorValues;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** The sensor card on a JMGO projector: the temperature of the lasers, on the thread of the light engine. */
public final class JmgoSensorReader implements SensorReader {
    private static final Set<SensorItem> ITEMS = Collections.singleton(SensorItem.TEMP_LIGHT);

    /** Null on a model without a table. */
    private final DlpHeat heat;
    private final Executor thread, main;

    public JmgoSensorReader(DlpHeat heat, Executor thread, Executor main) {
        this.heat = heat;
        this.thread = thread;
        this.main = main;
    }

    @Override public Set<SensorItem> items() { return ITEMS; }

    @Override public void read(List<SensorItem> items, Consumer<SensorValues> cb) {
        thread.execute(() -> {
            SensorValues v = new SensorValues();
            Double laser = heat == null || !items.contains(SensorItem.TEMP_LIGHT) ? null : heat.laser();
            if (laser != null) v.tempLight = SensorValues.temp(laser);
            main.execute(() -> cb.accept(v));
        });
    }
}
