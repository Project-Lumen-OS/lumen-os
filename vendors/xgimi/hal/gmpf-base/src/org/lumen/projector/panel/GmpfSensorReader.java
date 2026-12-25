// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorReader;
import org.lumen.sensors.SensorValues;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The sensors of the projectors with a gmpf client, as IGmpf names them: 438 inside, 439 light source (sensor 5) and DMD
 * (sensor 2), 279 distance to the wall, 584 motion. Which of them a model has is its sensors.tsv: SensorPanel asks for no
 * other. Never 194, 275 or IGmpf2 252.
 */
public final class GmpfSensorReader implements SensorReader {
    private static final String TAG = "LumenSensors";
    private static final Set<SensorItem> ITEMS = Collections.unmodifiableSet(EnumSet.of(SensorItem.TEMP_SYSTEM,
            SensorItem.TEMP_LIGHT, SensorItem.TEMP_DMD, SensorItem.TOF, SensorItem.MOTION));
    /** The LED board, as the signal panel reads it (GmpfSignalReader). */
    private static final int LED_SENSOR = 5;
    /** Entry 2 "DMD" of the vendor's sensor list (tempctrl_pid.json). */
    private static final int DMD_SENSOR = 2;
    /** getMotionDetection: {acc x, y, z, gyro x, y, z, type} */
    private static final int ACC = 0, GYRO = 3, MOTION_FIELDS = 6;

    @Override public Set<SensorItem> items() { return ITEMS; }

    @Override public void read(List<SensorItem> items, Consumer<SensorValues> cb) {
        Hal.query((g, g2) -> readOnHal(g, items), cb::accept);
    }

    private static SensorValues readOnHal(GmpfBase<?> g, List<SensorItem> items) {
        SensorValues v = new SensorValues();
        for (SensorItem i : items) {
            try {
                switch (i) {
                    case TEMP_SYSTEM: v.tempSystem = SensorValues.temp(g.getSystemTemperature()); break;
                    case TEMP_LIGHT: v.tempLight = SensorValues.temp(g.getSensorTemperature(LED_SENSOR)); break;
                    case TEMP_DMD: v.tempDmd = SensorValues.temp(g.getSensorTemperature(DMD_SENSOR)); break;
                    case TOF: v.tofMm = SensorValues.tof(g.getTofDistance()); break;
                    case MOTION: {
                        int[] m = g.getMotionDetection();
                        if (m != null && m.length >= MOTION_FIELDS) {
                            v.accel = new int[] {m[ACC], m[ACC + 1], m[ACC + 2]};
                            v.gyro = new int[] {m[GYRO], m[GYRO + 1], m[GYRO + 2]};
                        }
                        break;
                    }
                    default: break;
                }
            } catch (Exception e) {
                Log.d(TAG, i + ": " + e);
            }
        }
        return v;
    }
}
