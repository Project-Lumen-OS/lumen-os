// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.HalThread;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorReader;
import org.lumen.sensors.SensorValues;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The sensor card's reader of the MT9681 family (X50 Ultra, Ultra Max, RS30 Ultra Max, TITAN) over the app's own gmpf
 * client: TemperatureManager 6 inside and 7 the red laser sensor (the reads the signal panel makes) and the DMD sensor.
 */
public final class Mt9681SensorReader implements SensorReader {
    private static final String TAG = "LumenSensors";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<SensorItem> ITEMS = Collections.unmodifiableSet(EnumSet.of(SensorItem.TEMP_SYSTEM,
            SensorItem.TEMP_LIGHT, SensorItem.TEMP_DMD));

    @Override public Set<SensorItem> items() { return ITEMS; }

    @Override public void read(List<SensorItem> items, Consumer<SensorValues> cb) {
        HalThread.post("sensor card", g -> {
            SensorValues v = null;
            try {
                v = readOnHal(g, items);
            } finally {
                final SensorValues r = v;
                MAIN.post(() -> cb.accept(r));
            }
        });
    }

    static SensorValues readOnHal(Clients g, List<SensorItem> items) {
        SensorValues v = new SensorValues();
        for (SensorItem i : items) {
            try {
                if (i == SensorItem.TEMP_SYSTEM) v.tempSystem = SensorValues.temp(g.unit.systemTemperature());
                else if (i == SensorItem.TEMP_LIGHT) v.tempLight = SensorValues.temp(g.unit.laserTemperature());
                else if (i == SensorItem.TEMP_DMD) v.tempDmd = SensorValues.temp(g.unit.dmdTemperature());
            } catch (Throwable t) {
                Log.d(TAG, i + ": " + t);
            }
        }
        return v;
    }
}
