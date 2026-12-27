// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import java.util.function.BiConsumer;

import org.lumen.signal.Need;

/**
 * One value of the sensor card. A HAL item costs one vendor call (SignalBudget of lumen-signal counts it, never more than two a second
 * and none while the card is hidden), a system item reads a kernel file. Which HAL items a model has is data:
 * devices/&lt;c&gt;/sensors.tsv (assets/lumen_sensors/items.tsv).
 */
public enum SensorItem {
    /** temperature inside the projector, degrees C (IGmpf 438, TEMPERATURE 6) */
    TEMP_SYSTEM("temp_system", true, true, 4_000L, (to, v) -> to.tempSystem = v.tempSystem),
    /** light source temperature, degrees C (sensor 5 of IGmpf 439 and TEMPERATURE 7: the LED, the red laser) */
    TEMP_LIGHT("temp_light", true, true, 4_000L, (to, v) -> to.tempLight = v.tempLight),
    /** DMD temperature, degrees C: entry 2 "DMD" of the vendor's own sensor list (tempctrl_pid.json), the sensor its
     *  fan loop follows (sensor 2 of IGmpf 439 and TEMPERATURE 7); full sheet only */
    TEMP_DMD("temp_dmd", true, false, 4_000L, (to, v) -> to.tempDmd = v.tempDmd),
    /** distance to the wall in mm (IGmpf 279): one active measurement of about 0.6 s, so at most once a minute */
    TOF("tof", true, false, 60_000L, (to, v) -> to.tofMm = v.tofMm),
    /** accelerometer and gyroscope (IGmpf 584): the projector's position */
    MOTION("motion", true, false, 10_000L, (to, v) -> {
        to.accel = v.accel;
        to.gyro = v.gyro;
    }),
    /** processor temperature from the kernel's first thermal zone: no vendor call */
    TEMP_SOC("temp_soc", false, true, 2_000L, (to, v) -> to.tempSoc = v.tempSoc),
    /** processor load from /proc/stat: no vendor call */
    CPU("cpu", false, true, 2_000L, (to, v) -> to.cpuPercent = v.cpuPercent),
    /** memory in use from /proc/meminfo: no vendor call */
    RAM("ram", false, false, 2_000L, (to, v) -> to.ramPercent = v.ramPercent);

    public final String token;
    /** true = one vendor HAL call through the app's own client */
    public final boolean hal;
    /** true = on the small card too, false = only in the full sheet */
    public final boolean card;
    /** how often it is read while shown */
    public final long periodMs;
    /** Takes this item's fields of the second values into the first. */
    final BiConsumer<SensorValues, SensorValues> copy;

    SensorItem(String token, boolean hal, boolean card, long periodMs, BiConsumer<SensorValues, SensorValues> copy) {
        this.token = token;
        this.hal = hal;
        this.card = card;
        this.periodMs = periodMs;
        this.copy = copy;
    }

    /** How often it is read: with the full sheet open, or for the small card alone. */
    long every(boolean detail) { return card || detail ? periodMs : Need.NEVER; }

    public static SensorItem of(String token) {
        for (SensorItem i : values()) if (i.token.equals(token)) return i;
        return null;
    }
}
