// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where the thermistors of a model are, as its stock has it (hippo_configs.xml SAR_IIO_DEVICE and TEMPERATURE_..._CHANNEL_MUX): the converter that
 * measures them, and for each its channel, its resistance at 25 degrees and its B value, and the resistor before it. Data of the model:
 * devices/&lt;code&gt;/hal/heat.tsv.
 */
public final class HeatTable {
    /** One thermistor; the two resistors in the same unit. */
    static final class Sensor {
        final int channel;
        final double at25, b, before;

        Sensor(int channel, double at25, double b, double before) {
            this.channel = channel;
            this.at25 = at25;
            this.b = b;
            this.before = before;
        }
    }

    final String converter;
    final Map<String, Sensor> sensors;

    private HeatTable(String converter, Map<String, Sensor> sensors) {
        this.converter = converter;
        this.sensors = Collections.unmodifiableMap(sensors);
    }

    /** The first row names the converter, every other one a sensor and its four numbers; # begins a comment. */
    public static HeatTable parse(String text) {
        String converter = null;
        Map<String, Sensor> out = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            if (converter == null) {
                if (f.length != 2 || !f[0].equals("converter")) throw new IllegalArgumentException("no converter before " + line);
                converter = f[1];
                continue;
            }
            if (f.length != 5) throw new IllegalArgumentException("sensor: " + line);
            Sensor s = new Sensor(Integer.parseInt(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]), Double.parseDouble(f[4]));
            if (s.channel < 0 || s.at25 <= 0 || s.b <= 0 || s.before <= 0 || out.put(f[0], s) != null) throw new IllegalArgumentException("sensor: " + line);
        }
        if (out.isEmpty()) throw new IllegalArgumentException("no sensor");
        return new HeatTable(converter, out);
    }
}
