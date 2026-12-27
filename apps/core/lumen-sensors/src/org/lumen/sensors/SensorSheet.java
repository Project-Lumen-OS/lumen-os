// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.lumen.signal.SignalText;

/** What the sensor card draws: sections and label / value rows, only rows with a value. Pure, host tested. */
public final class SensorSheet {
    public record Row(boolean section, String key, String label, String value) {
        @Override public String toString() { return section ? "# " + label : label + " = " + value; }
    }

    /** The full sheet, and the rows of the small card. */
    public final List<Row> rows = new ArrayList<>(), cardRows = new ArrayList<>();

    private final Set<SensorItem> items;
    /** the texts lumen_sensors_&lt;key&gt; */
    private final SignalText.Words w;

    public SensorSheet(SensorValues v, Set<SensorItem> items, SignalText.Words w) {
        this.items = items;
        this.w = w;
        section("sec_temp", degrees(SensorItem.TEMP_SYSTEM, v.tempSystem), degrees(SensorItem.TEMP_LIGHT, v.tempLight),
                degrees(SensorItem.TEMP_DMD, v.tempDmd), degrees(SensorItem.TEMP_SOC, v.tempSoc));
        section("sec_position", row(SensorItem.TOF, "tof", v.tofMm == null ? null : w.get("metres", number(v.tofMm / 1000.0, 2))),
                row(SensorItem.MOTION, "accel", axes(v.accel, 1000.0, 2)), row(SensorItem.MOTION, "gyro", axes(v.gyro, 1.0, 0)));
        section("sec_system", percent(SensorItem.CPU, v.cpuPercent), percent(SensorItem.RAM, v.ramPercent));
    }

    private void section(String key, Row... all) {
        List<Row> there = Arrays.stream(all).filter(Objects::nonNull).toList();
        if (there.isEmpty()) return;
        rows.add(new Row(true, key, w.get(key), null));
        rows.addAll(there);
    }

    /** The row {@code key} of {@code i}, null when it is not read here or has no value; on the small card too where the item is. */
    private Row row(SensorItem i, String key, String value) {
        if (value == null || !items.contains(i)) return null;
        Row r = new Row(false, key, w.get(key), value);
        if (i.card) cardRows.add(r);
        return r;
    }

    private Row degrees(SensorItem i, Integer c) { return row(i, i.token, c == null ? null : w.get("degrees", c)); }

    private Row percent(SensorItem i, Integer p) { return row(i, i.token, p == null ? null : w.get("percent", p)); }

    /** "x 0,01  y -0,02  z 1,00": three axes, the units as the vendor reports them divided by {@code div}. */
    private String axes(int[] a, double div, int digits) {
        if (a == null || a.length < 3) return null;
        return "x " + number(a[0] / div, digits) + "  y " + number(a[1] / div, digits) + "  z " + number(a[2] / div, digits);
    }

    private String number(double v, int digits) {
        return String.format(Locale.ROOT, "%." + digits + "f", v).replace('.', w.decimal()).replace('-', '\u2212');
    }
}
