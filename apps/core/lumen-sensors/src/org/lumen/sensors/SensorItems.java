// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import java.util.EnumSet;
import java.util.Set;

import org.lumen.signal.SignalBudget;
import org.lumen.signal.SignalItems;

/**
 * The HAL items of one model: devices/&lt;c&gt;/sensors.tsv, in the app as assets/lumen_sensors/items.tsv. One row per
 * item (column 1 = SensorItem token, then the vendor call and a note), '#' starts a comment. Pure.
 */
public final class SensorItems {
    public static final String ASSET = "lumen_sensors/items.tsv";

    private SensorItems() {}

    public static Set<SensorItem> parse(String tsv) {
        Set<SensorItem> out = EnumSet.noneOf(SensorItem.class);
        for (String token : SignalItems.tokens(tsv)) {
            SensorItem i = SensorItem.of(token);
            if (i != null && i.hal) out.add(i);
        }
        return out;
    }

    /** What is read here at all: the model's HAL items that its reader knows. */
    public static Set<SensorItem> read(Set<SensorItem> model, Set<SensorItem> reader) {
        Set<SensorItem> out = EnumSet.noneOf(SensorItem.class);
        for (SensorItem i : model) if (i.hal && reader.contains(i)) out.add(i);
        return out;
    }

    /** What the card shows: what is read here, plus every system item. */
    public static Set<SensorItem> shown(Set<SensorItem> read) {
        Set<SensorItem> out = EnumSet.noneOf(SensorItem.class);
        for (SensorItem i : SensorItem.values()) if (!i.hal || read.contains(i)) out.add(i);
        return out;
    }

    /** The card opened again: {@code read} is due soon, but the slow distance read keeps its last time. */
    static void again(Set<SensorItem> read, SignalBudget<SensorItem> budget) {
        for (SensorItem i : read) if (i != SensorItem.TOF) budget.forget(i);
    }
}
