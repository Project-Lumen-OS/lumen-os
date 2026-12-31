// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The temperature of the DMD, the chip with the mirrors, and what is too much for it: by its thermistor, or as a newer light engine says it itself
 * (hippo TemperaturePolicy.getDMDTemperature). Which of the two and the limits are data of the model or of its line: hal/dmd.tsv.
 */
public final class DmdHeat {
    /** The row of the thermistor in hal/heat.tsv. */
    static final String SENSOR = "dmd";
    /** BaseDisplayPolicy.getDmdTemperature: the number of this function of the light engine. */
    private static final int TEMPERATURE = 4;
    private static final Pattern VERSION = Pattern.compile("(\\d{1,3})\\.(\\d)(?:\\.(\\d))?");

    private static final class Row {
        final boolean engine;
        final int version;
        /** Infinite for none. */
        final double dimAt, endAt;

        Row(boolean engine, int version, double dimAt, double endAt) {
            this.engine = engine;
            this.version = version;
            this.dimAt = dimAt;
            this.endAt = endAt;
        }
    }

    /** One reading; {@code degrees} is null for none. */
    static final class Now {
        final Double degrees;
        final boolean dim, end;

        private Now(Double degrees, Row row) {
            this.degrees = degrees;
            dim = degrees != null && degrees >= row.dimAt;
            end = degrees != null && degrees >= row.endAt;
        }
    }

    private static final Now NONE = new Now(null, null);

    private final Shark shark;
    private final DlpHeat heat;
    private final List<Row> rows;
    /** The row of this light engine, null until its version was read. */
    private Row row;

    public DmdHeat(Shark shark, DlpHeat heat, String table) {
        this.shark = shark;
        this.heat = heat;
        rows = parse(table);
        if (rows.size() == 1) row = rows.get(0);
    }

    private static List<Row> parse(String text) {
        List<Row> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            boolean engine = f[0].equals("engine");
            if (f.length != 4 || !engine && !f[0].equals("thermistor")) throw new IllegalArgumentException("dmd: " + line);
            Row r = new Row(engine, Integer.parseInt(f[1]), f[2].equals("-") ? Double.POSITIVE_INFINITY : Double.parseDouble(f[2]), Double.parseDouble(f[3]));
            if (r.version <= (out.isEmpty() ? -1 : out.get(out.size() - 1).version)) throw new IllegalArgumentException("dmd, an older version: " + line);
            out.add(r);
        }
        if (out.isEmpty() || out.get(0).version != 0) throw new IllegalArgumentException("dmd: no row for every light engine");
        return out;
    }

    /** Colder than {@code nonsense} is no temperature. */
    Now read(double nonsense) {
        if (row == null) row = byVersion();
        if (row == null) return NONE;
        Double c = row.engine ? engine() : heat.mean(SENSOR);
        return c == null || c < nonsense ? NONE : new Now(c, row);
    }

    /** Null while the light engine does not say its version. */
    private Row byVersion() {
        int version;
        try {
            version = version(shark.getText(SharkCall.DISPLAY_GET_VERSION));
        } catch (SharkException e) {
            return null;
        }
        Row fits = null;
        for (Row r : rows) if (r.version <= version) fits = r;
        return fits;
    }

    /** BaseDisplayPolicy.getVersionInt: 6.0.1 is 601; -1 for a text that is none. */
    static int version(String text) {
        Matcher m = VERSION.matcher(text == null ? "" : text.trim());
        if (!m.matches()) return -1;
        return Integer.parseInt(m.group(1)) * 100 + Integer.parseInt(m.group(2)) * 10 + (m.group(3) == null ? 0 : Integer.parseInt(m.group(3)));
    }

    private Double engine() {
        try {
            if (shark.putArray(SharkCall.DISPLAY_SET_FUNCTION_PARAM, TEMPERATURE) < 0) return null;
            int[] bytes = shark.getArray(SharkCall.DISPLAY_GET_FUNCTION_PARAM, "");
            return bytes.length < 2 ? null : (double) (short) (bytes[1] << 8 | bytes[0] & 0xff);
        } catch (SharkException e) {
            return null;
        }
    }
}
