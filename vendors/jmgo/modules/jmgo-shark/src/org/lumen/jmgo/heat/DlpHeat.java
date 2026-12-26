// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The temperatures of the lasers and of the lens, read as the stock reads them (hippo TemperaturePolicy.getSarAdcTemperature): the voltage of a
 * thermistor behind a resistor, and from it the degrees by its B value. It only reads. The fans and the limits of the heat are the business of the
 * vendor and of the board: Lumen has no part in them here.
 */
public final class DlpHeat {
    /** The rows of the table that are lasers begin with this. */
    static final String LASER = "laser";
    /** 1024 steps for 3.3 V: SAR_ADC_LEVEL_ACCURATE_MODE 1. */
    private static final double STEPS = 1024, VOLTS = 3.3, KELVIN = 273.15, AT_25 = 1 / (25 + KELVIN);

    private final Shark shark;
    private final HeatTable table;

    public DlpHeat(Shark shark, HeatTable table) {
        this.shark = shark;
        this.table = table;
    }

    /** Degrees C of every sensor, in the order of the table. A sensor that does not answer, or is not there, has none. */
    public Map<String, Double> read() { return read(""); }

    private Map<String, Double> read(String begins) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<String, HeatTable.Sensor> e : table.sensors.entrySet()) {
            if (!e.getKey().startsWith(begins)) continue;
            Double c = read(e.getValue());
            if (c != null) out.put(e.getKey(), c);
        }
        return out;
    }

    /** The hottest laser, null when none answers. */
    public Double laser() { return read(LASER).values().stream().max(Double::compare).orElse(null); }

    private Double read(HeatTable.Sensor s) {
        int[] raw;
        try {
            raw = shark.getArray(SharkCall.IIO_GET_VOLTAGES, table.converter, s.channel);
        } catch (SharkException e) {
            return null;
        }
        return raw == null || raw.length == 0 ? null : degrees(raw[0], s);
    }

    /** Null at both ends of the scale: a sensor that is cut off or shorted. */
    static Double degrees(int raw, HeatTable.Sensor s) {
        if (raw <= 0 || raw >= STEPS) return null;
        double volts = raw / STEPS * VOLTS, ohms = s.before * volts / (VOLTS - volts);
        return 1 / (Math.log(ohms / s.at25) / s.b + AT_25) - KELVIN;
    }
}
