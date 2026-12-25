// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.device;

import java.util.Objects;

/** What {@link DeviceStateProvider} tells about the internal battery. While {@link #present} is false the rest says nothing. */
public final class BatteryFacts {
    /** A projector without a battery of its own. */
    public static final BatteryFacts NONE = new BatteryFacts(null, true, false, false, false);

    /** 0..100 percent, -1 while {@link #present} is false. */
    public final int level;
    /** The power adapter is in. */
    public final boolean adapter;
    /** The adapter is in and the battery is not full yet. */
    public final boolean charging;
    public final boolean full;
    /** The projector has an internal battery and its level has been read. */
    public final boolean present;
    /** Power saving is on. */
    public final boolean eco;

    /** @param level the percent, null while there is none */
    public BatteryFacts(Integer level, boolean adapter, boolean charging, boolean full, boolean eco) {
        this.present = level != null;
        this.level = present ? level : -1;
        this.adapter = adapter;
        this.charging = charging;
        this.full = full;
        this.eco = eco;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof BatteryFacts)) return false;
        BatteryFacts o = (BatteryFacts) other;
        return level == o.level && adapter == o.adapter && charging == o.charging && full == o.full && present == o.present && eco == o.eco;
    }

    @Override
    public int hashCode() {
        return Objects.hash(level, adapter, charging, full, present, eco);
    }

    @Override
    public String toString() {
        return "level=" + level + " adapter=" + adapter + " charging=" + charging + " full=" + full + " present=" + present + " eco=" + eco;
    }
}
